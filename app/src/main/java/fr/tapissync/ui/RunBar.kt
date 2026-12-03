package fr.tapissync.ui

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import fr.tapissync.App
import fr.tapissync.AppLog
import fr.tapissync.R
import fr.tapissync.run.RunSession
import fr.tapissync.run.WorkoutEngine.Phase
import fr.tapissync.workout.Format

/**
 * Affichage de la séance par-dessus les autres applis (Kinomap, Netflix…) quand l'écran
 * de séance n'est pas au premier plan. Trois formes :
 * - discrète (par défaut) : une fine ligne de progression en bas de l'écran, que les appuis
 *   traversent, et une petite pastille déplaçable (vitesse, temps restant, étape) qui
 *   s'agrandit quelques secondes à chaque changement d'étape ;
 * - complète : le bandeau avec ses boutons, ouvert d'un appui sur la pastille et rangé
 *   tout seul après 15 s sans y toucher ;
 * - Console : quand TapisSync a ouvert une appli dans une fenêtre 16:9, un cadre couvre tout
 *   le reste de l'écran (haut avec totaux, pilier vitesse à gauche, pilier reste de l'étape
 *   à droite, bandeau en bas). Le haut cache la barre de titre de la fenêtre de l'appli.
 *   Le bouton « Plein écran » range la console : l'appli passe en plein écran, avec la forme
 *   discrète ; « Console » l'y remet. Chaque changement se fait derrière un fondu au noir.
 */
class RunBar(private val app: App) : RunSession.Listener {

    /** Vrai quand l'écran de séance est visible : rien n'est affiché par-dessus. */
    var activityVisible = false
        set(v) {
            field = v
            refresh()
        }

    /** Vrai quand le choix des applis vidéo est ouvert : le cadre s'efface pour le laisser voir. */
    var pickerVisible = false
        set(v) {
            field = v
            refresh()
        }

    private val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val themed = ContextThemeWrapper(app, R.style.AppTheme)
    private val main = Handler(Looper.getMainLooper())
    private var view: BarView? = null
    private var hud: HudView? = null
    private var strip: StripView? = null
    private var attached: RunSession? = null

    // Cadre Cinéma
    private var cinemaFor: RunSession? = null
    var cinemaPackage: String? = null
        private set
    var cinemaLayout: CinemaLayout? = null
        private set
    private var band: BarView? = null
    private var topView: CinemaTopView? = null
    /** Gestionnaire de fenêtres du cadre : celui de l'assistant s'il est actif, sinon celui de l'appli. */
    private var frameWm: WindowManager? = null
    /** Cadre posé par l'assistant : au-dessus de la barre d'état, et il laisse passer les appuis à la demande. */
    private var frameTrusted = false
    /** Fondu au noir pendant les changements d'appli (null quand il n'est pas affiché). */
    private var curtain: View? = null
    private var curtainWm: WindowManager? = null
    private val curtainSafety = Runnable { hideCurtain() }

    /**
     * Console rangée par le bouton « Plein écran » : l'appli est en plein écran, la séance se suit
     * avec l'affichage discret, et le bouton « Console » du bandeau remet l'appli dans le cadre.
     */
    var cinemaParked = false
        private set
    private var leftPillar: PillarView? = null
    private var rightPillar: PillarView? = null

    /** Vrai si une appli a été ouverte dans le cadre Cinéma pendant la séance en cours. */
    val cinemaActive: Boolean
        get() = cinemaFor != null && cinemaFor === app.session && cinemaLayout != null

    /** Forme discrète. Revient à vrai à chaque nouvelle séance. */
    private var discreet = true
    private var animating = false
    private var lastIndex = -1

    fun canDraw(): Boolean = Settings.canDrawOverlays(app)

    /** Affiche la forme voulue selon la séance, l'écran visible et les réglages. */
    fun refresh() {
        val s = app.session
        if (s == null || activityVisible || pickerVisible || !app.prefs.barEnabled || !canDraw()) {
            removeAll()
            return
        }
        attach(s)
        if (cinemaActive && !cinemaParked) {
            showCinema()
            return
        }
        removeCinema()
        if (animating) return
        if (discreet) showDiscreet() else showBar(animate = false)
    }

    /** Une appli vient d'être ouverte dans la fenêtre [layout] : le cadre l'entoure. */
    fun startCinema(pkg: String, layout: CinemaLayout) {
        val same = cinemaActive && !cinemaParked && cinemaLayout == layout
        cinemaFor = app.session
        cinemaPackage = pkg
        cinemaLayout = layout
        cinemaParked = false
        if (same && topView != null) {
            // Simple changement d'appli : le cadre reste en place, seule l'icône active change.
            topView?.setCurrent(pkg)
            return
        }
        removeCinema()
        refresh()
    }

    /** L'assistant vient d'être activé ou arrêté : le cadre est reposé par le bon gestionnaire. */
    fun onAssistChanged() {
        main.post {
            removeCinema()
            refresh()
        }
    }

    // ---------- Fondu au noir ----------

    /** Fondu lancé pour ouvrir l'écran de séance : c'est lui qui le lève en s'affichant. */
    private var curtainForRunScreen = false

    /** L'écran de séance est affiché : lève le fondu qu'il attendait. */
    fun onRunScreenShown() {
        if (!curtainForRunScreen) return
        curtainForRunScreen = false
        main.postDelayed({ hideCurtain() }, 120L)
    }

    /** Vrai si la console (cadre autour de l'appli) est à l'écran. */
    fun frameShown(): Boolean = band != null || topView != null

    /**
     * Fondu au noir, puis [then]. Sur l'image seule si la console est à l'écran (elle reste en place),
     * sinon sur tout l'écran. Avec l'assistant, le noir passe aussi sur la barre d'état.
     * Il laisse passer les appuis de l'assistant et disparaît tout seul au bout de 12 s au plus.
     */
    fun showCurtain(full: Boolean, then: () -> Unit = {}) {
        if (curtain != null) {
            then()
            return
        }
        val l = cinemaLayout
        val scr = CinemaLauncher.screen(app)
        val box = if (!full && l != null && frameShown()) l.video else Box(0, 0, scr.w, scr.h)
        val assist = CinemaAssistService.instance
        val w = assist?.overlayWindowManager ?: wm
        val v = View(themed).apply {
            setBackgroundColor(Ui.BG)
            alpha = 0f
        }
        val p = frameParams(box, assist != null).apply {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            format = PixelFormat.TRANSLUCENT
            title = "TapisSync fondu"
        }
        try {
            w.addView(v, p)
        } catch (e: Exception) {
            AppLog.add("Console", "Fondu impossible : ${e.message}")
            then()
            return
        }
        curtain = v
        curtainWm = w
        main.removeCallbacks(curtainSafety)
        main.postDelayed(curtainSafety, 12_000L)
        var called = false
        val go = {
            if (!called) {
                called = true
                then()
            }
        }
        v.animate().alpha(1f).setDuration(CURTAIN_IN_MS).withEndAction { go() }.start()
        // Si l'animation ne démarre pas (fenêtre pas encore dessinée), on continue quand même.
        main.postDelayed({ go() }, CURTAIN_IN_MS + 150L)
    }

    /** Fin du fondu : l'image réapparaît. */
    fun hideCurtain() {
        val v = curtain ?: return
        val w = curtainWm
        curtain = null
        curtainWm = null
        main.removeCallbacks(curtainSafety)
        v.animate().alpha(0f).setDuration(CURTAIN_OUT_MS).withEndAction {
            try {
                w?.removeView(v)
            } catch (_: Exception) {
            }
        }.start()
    }

    /**
     * Pendant que l'assistant replace les fenêtres, la console laisse passer ses appuis
     * (elle reste affichée, posée par l'assistant, Android ne la compte pas comme un obstacle).
     */
    fun setFramePassThrough(on: Boolean) {
        if (!frameTrusted) return
        val l = cinemaLayout ?: return
        for ((v, b) in listOf(topView to l.top, leftPillar to l.left, rightPillar to l.right, band to l.band)) {
            if (v == null) continue
            val p = frameParams(b, true)
            if (on) p.flags = p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            try {
                frameWm?.updateViewLayout(v, p)
            } catch (_: Exception) {
            }
        }
    }

    /** Bouton « Plein écran » de la console : fondu au noir, appli en plein écran, forme discrète. */
    fun hideCinema() {
        val pkg = cinemaPackage ?: return
        val l = cinemaLayout ?: return
        if (!cinemaActive) return
        showCurtain(full = true) {
            cinemaParked = true
            discreet = true
            removeCinema()
            CinemaLauncher.makeFullscreen(app, pkg, l) {
                refresh()
                hideCurtain()
            }
        }
    }

    /** Bouton « Console » du bandeau : fondu au noir, l'appli revient au centre de la console. */
    fun showCinemaAgain() {
        val pkg = cinemaPackage ?: return
        if (!cinemaActive) return
        main.removeCallbacks(autoHide)
        showCurtain(full = true) {
            removeBar()
            removeDiscreet()
            CinemaLauncher.switchTo(app, pkg)
        }
    }

    /** Fin du mode cinéma : retour à l'affichage discret. */
    fun stopCinema() {
        cinemaFor = null
        cinemaPackage = null
        cinemaLayout = null
        cinemaParked = false
        removeCinema()
        refresh()
        hideCurtain()
    }

    private fun attach(s: RunSession) {
        if (attached === s) return
        attached?.listeners?.remove(this)
        s.listeners.add(this)
        attached = s
        discreet = true
        lastIndex = s.engine.index
        view?.bind(s)
        strip?.setPlan(s.engine.steps)
    }

    private fun overlayParams(w: Int, h: Int, gravity: Int, touchable: Boolean = true) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        // Ne prend ni le clavier ni les touches hors de la fenêtre : l'appli dessous reste utilisable.
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            (if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
        PixelFormat.TRANSLUCENT,
    ).apply {
        this.gravity = gravity
        title = "TapisSync"
        // Android ne laisse les appuis traverser une fenêtre d'une autre appli que si elle
        // est assez transparente (0,8 au plus) : la ligne de progression reste donc à 0,8.
        if (!touchable) alpha = 0.8f
    }

    // ---------- Cadre Cinéma ----------

    /**
     * Fenêtre posée à un endroit précis de l'écran, en pixels, sans tenir compte des barres système.
     * Posée par l'assistant ([trusted]), elle passe aussi par-dessus la barre d'état et la barre de gestes.
     */
    private fun frameParams(b: Box, trusted: Boolean = frameTrusted) = WindowManager.LayoutParams(
        b.width, b.height,
        if (trusted) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.OPAQUE,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        x = b.left
        y = b.top
        title = "TapisSync cadre"
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun addFrame(v: View, b: Box): Boolean {
        if (b.width <= 0 || b.height <= 0) return false
        val w = frameWm ?: return false
        return try {
            w.addView(v, frameParams(b))
            true
        } catch (e: Exception) {
            AppLog.add("Console", "Cadre impossible : ${e.message}")
            false
        }
    }

    private fun removeFrame(v: View?) {
        if (v == null) return
        try {
            (frameWm ?: wm).removeView(v)
        } catch (_: Exception) {
        }
    }

    /** Applis du mode vidéo à afficher en haut du cadre. */
    private fun frameApps(): List<FrameApp> = try {
        CinemaLauncher.favoriteApps(app).map { FrameApp(it.packageName, it.label, it.icon) }
    } catch (_: Exception) {
        emptyList()
    }

    private fun showCinema() {
        removeBar()
        removeDiscreet()
        val s = attached ?: return
        val l = cinemaLayout ?: return
        if (leftPillar == null && rightPillar == null && band == null && topView == null) {
            // Nouveau cadre : posé par l'assistant s'il est actif (par-dessus la barre d'état).
            val assist = CinemaAssistService.instance
            frameWm = assist?.overlayWindowManager ?: wm
            frameTrusted = assist != null
        }
        if (leftPillar == null) {
            val v = PillarView(themed, PillarView.Kind.SPEED)
            if (addFrame(v, l.left)) leftPillar = v
        }
        if (rightPillar == null) {
            val v = PillarView(themed, PillarView.Kind.REMAINING)
            if (addFrame(v, l.right)) rightPillar = v
        }
        if (topView == null) {
            val v = CinemaTopView(
                themed,
                statusPx = if (frameTrusted) 0 else l.statusPx,
                totalPx = l.top.height,
                showClock = frameTrusted,
                apps = frameApps(),
                onPick = { pkg -> CinemaLauncher.switchTo(app, pkg) },
                onMore = { CinemaPickerActivity.show(app) },
            )
            v.bind(s, cinemaPackage)
            if (addFrame(v, l.top)) topView = v
        }
        if (band == null) {
            val v = BarView(themed, onOpen = ::openRunScreen, onHide = ::hideCinema, cinema = true)
            // Boutons gardés au-dessus de la barre de gestes, fond noir jusqu'au bord.
            v.setPadding(0, 0, 0, l.bandPadBottom)
            v.bind(s)
            if (addFrame(v, l.band)) band = v
        }
        updateCinema(s)
    }

    private fun updateCinema(s: RunSession) {
        band?.update()
        topView?.update(s)
        leftPillar?.update(s)
        rightPillar?.update(s)
    }

    private fun removeCinema() {
        removeFrame(topView)
        topView = null
        removeFrame(band)
        band = null
        removeFrame(leftPillar)
        leftPillar = null
        removeFrame(rightPillar)
        rightPillar = null
        frameWm = null
        frameTrusted = false
    }

    // ---------- Forme complète ----------

    private fun showBar(animate: Boolean) {
        removeDiscreet()
        var v = view
        if (v == null) {
            v = BarView(
                themed, onOpen = ::openRunScreen, onHide = ::toDiscreet, onInteract = ::scheduleAutoHide,
                onCinema = ::showCinemaAgain,
            )
            try {
                wm.addView(v, overlayParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            } catch (e: Exception) {
                AppLog.add("Bandeau", "Affichage impossible : ${e.message}")
                return
            }
            view = v
            attached?.let { v.bind(it) }
            if (animate) {
                // Le bandeau remonte depuis le bord de l'écran.
                v.translationY = Ui.dp(app, 160).toFloat()
                animating = true
                v.post {
                    v.translationY = v.height.toFloat()
                    v.animate().translationY(0f).setDuration(200).withEndAction { animating = false }.start()
                }
            }
        }
        v.setCinemaAvailable(cinemaActive && cinemaParked)
        v.update()
        scheduleAutoHide()
    }

    /** Sans appui pendant 15 s, le bandeau complet laisse la place à la forme discrète. */
    private val autoHide = Runnable {
        val s = app.session
        if (!discreet && s != null && s.engine.phase != Phase.FINISHED) toDiscreet()
    }

    private fun scheduleAutoHide() {
        main.removeCallbacks(autoHide)
        main.postDelayed(autoHide, 15_000L)
    }

    // ---------- Forme discrète ----------

    private fun showDiscreet() {
        removeBar()
        val s = attached ?: return
        if (strip == null) {
            val st = StripView(themed)
            st.setPlan(s.engine.steps)
            try {
                wm.addView(
                    st,
                    overlayParams(WindowManager.LayoutParams.MATCH_PARENT, Ui.dp(app, 5), Gravity.BOTTOM, touchable = false),
                )
                strip = st
            } catch (e: Exception) {
                AppLog.add("Bandeau", "Ligne de progression impossible : ${e.message}")
            }
        }
        if (hud == null) {
            val h = HudView(themed, onTap = ::toFull, onMoved = { x, y ->
                app.prefs.hudX = x
                app.prefs.hudY = y
            })
            val lp = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END)
            lp.x = app.prefs.hudX.takeIf { it >= 0 } ?: Ui.dp(app, 24)
            lp.y = app.prefs.hudY.takeIf { it >= 0 } ?: Ui.dp(app, 24)
            h.attachWindow(wm, lp)
            try {
                wm.addView(h, lp)
                hud = h
            } catch (e: Exception) {
                AppLog.add("Bandeau", "Pastille impossible : ${e.message}")
            }
        }
        updateDiscreet(s)
    }

    private fun updateDiscreet(s: RunSession) {
        val e = s.engine
        strip?.position = when (e.phase) {
            Phase.READY -> 0.0
            Phase.FINISHED -> 1.0
            else -> strip?.positionFor(e.index, e.stepProgress() ?: (e.stepElapsedMs() / 60_000.0).coerceAtMost(0.95)) ?: 0.0
        }
        hud?.update(s)
    }

    /** Bandeau complet → forme discrète, en le faisant descendre hors de l'écran. */
    private fun toDiscreet() {
        main.removeCallbacks(autoHide)
        val v = view
        discreet = true
        if (v == null || animating) {
            refresh()
            return
        }
        animating = true
        v.animate().translationY(v.height.toFloat()).setDuration(180).withEndAction {
            animating = false
            refresh()
        }.start()
    }

    private fun toFull() {
        if (animating) return
        discreet = false
        if (app.session == null || activityVisible) return
        showBar(animate = true)
    }

    // ---------- Nettoyage ----------

    private fun remove(v: View?) {
        if (v == null) return
        try {
            wm.removeView(v)
        } catch (_: Exception) {
        }
    }

    private fun removeBar() {
        main.removeCallbacks(autoHide)
        remove(view)
        view = null
    }

    private fun removeDiscreet() {
        remove(hud)
        hud = null
        remove(strip)
        strip = null
    }

    private fun removeAll() {
        attached?.listeners?.remove(this)
        attached = null
        animating = false
        removeBar()
        removeDiscreet()
        removeCinema()
    }

    override fun onUpdate() {
        val s = app.session
        if (s == null) {
            removeAll()
            return
        }
        val e = s.engine
        val stepChanged = e.index != lastIndex
        if (cinemaActive && !cinemaParked) {
            // Cadre Cinéma : il reste en place jusqu'au bout, bilan compris.
            if (stepChanged) {
                lastIndex = e.index
                if (e.phase == Phase.RUNNING) band?.announceStep()
            }
            updateCinema(s)
            return
        }
        // Séance terminée : le bandeau complet revient pour afficher le bilan.
        if (discreet && e.phase == Phase.FINISHED) {
            toFull()
            return
        }
        if (stepChanged) {
            lastIndex = e.index
            if (e.phase == Phase.RUNNING) hud?.announceStep()
        }
        view?.update()
        if (hud != null || strip != null) updateDiscreet(s)
    }

    private fun openRunScreen() {
        val open = {
            app.startActivity(
                Intent(app, RunActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        }
        // Depuis la console : fondu au noir, l'écran de séance le dissipe en s'affichant.
        if (cinemaActive && !cinemaParked) {
            curtainForRunScreen = true
            showCurtain(full = true) { open() }
        } else {
            open()
        }
    }

    companion object {
        private const val CURTAIN_IN_MS = 220L
        private const val CURTAIN_OUT_MS = 380L
    }
}

/**
 * Ligne de progression de la séance, 5 dp de haut, en bas de l'écran.
 * Partie faite en orange, étapes séparées par un petit espace, position actuelle en blanc.
 * Elle ne reçoit aucun appui : ils passent à l'appli en dessous.
 */
class StripView(ctx: Context) : View(ctx) {
    private var ends = DoubleArray(0)
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

    var position = 0.0
        set(v) {
            if (kotlin.math.abs(field - v) > 0.0005) {
                field = v
                invalidate()
            }
        }

    fun setPlan(steps: List<fr.tapissync.workout.PlannedStep>) {
        val secs = steps.map { fr.tapissync.workout.SpeedPlanner.stepSeconds(it) }
        val total = secs.sum().takeIf { it > 0 } ?: 1.0
        var acc = 0.0
        ends = DoubleArray(secs.size) { i -> acc += secs[i]; acc / total }
        invalidate()
    }

    /** Position (0..1) pour l'étape [index] avancée de [fraction]. */
    fun positionFor(index: Int, fraction: Double): Double {
        if (ends.isEmpty()) return 0.0
        val start = if (index <= 0) 0.0 else ends.getOrElse(index - 1) { 1.0 }
        val end = ends.getOrElse(index) { 1.0 }
        return (start + (end - start) * fraction.coerceIn(0.0, 1.0)).coerceIn(0.0, 1.0)
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val gap = Ui.dp(context, 2).toFloat()
        val px = (position * w).toFloat()
        var start = 0f
        for (end in ends) {
            val x2 = (end * w).toFloat()
            val segEnd = (x2 - gap).coerceAtLeast(start)
            // Partie faite
            if (px > start) {
                paint.color = Ui.ACCENT
                canvas.drawRect(start, 0f, minOf(px, segEnd), h, paint)
            }
            // Partie à venir
            if (px < segEnd) {
                paint.color = 0xCC3A1C08.toInt()
                canvas.drawRect(maxOf(px, start), 0f, segEnd, h, paint)
            }
            start = x2
        }
        // Position actuelle
        paint.color = 0xFFFFE0C2.toInt()
        canvas.drawRect((px - gap).coerceAtLeast(0f), 0f, (px + gap).coerceAtMost(w), h, paint)
    }
}

/**
 * Pastille discrète : vitesse cible, temps ou distance restante, numéro d'étape.
 * À chaque nouvelle étape elle affiche quelques secondes le nom de l'étape.
 * Un appui ouvre le bandeau complet ; un glissement la déplace n'importe où.
 */
class HudView(
    ctx: Context,
    private val onTap: () -> Unit,
    private val onMoved: (Int, Int) -> Unit,
) : LinearLayout(ctx) {

    private val banner: TextView
    private val speed: TextView
    private val remaining: TextView
    private val step: TextView
    private var wm: WindowManager? = null
    private var lp: WindowManager.LayoutParams? = null
    private val calm = Ui.ChamferDrawable(0xC0000000.toInt(), 0x99FF7A1A.toInt(), Ui.dp(ctx, 8).toFloat(), Ui.dp(ctx, 1.5f).toFloat())
    private val bright = Ui.ChamferDrawable(0xE0000000.toInt(), Ui.ACCENT, Ui.dp(ctx, 8).toFloat(), Ui.dp(ctx, 2.5f).toFloat())
    private var session: RunSession? = null
    private val hideBanner = Runnable {
        banner.visibility = View.GONE
        background = calm
    }

    init {
        orientation = VERTICAL
        background = calm
        val p = Ui.dp(ctx, 12)
        setPadding(p, Ui.dp(ctx, 6), p, Ui.dp(ctx, 6))
        contentDescription = "Afficher le bandeau de séance"

        banner = Ui.label(ctx, "", 18f, Ui.ACCENT).apply { visibility = View.GONE }
        addView(banner)

        val row = Ui.horizontal(ctx).apply { gravity = Gravity.BOTTOM }
        speed = Ui.display(ctx, "--", 26f, Ui.ACCENT)
        row.addView(speed)
        row.addView(Ui.label(ctx, " km/h", 13f, Ui.MUTED).apply { setPadding(0, 0, 0, Ui.dp(ctx, 4)) })
        remaining = Ui.display(ctx, "", 26f, Ui.TEXT).apply { setPadding(Ui.dp(ctx, 14), 0, 0, 0) }
        row.addView(remaining)
        step = Ui.label(ctx, "", 14f, Ui.MUTED).apply { setPadding(Ui.dp(ctx, 12), 0, 0, Ui.dp(ctx, 4)) }
        row.addView(step)
        addView(row)
    }

    fun attachWindow(wm: WindowManager, lp: WindowManager.LayoutParams) {
        this.wm = wm
        this.lp = lp
    }

    fun update(s: RunSession) {
        session = s
        val e = s.engine
        val finished = e.phase == Phase.FINISHED
        speed.text = if (finished) "--" else Format.kmh(e.targetKmh())
        remaining.text = when {
            finished -> "Bravo"
            e.phase == Phase.READY -> ""
            e.phase == Phase.PAUSED -> "Pause"
            e.stepRemainingS() != null -> Format.duration(Math.ceil(e.stepRemainingS()!!))
            e.stepRemainingM() != null -> e.stepRemainingM()!!.let { m ->
                if (m >= 1000) Format.distance(m) else "${Math.ceil(m).toInt()} m"
            }
            else -> Format.duration(e.stepElapsedMs() / 1000.0)
        }
        remaining.setTextColor(if (e.phase == Phase.PAUSED) Ui.WARN else Ui.TEXT)
        step.text = if (finished || e.phase == Phase.READY) "" else "${e.index + 1}/${e.steps.size}"
    }

    /** Nouvelle étape : nom de l'étape affiché 6 s, contour orange vif. */
    fun announceStep() {
        val s = session ?: return
        val cur = s.engine.current ?: return
        banner.text = cur.title
        banner.visibility = View.VISIBLE
        background = bright
        removeCallbacks(hideBanner)
        postDelayed(hideBanner, 6000L)
    }

    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
        val params = lp
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                startX = params?.x ?: 0
                startY = params?.y ?: 0
                dragging = false
                alpha = 0.85f
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (!dragging && kotlin.math.hypot(dx, dy) > Ui.dp(context, 8)) dragging = true
                if (dragging && params != null) {
                    // Gravité en haut à droite : x se compte depuis le bord droit, y depuis le haut.
                    val dm = resources.displayMetrics
                    params.x = (startX - dx.toInt()).coerceIn(0, (dm.widthPixels - width).coerceAtLeast(0))
                    params.y = (startY + dy.toInt()).coerceIn(0, (dm.heightPixels - height).coerceAtLeast(0))
                    try {
                        wm?.updateViewLayout(this, params)
                    } catch (_: Exception) {
                    }
                }
            }
            android.view.MotionEvent.ACTION_UP -> {
                alpha = 1f
                if (dragging) params?.let { onMoved(it.x, it.y) } else performClick()
            }
            android.view.MotionEvent.ACTION_CANCEL -> alpha = 1f
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        onTap()
        return true
    }
}

/**
 * Contenu du bandeau. Séparé de la fenêtre pour pouvoir le dessiner dans les tests.
 * Étape, vitesse, temps restant, profil LED, boutons, et flèche ▲ vers le plein écran.
 * En mode cinéma ([cinema]), la vitesse et le reste de l'étape sont dans les piliers :
 * le bandeau ne garde que l'étape, la suivante, le profil et les boutons.
 */
class BarView(
    ctx: Context,
    private val onOpen: () -> Unit,
    private val onHide: () -> Unit = {},
    private val onInteract: () -> Unit = {},
    private val cinema: Boolean = false,
    private val onCinema: () -> Unit = {},
) : LinearLayout(ctx) {

    private var session: RunSession? = null
    private val wide = ctx.resources.configuration.screenWidthDp >= 720

    private val title: TextView
    private val sub: TextView
    private val speed: TextView
    private val speedUnit: TextView
    private val remaining: TextView
    private val remainingLabel: TextView
    private val profile: LedProfileView
    private val minus: Button
    private val plus: Button
    private val main: Button
    private val next: Button
    private val expand: Button
    private val hide: Button
    private val cinemaButton: Button
    private val stepBox: LinearLayout
    private val content: LinearLayout

    init {
        orientation = VERTICAL
        setBackgroundColor(if (cinema) Ui.BG else 0xF2000000.toInt())
        isClickable = true
        // Le halo orange de la vitesse doit pouvoir déborder de son cadre sans être coupé.
        clipChildren = false
        clipToPadding = false

        // Liseré orange en haut : la bande LED du tapis.
        addView(View(ctx).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Ui.ACCENT, 0xFFFFA45C.toInt(), Ui.ACCENT),
            )
        }, LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(ctx, 3)))

        content = Ui.horizontal(ctx).apply {
            clipChildren = false
            clipToPadding = false
            val h = Ui.dp(ctx, 16)
            // Mode cinéma : hauteur comptée au plus juste pour laisser la place à l'image.
            val v = Ui.dp(ctx, if (cinema) 5 else 8)
            setPadding(h, v, h, v)
        }
        if (cinema) {
            // Hauteur imposée par le cadre : le contenu est centré verticalement.
            content.gravity = Gravity.CENTER_VERTICAL
            addView(content, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        // Étape en cours
        stepBox = Ui.vertical(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            if (cinema) {
                val p = Ui.dp(ctx, 10)
                setPadding(p, Ui.dp(ctx, 2), p, Ui.dp(ctx, 2))
            }
        }
        title = Ui.label(ctx, "", 20f, Ui.ACCENT).apply { singleLine() }
        sub = Ui.text(ctx, "", 14f, Ui.MUTED).apply { singleLine() }
        stepBox.addView(title)
        stepBox.addView(sub)
        content.addView(stepBox, Ui.lp(Ui.dp(ctx, if (cinema && wide) 340 else if (wide) 260 else 150), ViewGroup.LayoutParams.WRAP_CONTENT))

        // Vitesse cible
        val speedRow = Ui.horizontal(ctx).apply {
            gravity = Gravity.BOTTOM
            clipChildren = false
            clipToPadding = false
        }
        speed = Ui.display(ctx, "--", 46f, Ui.ACCENT, glow = true).apply {
            // Marge du halo réduite à droite pour garder « km/h » collé au chiffre.
            setPadding(Ui.dp(ctx, 6), 0, Ui.dp(ctx, 4), 0)
        }
        speedUnit = Ui.label(ctx, "km/h", 16f, Ui.MUTED).apply { setPadding(0, 0, 0, Ui.dp(ctx, 8)) }
        speedRow.addView(speed)
        speedRow.addView(speedUnit)
        if (!cinema) content.addView(speedRow, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = Ui.dp(ctx, 8)
        })

        // Temps ou distance restante
        val restBox = Ui.vertical(ctx)
        remaining = Ui.display(ctx, "", 36f, Ui.TEXT)
        remainingLabel = Ui.text(ctx, "", 13f, Ui.MUTED)
        restBox.addView(remaining)
        restBox.addView(remainingLabel)
        if (!cinema) content.addView(restBox, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = Ui.dp(ctx, 20)
        })

        // Profil de la séance (prend la place restante)
        profile = LedProfileView(ctx, rows = 4)
        content.addView(profile, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = Ui.dp(ctx, 20)
            marginEnd = Ui.dp(ctx, 20)
        })

        // Boutons : à droite sur tablette, sur une deuxième ligne sur un écran étroit.
        minus = small(Ui.button(ctx, "−0,1", primary = false) { session?.adjust(-0.1) })
        plus = small(Ui.button(ctx, "+0,1", primary = false) { session?.adjust(0.1) })
        main = small(Ui.button(ctx, "Pause") { onMain() }, minDp = if (wide) 104 else 0)
        next = small(Ui.button(ctx, "Suivant", primary = false) { session?.skip() })
        // Flèche montante : retour à l'écran de séance en plein écran.
        expand = small(Ui.button(ctx, "▲", primary = false) { onOpen() }, minDp = if (wide) 64 else 0).apply {
            contentDescription = "Passer en plein écran"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        }
        hide = small(Ui.button(ctx, if (cinema) "Plein écran" else "Masquer", primary = false) { onHide() }).apply {
            contentDescription = if (cinema) "Appli en plein écran, séance en affichage discret" else "Ranger le bandeau"
        }
        // Console rangée : retour de l'appli au centre de la console.
        cinemaButton = small(Ui.button(ctx, "Console", primary = false) { onCinema() }).apply {
            contentDescription = "Remettre l'appli au centre de la console de séance"
            visibility = View.GONE
        }
        val buttons = if (cinema) listOf(minus to 1f, plus to 1f, main to 1.4f, next to 1.2f, hide to 1.3f, expand to 0.9f)
        else listOf(minus to 1f, plus to 1f, main to 1.4f, next to 1.2f, cinemaButton to 1.3f, hide to 1.3f, expand to 0.9f)
        if (wide) {
            for ((b, _) in buttons) {
                content.addView(b, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = Ui.dp(ctx, 8)
                })
            }
        } else {
            val row = Ui.horizontal(ctx).apply {
                val h = Ui.dp(ctx, 12)
                setPadding(h, 0, h, Ui.dp(ctx, 10))
            }
            buttons.forEachIndexed { i, (b, w) ->
                if (b !== expand) b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                b.setPadding(Ui.dp(ctx, 4), b.paddingTop, Ui.dp(ctx, 4), b.paddingBottom)
                row.addView(b, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, w).apply {
                    if (i > 0) marginStart = Ui.dp(ctx, 6)
                })
            }
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        if (!wide) {
            // Écran étroit : pas de profil, le bloc de l'étape prend la place libre.
            profile.visibility = View.GONE
            (stepBox.layoutParams as LayoutParams).apply {
                width = 0
                weight = 1f
            }
        }
    }

    private var downY = 0f
    private val flash = Ui.ChamferDrawable(Ui.ACCENT_DARK, Ui.ACCENT, Ui.dp(ctx, 8).toFloat(), Ui.dp(ctx, 2).toFloat())
    private val unflash = Runnable { stepBox.background = null }

    /** Nouvelle étape (mode cinéma) : le bloc de l'étape s'éclaire en orange pendant 6 s. */
    fun announceStep() {
        stepBox.background = flash
        removeCallbacks(unflash)
        postDelayed(unflash, 6000L)
    }

    /** Tout appui sur le bandeau repousse son rangement automatique. */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) onInteract()
        return super.dispatchTouchEvent(ev)
    }

    /** Glisser le bandeau vers le bas le range (les boutons gardent leurs propres appuis). */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> downY = ev.rawY
            android.view.MotionEvent.ACTION_UP ->
                if (!cinema && ev.rawY - downY > Ui.dp(context, 40)) onHide()
        }
        return true
    }

    private fun TextView.singleLine() {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun small(b: Button, minDp: Int = 0): Button = b.apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        minHeight = Ui.dp(context, 48)
        minimumHeight = Ui.dp(context, 48)
        minWidth = Ui.dp(context, minDp)
        minimumWidth = Ui.dp(context, minDp)
        val h = Ui.dp(context, 14)
        setPadding(h, Ui.dp(context, 6), h, Ui.dp(context, 6))
    }

    /** Affiche le bouton « Cinéma » quand le cadre a été rangé par « Masquer ». */
    fun setCinemaAvailable(on: Boolean) {
        cinemaButton.visibility = if (on) View.VISIBLE else View.GONE
    }

    fun bind(s: RunSession) {
        session = s
        profile.setPlan(s.engine.steps)
        update()
    }

    private fun onMain() {
        val s = session ?: return
        when (s.engine.phase) {
            Phase.READY -> s.start()
            Phase.RUNNING -> s.pause()
            Phase.PAUSED -> s.resume()
            Phase.FINISHED -> onOpen()
        }
    }

    fun update() {
        val s = session ?: return
        val e = s.engine
        val step = e.current
        val finished = e.phase == Phase.FINISHED

        title.text = when {
            finished -> "Séance terminée"
            e.phase == Phase.READY -> s.workout.name
            step == null -> s.workout.name
            else -> step.title
        }
        val notice = s.notice ?: if (e.phase == Phase.PAUSED) "En pause" else null
        val nx = e.next
        sub.text = when {
            notice != null -> notice
            finished -> "${Format.duration(e.totalElapsedMs() / 1000.0)}, ${Format.distance(e.totalDistanceM)}"
            e.phase == Phase.READY -> "Prêt à démarrer"
            cinema && nx == null -> "Dernière étape"
            cinema && nx != null ->
                "Ensuite : ${nx.title.lowercase()}, ${Format.endCondition(nx.step.end)} à ${Format.kmh(nx.speedKmh)} km/h"
            nx == null -> "Étape ${e.index + 1} sur ${e.steps.size}, dernière étape"
            else -> "Étape ${e.index + 1} sur ${e.steps.size}, ensuite ${nx.title.lowercase()} à ${Format.kmh(nx.speedKmh)} km/h"
        }
        sub.setTextColor(if (notice != null) Ui.WARN else Ui.MUTED)

        speed.text = if (finished) "--" else Format.kmh(e.targetKmh())

        val remS = e.stepRemainingS()
        val remM = e.stepRemainingM()
        when {
            finished -> {
                remaining.text = "Bravo"
                remainingLabel.text = ""
            }
            e.phase == Phase.READY -> {
                remaining.text = ""
                remainingLabel.text = ""
            }
            remS != null -> {
                remaining.text = Format.duration(Math.ceil(remS))
                remainingLabel.text = "restantes"
            }
            remM != null -> {
                remaining.text = if (remM >= 1000) Format.distance(remM) else "${Math.ceil(remM).toInt()} m"
                remainingLabel.text = "restants"
            }
            else -> {
                remaining.text = Format.duration(e.stepElapsedMs() / 1000.0)
                remainingLabel.text = "touche Suivant"
            }
        }

        val fraction = e.stepProgress() ?: (e.stepElapsedMs() / 60_000.0).coerceAtMost(0.95)
        profile.position = when (e.phase) {
            Phase.READY -> -1.0
            Phase.FINISHED -> 1.0
            else -> profile.positionFor(e.index, fraction)
        }

        main.text = when (e.phase) {
            Phase.READY -> "Démarrer"
            Phase.RUNNING -> "Pause"
            Phase.PAUSED -> "Reprendre"
            Phase.FINISHED -> "Terminer"
        }
        val running = e.phase == Phase.RUNNING || e.phase == Phase.PAUSED
        minus.visibility = if (running) View.VISIBLE else View.GONE
        plus.visibility = if (running) View.VISIBLE else View.GONE
        next.visibility = if (running) View.VISIBLE else View.GONE
    }
}
