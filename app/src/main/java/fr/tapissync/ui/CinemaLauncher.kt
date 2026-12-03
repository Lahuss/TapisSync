package fr.tapissync.ui

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Toast
import fr.tapissync.App
import fr.tapissync.AppLog
import org.lsposed.hiddenapibypass.HiddenApiBypass

/** Une appli que l'on peut ouvrir depuis TapisSync. */
data class LaunchableApp(val packageName: String, val label: String, val icon: Drawable?, val media: Boolean)

/** Résultat du test d'ouverture d'une fenêtre libre. */
data class ProbeResult(
    /** Vrai si Android a bien ouvert la fenêtre à la taille demandée. */
    val freeform: Boolean,
    /** Hauteur mesurée de la barre de titre de la fenêtre, en pixels. */
    val captionPx: Int,
    val requested: Box,
    val actual: Box,
)

/**
 * Ouvre les applis de vidéo et de musique dans une fenêtre 16:9 entourée du cadre de séance.
 *
 * Android ne laisse pas une appli redimensionner les fenêtres des autres : TapisSync ouvre donc
 * lui-même l'appli choisie, en demandant une fenêtre libre à la position et à la taille exactes
 * du trou laissé par le cadre. La première fois, il ouvre sa propre petite fenêtre de test pour
 * vérifier que la tablette accepte les fenêtres libres et mesurer la hauteur de leur barre de titre.
 */
object CinemaLauncher {

    /** Mots qui désignent une appli de vidéo, de musique ou d'entraînement vidéo. */
    private val MEDIA_HINTS = listOf(
        "netflix", "youtube", "kinomap", "spotify", "deezer", "avod", "primevideo", "disney",
        "canal", "plex", "videolan", "vlc", "twitch", "molotov", "arte", "francetv", "pluzz",
        "m6", "tf1", "music", "tidal", "qobuz", "podcast", "radio", "kodi", "zwift", "rouvy",
        "peloton", "salto", "crunchyroll", "paramount", "hbo", "max", "apple.atve", "soundcloud",
    )

    /** Modes de fenêtre d'Android (WindowConfiguration.WINDOWING_MODE_…). */
    private const val WINDOWING_MODE_FULLSCREEN = 1
    private const val WINDOWING_MODE_FREEFORM = 5

    enum class Outcome { FRAME, PLAIN, FAILED }

    /** Applis installées qu'on peut ouvrir, applis de vidéo et de musique en premier. */
    fun installedApps(ctx: Context): List<LaunchableApp> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val recent = App.instance.prefs.recentMediaApps
        return pm.queryIntentActivities(intent, 0)
            .asSequence()
            .map { it.activityInfo }
            .filter { it.packageName != ctx.packageName }
            .distinctBy { it.packageName }
            .map { info ->
                val pkg = info.packageName
                val label = info.loadLabel(pm).toString()
                val key = (pkg + " " + label).lowercase()
                val media = MEDIA_HINTS.any { key.contains(it) }
                LaunchableApp(pkg, label, runCatching { info.loadIcon(pm) }.getOrNull(), media)
            }
            .sortedWith(
                compareBy<LaunchableApp>(
                    { !it.media },
                    { recent.indexOf(it.packageName).let { i -> if (i < 0) Int.MAX_VALUE else i } },
                    { it.label.lowercase() },
                ),
            )
            .toList()
    }

    /**
     * Applis du mode vidéo, dans l'ordre choisi. Tant que la liste n'a jamais été modifiée :
     * les applis de vidéo et de musique détectées.
     */
    fun favoriteApps(ctx: Context): List<LaunchableApp> {
        val all = installedApps(ctx)
        val chosen = App.instance.prefs.videoApps ?: return all.filter { it.media }
        return chosen.mapNotNull { pkg -> all.find { it.packageName == pkg } }
    }

    // ---------- Dimensions ----------

    /** Taille de l'écran et zones réservées par Android (barre d'état, navigation). */
    data class Screen(val w: Int, val h: Int, val left: Int, val top: Int, val right: Int, val bottom: Int)

    fun screen(ctx: Context): Screen {
        val wm = ctx.getSystemService(WindowManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val m = wm.maximumWindowMetrics
            val ins = m.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout(),
            )
            return Screen(m.bounds.width(), m.bounds.height(), ins.left, ins.top, ins.right, ins.bottom)
        }
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        val id = ctx.resources.getIdentifier("status_bar_height", "dimen", "android")
        val status = if (id > 0) ctx.resources.getDimensionPixelSize(id) else Ui.dp(ctx, 24)
        return Screen(dm.widthPixels, dm.heightPixels, 0, status, 0, 0)
    }

    /** Hauteur de barre de titre supposée tant que le test n'a pas été fait. */
    fun defaultCaption(ctx: Context): Int = Ui.dp(ctx, 32)

    /** Disposition du cadre avec les réglages actuels (taille de vidéo, barre de titre mesurée). */
    fun layout(ctx: Context, widthPct: Int = App.instance.prefs.cinemaWidthPct): CinemaLayout {
        val s = screen(ctx)
        val caption = App.instance.prefs.cinemaCaptionPx.takeIf { it >= 0 } ?: defaultCaption(ctx)
        return CinemaGeometry.compute(
            s.w, s.h, s.left, s.top, s.right, s.bottom,
            captionPx = caption,
            widthPct = widthPct,
            minBandPx = Ui.dp(ctx, 68),
            minPillarPx = Ui.dp(ctx, 56),
        )
    }

    // ---------- Ouverture en fenêtre ----------

    /** Options de lancement : fenêtre libre aux dimensions [bounds]. */
    private fun options(bounds: Box?, freeform: Boolean): ActivityOptions {
        val o = ActivityOptions.makeBasic()
        if (bounds != null) {
            o.setLaunchBounds(Rect(bounds.left, bounds.top, bounds.right, bounds.bottom))
            if (freeform) setFreeformMode(o)
        }
        return o
    }

    /**
     * Demande explicitement une fenêtre libre. Sans cette demande, une tablette en mode plein écran
     * ignore souvent les dimensions. La méthode est cachée dans Android : on passe par la réflexion.
     */
    private fun setFreeformMode(o: ActivityOptions): Boolean = setWindowingMode(o, WINDOWING_MODE_FREEFORM)

    private fun setWindowingMode(o: ActivityOptions, mode: Int): Boolean {
        try {
            ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                .invoke(o, mode)
            return true
        } catch (_: Throwable) {
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                HiddenApiBypass.invoke(ActivityOptions::class.java, o, "setLaunchWindowingMode", mode)
                return true
            } catch (t: Throwable) {
                AppLog.add("Console", "Mode fenêtre libre non accessible : ${t.javaClass.simpleName} ${t.message}")
            }
        }
        return false
    }

    /** Lance [intent] dans une fenêtre aux dimensions [bounds] (ou en plein écran si null). */
    private fun start(ctx: Context, intent: Intent, bounds: Box?): Boolean {
        return try {
            ctx.startActivity(intent, options(bounds, freeform = true).toBundle())
            true
        } catch (e: SecurityException) {
            // Certaines versions refusent le mode demandé : on réessaie avec les seules dimensions.
            AppLog.add("Console", "Mode fenêtre refusé (${e.message}), nouvel essai avec les dimensions seules")
            try {
                ctx.startActivity(intent, options(bounds, freeform = false).toBundle())
                true
            } catch (e2: Exception) {
                AppLog.add("Console", "Ouverture impossible : ${e2.message}")
                false
            }
        } catch (e: Exception) {
            AppLog.add("Console", "Ouverture impossible : ${e.message}")
            false
        }
    }

    // ---------- Test de la tablette ----------

    /**
     * Ouvre la fenêtre de test de TapisSync à l'emplacement de la vidéo, puis rappelle [done]
     * avec ce qu'Android a réellement accordé (null si la fenêtre n'a rien renvoyé à temps).
     */
    fun probe(ctx: Context, done: (ProbeResult?) -> Unit) {
        val app = App.instance
        val l = layout(ctx)
        val main = Handler(Looper.getMainLooper())
        var finished = false
        val timeout = Runnable {
            if (!finished) {
                finished = true
                app.probeListener = null
                AppLog.add("Console", "Test des fenêtres : pas de réponse")
                done(null)
            }
        }
        app.probeListener = { r ->
            if (!finished) {
                finished = true
                main.removeCallbacks(timeout)
                app.probeListener = null
                save(r)
                done(r)
            }
        }
        val intent = Intent(ctx, WindowProbeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(WindowProbeActivity.EXTRA_BOUNDS, intArrayOf(l.window.left, l.window.top, l.window.right, l.window.bottom))
        if (!start(ctx, intent, l.window)) {
            main.post(timeout)
            return
        }
        main.postDelayed(timeout, 7000L)
    }

    private fun save(r: ProbeResult) {
        val p = App.instance.prefs
        p.cinemaFreeform = if (r.freeform) 1 else 0
        if (r.freeform) p.cinemaCaptionPx = r.captionPx
        p.cinemaTestInfo = describe(r)
        AppLog.add("Console", "Test des fenêtres : demandé ${r.requested}, obtenu ${r.actual}, barre de titre ${r.captionPx} px")
    }

    fun describe(r: ProbeResult): String =
        if (r.freeform) "Fenêtres libres disponibles. Barre de titre : ${r.captionPx} px. Fenêtre de test : ${r.actual.width} × ${r.actual.height} px."
        else "La fenêtre de test s'est ouverte en ${r.actual.width} × ${r.actual.height} px au lieu de " +
            "${r.requested.width} × ${r.requested.height} px : la tablette n'a pas accepté la fenêtre libre."

    // ---------- Ouverture d'une appli ----------

    /**
     * Ouvre [pkg]. Si la tablette accepte les fenêtres libres, l'appli s'ouvre en 16:9 dans le cadre
     * de séance ; sinon en plein écran, avec l'affichage discret par-dessus.
     */
    fun launch(ctx: Context, pkg: String, done: (Outcome) -> Unit) {
        val p = App.instance.prefs
        if (p.cinemaFreeform == 1) {
            switchTo(ctx, pkg, done)
            return
        }
        // Jamais testé, ou refusé la dernière fois (les réglages ont pu changer depuis) : on teste.
        probe(ctx) { r ->
            if (r?.freeform == true) switchTo(ctx, pkg, done) else done(launchPlain(ctx, pkg))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var busy = false
    private var hintShown = false

    private fun launchIntent(ctx: Context, pkg: String): Intent? =
        ctx.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Met [pkg] au centre de la console (nouvelle appli, ou retour de l'appli actuelle à sa place),
     * derrière un fondu au noir qui ne se lève qu'une fois l'appli en place.
     * Sans l'assistant : simple ouverture, la fenêtre peut être décalée si une autre est ouverte.
     */
    fun switchTo(ctx: Context, pkg: String, done: (Outcome) -> Unit = {}) {
        val app = App.instance
        if (app.prefs.cinemaFreeform == 0) {
            done(launchPlain(ctx, pkg))
            return
        }
        if (busy) {
            AppLog.add("Console", "Changement d'appli déjà en cours : $pkg ignorée")
            return
        }
        val intent = launchIntent(ctx, pkg)
        if (intent == null) {
            done(Outcome.FAILED)
            return
        }
        busy = true
        val bar = app.bar
        bar.showCurtain(full = !bar.frameShown()) {
            val l = bar.cinemaLayout.takeIf { bar.cinemaActive } ?: layout(ctx)
            val previous = bar.cinemaPackage.takeIf { bar.cinemaActive }
            bar.startCinema(pkg, l)
            RunActivity.sendToBack()
            app.prefs.addRecentMediaApp(pkg)
            if (CinemaAssistService.instance == null) {
                if (previous != null && previous != pkg && !hintShown) {
                    hintShown = true
                    Toast.makeText(
                        app,
                        "Pour que chaque appli s'ouvre pile au centre de la console, active l'assistant du mode vidéo (Réglages de TapisSync).",
                        Toast.LENGTH_LONG,
                    ).show()
                }
                val ok = start(ctx, intent, l.window)
                AppLog.add("Console", "$pkg ouvert dans ${l.window} (sans assistant)")
                main.postDelayed({
                    busy = false
                    if (!ok) bar.stopCinema()
                    bar.hideCurtain()
                }, 1300L)
                done(if (ok) Outcome.FRAME else Outcome.FAILED)
                return@showCurtain
            }
            done(Outcome.FRAME)
            place(ctx, pkg, intent, l, 0)
        }
    }

    /**
     * Placement avec l'assistant, derrière le fondu au noir. La console reste affichée mais laisse
     * passer les appuis ; l'assistant voit les fenêtres sous le noir comme sous la console.
     * 1. il réduit toutes les autres fenêtres (sinon Android place la nouvelle en cascade) ;
     * 2. aux essais suivants, il ferme l'appli si elle est mal placée (ou revient à l'accueil si
     *    elle est en plein écran) ;
     * 3. TapisSync l'ouvre (ou la rouvre) à l'emplacement exact, puis vérifie. Trois essais au plus.
     */
    private fun place(ctx: Context, pkg: String, intent: Intent, l: CinemaLayout, attempt: Int) {
        val assist = CinemaAssistService.instance
        val bar = App.instance.bar
        if (assist == null) {
            start(ctx, intent, l.window)
            finish()
            return
        }
        val token = Any()
        busyToken = token
        // Sécurité : jamais bloqué plus de 15 s.
        main.postDelayed({ if (busyToken === token) finish() }, 15_000L)
        bar.setFramePassThrough(true)
        main.postDelayed({
            assist.minimizeAll(pkg, l) {
                val t = assist.appBounds(pkg)
                AppLog.add("Console", "Placement de $pkg, essai ${attempt + 1} : fenêtre ${t ?: "invisible"}")
                fun open() {
                    if (!start(ctx, intent, l.window)) {
                        finish()
                        return
                    }
                    main.postDelayed({ verify(ctx, pkg, intent, l, attempt) }, 1300L)
                }
                when {
                    attempt == 0 || t == null -> open()
                    assist.isFullscreen(t) -> {
                        // En plein écran : retour à l'accueil, puis réouverture en fenêtre.
                        goHome(ctx)
                        main.postDelayed({ open() }, 700L)
                    }
                    else -> assist.close(pkg, t, l) { open() }
                }
            }
        }, 250L)
    }

    private var busyToken: Any? = null

    /** Fin d'un changement d'appli : la console reprend ses appuis et le noir se lève. */
    private fun finish() {
        busy = false
        busyToken = null
        val bar = App.instance.bar
        bar.setFramePassThrough(false)
        bar.hideCurtain()
    }

    private fun verify(ctx: Context, pkg: String, intent: Intent, l: CinemaLayout, attempt: Int) {
        val assist = CinemaAssistService.instance
        val bar = App.instance.bar
        if (assist == null || !bar.cinemaActive || bar.cinemaPackage != pkg) {
            finish()
            return
        }
        val b = assist.appBounds(pkg)
        when {
            b != null && CinemaAssistService.isAligned(b, l, Ui.dp(assist, 12)) -> {
                AppLog.add("Console", "$pkg bien placée : $b")
                finish()
            }
            attempt < 2 -> {
                AppLog.add("Console", "$pkg mal placée (${b ?: "invisible"}) ; ${assist.describeWindows()}")
                place(ctx, pkg, intent, l, attempt + 1)
            }
            else -> {
                AppLog.add("Console", "$pkg toujours mal placée après 3 essais : ${b ?: "invisible"} ; ${assist.describeWindows()}")
                finish()
                Toast.makeText(
                    App.instance,
                    "La fenêtre n'a pas pu être recalée : ferme-la depuis les applis récentes, puis rouvre-la depuis TapisSync.",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    private fun goHome(ctx: Context) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    /**
     * Bouton « Plein écran » (le noir est déjà fait) : l'appli de la console passe en plein écran.
     * Android ne laisse une appli du bureau passer en plein écran que si le bureau n'est pas affiché :
     * retour à l'accueil, puis réouverture de l'appli en plein écran. Avec l'assistant, si elle reste
     * en fenêtre, elle est agrandie. [done] est appelé une fois l'appli en place.
     */
    fun makeFullscreen(ctx: Context, pkg: String, l: CinemaLayout, done: () -> Unit) {
        val intent = launchIntent(ctx, pkg)
        if (intent == null) {
            done()
            return
        }
        busy = true
        goHome(ctx)
        main.postDelayed({
            try {
                ctx.startActivity(intent, ActivityOptions.makeBasic().also { setWindowingMode(it, WINDOWING_MODE_FULLSCREEN) }.toBundle())
            } catch (e: Exception) {
                AppLog.add("Console", "Plein écran impossible : ${e.message}")
            }
            main.postDelayed({
                busy = false
                val assist = CinemaAssistService.instance
                if (assist == null) {
                    done()
                    return@postDelayed
                }
                val b = assist.appBounds(pkg)
                when {
                    b == null -> {
                        AppLog.add("Console", "$pkg invisible après passage en plein écran ; ${assist.describeWindows()}")
                        done()
                    }
                    assist.isFullscreen(b) -> {
                        AppLog.add("Console", "$pkg en plein écran")
                        done()
                    }
                    else -> {
                        AppLog.add("Console", "$pkg restée en fenêtre ($b) : agrandissement")
                        assist.maximize(pkg, b, l) { main.postDelayed({ done() }, 700L) }
                    }
                }
            }, 1200L)
        }, 600L)
    }

    private fun launchPlain(ctx: Context, pkg: String): Outcome {
        val intent = launchIntent(ctx, pkg) ?: return Outcome.FAILED
        App.instance.bar.stopCinema()
        RunActivity.sendToBack()
        if (!start(ctx, intent, null)) return Outcome.FAILED
        App.instance.prefs.addRecentMediaApp(pkg)
        AppLog.add("Console", "$pkg ouvert en plein écran (fenêtres libres indisponibles)")
        return Outcome.PLAIN
    }

    /** Flèche ▼ de l'écran de séance : fondu au noir, l'appli revient au centre de la console. */
    fun bringBack(act: Activity): Boolean {
        val bar = App.instance.bar
        if (!bar.cinemaActive || bar.cinemaParked) return false
        val pkg = bar.cinemaPackage ?: return false
        bar.showCurtain(full = true) {
            act.moveTaskToBack(true)
            main.postDelayed({ switchTo(App.instance, pkg) }, 300L)
        }
        return true
    }
}
