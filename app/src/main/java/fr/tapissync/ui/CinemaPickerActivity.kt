package fr.tapissync.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import fr.tapissync.App
import fr.tapissync.ui.Ui.addSpaced

/**
 * Applis du mode vidéo : choix de l'appli à ouvrir dans le cadre de séance,
 * et modification de la liste (ajouter les applis utilisées, retirer les autres).
 */
class CinemaPickerActivity : Activity() {

    private val app get() = App.instance
    private lateinit var root: LinearLayout
    private var status: Ui.StatusLine? = null
    private var grid: LinearLayout? = null
    private var busy = false
    private var editing = false
    private var all: List<LaunchableApp> = emptyList()
    private val chosen = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = Ui.dp(this, 22)
        root = Ui.vertical(this).apply { setPadding(pad, pad, pad, pad) }
        setContentView(ScrollView(this).apply { addView(root) })
        all = CinemaLauncher.installedApps(this)
        chosen += CinemaLauncher.favoriteApps(this).map { it.packageName }
        editing = intent.getBooleanExtra(EXTRA_EDIT, false)
        build()
        sizeWindow()
    }

    override fun onStart() {
        super.onStart()
        // Le cadre de séance s'efface tant que ce panneau est ouvert.
        app.bar.pickerVisible = true
    }

    override fun onStop() {
        app.bar.pickerVisible = false
        super.onStop()
    }

    private fun build() {
        root.removeAllViews()
        if (editing) buildEdit() else buildChoose()
    }

    private fun head(title: String, button: String, onClick: () -> Unit) {
        val head = Ui.horizontal(this)
        head.addView(Ui.header(this, title, 34f), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(
            Ui.button(this, button, primary = false) { onClick() },
            Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = Ui.dp(this@CinemaPickerActivity, 16)
            },
        )
        root.addView(head)
    }

    // ---------- Choix de l'appli ----------

    private fun buildChoose() {
        head("Vidéo", "Fermer") { finish() }

        val st = Ui.status(this)
        status = st
        root.addSpaced(st, this, 10)
        showReadiness()

        if (app.prefs.cinemaFreeform == 0) {
            root.addSpaced(
                Ui.text(
                    this,
                    "Pour l'ouvrir en fenêtre : Paramètres › Options pour les développeurs › Activer les fenêtres de format libre " +
                        "et Forcer le redimensionnement des activités, puis redémarre la tablette. TapisSync refera le test tout seul.",
                    14f, Ui.MUTED,
                ),
                this, 4,
            )
            root.addSpaced(Ui.button(this, "Ouvrir les options pour les développeurs", primary = false) {
                try {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {
                    Toast.makeText(this, "Active d'abord les options pour les développeurs.", Toast.LENGTH_LONG).show()
                }
            }, this, 8)
        }

        if (CinemaAssistService.instance == null) {
            root.addSpaced(
                Ui.text(
                    this,
                    "Pour passer d'une appli à l'autre sans fenêtre décalée, active l'assistant du mode vidéo : " +
                        "il réduit l'appli précédente avant d'ouvrir la suivante.",
                    14f, Ui.MUTED,
                ),
                this, 10,
            )
            root.addSpaced(Ui.button(this, "Activer l'assistant du mode vidéo", primary = false) {
                openAccessibilitySettings(this)
            }, this, 8)
        }

        if (app.bar.cinemaActive) {
            root.addSpaced(Ui.button(this, "Quitter le mode Console (affichage discret)", primary = false) {
                app.bar.stopCinema()
                finish()
            }, this, 12)
        }

        val titleRow = Ui.horizontal(this).apply { gravity = Gravity.CENTER_VERTICAL }
        titleRow.addView(Ui.label(this, "Mes applis vidéo", 21f), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        titleRow.addView(Ui.button(this, "Modifier la liste", primary = false) {
            editing = true
            build()
        })
        root.addSpaced(titleRow, this, 16)

        val g = Ui.vertical(this)
        grid = g
        root.addSpaced(g, this, 10)
        val favorites = chosen.mapNotNull { pkg -> all.find { it.packageName == pkg } }
        if (favorites.isEmpty()) {
            g.addView(Ui.text(this, "Ta liste est vide. Touche « Modifier la liste » pour ajouter les applis que tu utilises.", 15f, Ui.MUTED))
        } else {
            fillGrid(g, favorites) { open(it) }
        }

        root.addSpaced(
            Ui.text(
                this,
                "Pendant la séance, les ${CinemaTopView.MAX_APPS} premières applis de la liste sont aussi en haut du cadre : " +
                    "touche une icône pour passer d'une appli à l'autre.",
                14f, Ui.MUTED,
            ),
            this, 14,
        )
    }

    private fun showReadiness() {
        val st = status ?: return
        val p = app.prefs
        val l = CinemaLauncher.layout(this)
        val size = "${l.video.width} × ${l.video.height} px"
        when (p.cinemaFreeform) {
            1 -> st.set("Mode Console prêt : l'appli s'ouvre en 16:9 ($size) au centre de la console de séance.", Ui.OK)
            0 -> st.set(
                "La dernière fois, la tablette a refusé d'ouvrir l'appli en fenêtre : elle s'ouvrira en plein écran, " +
                    "avec l'affichage discret par-dessus. TapisSync refait le test à chaque ouverture.",
                Ui.WARN,
            )
            else -> st.set(
                "L'appli s'ouvrira en 16:9 ($size) dans le cadre de séance. La première fois, TapisSync ouvre une seconde " +
                    "une petite fenêtre de test pour caler l'image au pixel près.",
                Ui.MUTED,
            )
        }
    }

    private fun open(a: LaunchableApp) {
        if (busy) return
        busy = true
        val ctx = applicationContext
        if (app.bar.cinemaActive && app.prefs.cinemaFreeform == 1) {
            // Changement d'appli : fondu au noir, puis le panneau se ferme pour que l'assistant
            // puisse réduire l'appli actuelle sans rien toucher d'autre.
            app.bar.showCurtain(full = true) {
                finish()
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    CinemaLauncher.launch(ctx, a.packageName) { report(ctx, a, it) }
                }, 300L)
            }
            return
        }
        grid?.alpha = 0.4f
        if (app.prefs.cinemaFreeform != 1) status?.set("Test de l'ouverture en fenêtre…", Ui.ACCENT)
        CinemaLauncher.launch(this, a.packageName) { outcome ->
            report(ctx, a, outcome)
            if (outcome == CinemaLauncher.Outcome.FAILED) {
                busy = false
                grid?.alpha = 1f
                showReadiness()
            } else {
                finish()
            }
        }
    }

    private fun report(ctx: Context, a: LaunchableApp, outcome: CinemaLauncher.Outcome) {
        when (outcome) {
            CinemaLauncher.Outcome.FRAME -> {}
            CinemaLauncher.Outcome.PLAIN -> Toast.makeText(
                ctx,
                "Ta tablette a refusé la fenêtre : ${a.label} s'ouvre en plein écran, avec l'affichage discret.",
                Toast.LENGTH_LONG,
            ).show()
            CinemaLauncher.Outcome.FAILED -> Toast.makeText(ctx, "Impossible d'ouvrir ${a.label}.", Toast.LENGTH_LONG).show()
        }
    }

    // ---------- Modification de la liste ----------

    private fun buildEdit() {
        head("Applis du mode vidéo", "Terminé") { saveAndBack() }
        root.addSpaced(
            Ui.text(
                this,
                "Touche une appli pour l'ajouter à ta liste ou l'en retirer. Les applis retenues sont en orange, " +
                    "dans l'ordre où tu les as ajoutées ; les ${CinemaTopView.MAX_APPS} premières apparaissent en haut du cadre.",
                15f, Ui.MUTED,
            ),
            this, 8,
        )
        val media = all.filter { it.media }
        val rest = all.filterNot { it.media }
        if (media.isNotEmpty()) {
            root.addSpaced(Ui.label(this, "Vidéo et musique", 21f), this, 16)
            val g = Ui.vertical(this)
            root.addSpaced(g, this, 8)
            fillGrid(g, media, ::toggle)
        }
        root.addSpaced(Ui.label(this, "Toutes les autres applis", 21f), this, 18)
        val g2 = Ui.vertical(this)
        root.addSpaced(g2, this, 8)
        fillGrid(g2, rest, ::toggle)
        root.addSpaced(Ui.button(this, "Terminé") { saveAndBack() }, this, 18)
    }

    private fun toggle(a: LaunchableApp) {
        if (!chosen.remove(a.packageName)) chosen += a.packageName
        // Met à jour la case touchée sans tout reconstruire (garde la position dans la liste).
        cells[a.packageName]?.let { styleCell(it, a) }
    }

    private fun saveAndBack() {
        app.prefs.videoApps = chosen.toList()
        // Le haut du cadre affichera la nouvelle liste.
        app.bar.onAssistChanged()
        if (intent.getBooleanExtra(EXTRA_EDIT, false)) {
            finish()
        } else {
            editing = false
            build()
        }
    }

    // ---------- Grille ----------

    private val cells = mutableMapOf<String, LinearLayout>()

    /** Panneau centré en haut de l'écran. */
    private fun sizeWindow() {
        val dm = resources.displayMetrics
        val w = minOf(Ui.dp(this, 960), dm.widthPixels - Ui.dp(this, 48))
        val h = (dm.heightPixels - Ui.dp(this, 96)).coerceAtLeast(Ui.dp(this, 280))
        window.setLayout(w, h)
        window.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        window.attributes = window.attributes.apply { y = Ui.dp(this@CinemaPickerActivity, 32) }
        window.setBackgroundDrawable(Ui.rounded(Ui.BG, 6, this, Ui.BORDER))
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0.55f)
    }

    private fun fillGrid(container: LinearLayout, list: List<LaunchableApp>, onTap: (LaunchableApp) -> Unit) {
        val cols = if (resources.configuration.screenWidthDp >= 720) 6 else 4
        var row: LinearLayout? = null
        list.forEachIndexed { i, a ->
            if (i % cols == 0) {
                row = Ui.horizontal(this).apply { gravity = Gravity.TOP }
                container.addSpaced(row!!, this, if (i == 0) 0 else 10)
            }
            row!!.addView(cell(a, onTap), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i % cols != 0) marginStart = Ui.dp(this@CinemaPickerActivity, 10)
            })
        }
        // Complète la dernière ligne pour garder des cases de même largeur.
        val r = row ?: return
        val missing = (cols - list.size % cols) % cols
        repeat(missing) {
            r.addView(View(this), Ui.lp(0, 1, 1f).apply { marginStart = Ui.dp(this@CinemaPickerActivity, 10) })
        }
    }

    private fun cell(a: LaunchableApp, onTap: (LaunchableApp) -> Unit): View {
        val c = Ui.vertical(this).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            val p = Ui.dp(this@CinemaPickerActivity, 12)
            setPadding(p, p, p, p)
            isClickable = true
            isFocusable = true
            setOnClickListener { onTap(a) }
        }
        c.addView(ImageView(this).apply {
            setImageDrawable(a.icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, Ui.lp(Ui.dp(this, 56), Ui.dp(this, 56)))
        c.addSpaced(Ui.label(this, a.label, 16f).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, this, 8)
        cells[a.packageName] = c
        styleCell(c, a)
        return c
    }

    private fun styleCell(c: LinearLayout, a: LaunchableApp) {
        val on = editing && a.packageName in chosen
        val d = Ui.dp(this, 10).toFloat()
        c.background = if (on) Ui.ChamferDrawable(Ui.ACCENT_DARK, Ui.ACCENT, d, Ui.dp(this, 2).toFloat())
        else Ui.ChamferDrawable(Ui.SURFACE, Ui.BORDER, d, Ui.dp(this, 1).toFloat())
        val label = c.getChildAt(1) as? TextView
        label?.setTextColor(if (on) Ui.ACCENT else Ui.TEXT)
        c.contentDescription = when {
            !editing -> "Ouvrir ${a.label}"
            on -> "${a.label}, dans la liste : toucher pour la retirer"
            else -> "${a.label}, hors de la liste : toucher pour l'ajouter"
        }
    }

    companion object {
        private const val EXTRA_EDIT = "edit"

        fun show(ctx: Context, edit: Boolean = false) {
            ctx.startActivity(
                Intent(ctx, CinemaPickerActivity::class.java)
                    .putExtra(EXTRA_EDIT, edit)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }

        /** Ouvre les réglages d'accessibilité, où s'active l'assistant du mode vidéo. */
        fun openAccessibilitySettings(ctx: Context) {
            try {
                ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
            }
            Toast.makeText(
                ctx,
                "Choisis « TapisSync : assistant du mode vidéo » puis active-le. S'il est grisé : Paramètres › Applis › TapisSync › ⋮ › Autoriser les paramètres restreints.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }
}
