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
import android.widget.Toast
import fr.tapissync.App
import fr.tapissync.ui.Ui.addSpaced

/**
 * Choix d'une appli de vidéo ou de musique à ouvrir pendant la séance.
 * L'appli choisie s'ouvre en 16:9 dans le cadre de séance (piliers et bandeau autour).
 */
class CinemaPickerActivity : Activity() {

    private val app get() = App.instance
    private lateinit var status: Ui.StatusLine
    private lateinit var lists: LinearLayout
    private lateinit var others: LinearLayout
    private lateinit var othersButton: android.widget.Button
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = Ui.dp(this, 22)
        val root = Ui.vertical(this).apply { setPadding(pad, pad, pad, pad) }
        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)

        val head = Ui.horizontal(this)
        head.addView(Ui.header(this, "Vidéo", 34f), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(
            Ui.button(this, "Fermer", primary = false) { finish() },
            Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = Ui.dp(this@CinemaPickerActivity, 16)
            },
        )
        root.addView(head)

        status = Ui.status(this)
        root.addSpaced(status, this, 10)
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

        if (app.bar.cinemaActive) {
            root.addSpaced(Ui.button(this, "Quitter le cadre cinéma (affichage discret)", primary = false) {
                app.bar.stopCinema()
                finish()
            }, this, 12)
        }

        root.addSpaced(
            Ui.text(
                this,
                "Si l'appli est déjà ouverte en plein écran, ferme-la d'abord depuis les applis récentes : " +
                    "Android ne déplace pas une fenêtre déjà ouverte.",
                14f, Ui.MUTED,
            ),
            this, 10,
        )

        lists = Ui.vertical(this)
        root.addSpaced(lists, this, 8)
        val apps = CinemaLauncher.installedApps(this)
        val media = apps.filter { it.media }
        val rest = apps.filterNot { it.media }

        lists.addSpaced(Ui.label(this, "Vidéo et musique", 21f), this, 12)
        val grid = Ui.vertical(this)
        lists.addSpaced(grid, this, 8)
        if (media.isEmpty()) {
            grid.addView(Ui.text(this, "Aucune appli de vidéo ou de musique reconnue. Choisis-la dans toutes les applis.", 15f, Ui.MUTED))
        } else {
            fillGrid(grid, media)
        }

        othersButton = Ui.button(this, "Afficher toutes les applis", primary = false) {
            others.visibility = if (others.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            othersButton.text = if (others.visibility == View.VISIBLE) "Masquer les autres applis" else "Afficher toutes les applis"
        }
        lists.addSpaced(othersButton, this, 18)
        others = Ui.vertical(this).apply { visibility = View.GONE }
        fillGrid(others, rest)
        lists.addSpaced(others, this, 8)

        sizeWindow()
    }

    private fun showReadiness() {
        val p = app.prefs
        val l = CinemaLauncher.layout(this)
        val size = "${l.video.width} × ${l.video.height} px"
        when (p.cinemaFreeform) {
            1 -> status.set("Mode cinéma prêt : l'appli s'ouvre en 16:9 ($size) dans le cadre de séance.", Ui.OK)
            0 -> status.set(
                "La dernière fois, la tablette a refusé d'ouvrir l'appli en fenêtre : elle s'ouvrira en plein écran, " +
                    "avec l'affichage discret par-dessus. TapisSync refait le test à chaque ouverture.",
                Ui.WARN,
            )
            else -> status.set(
                "L'appli s'ouvrira en 16:9 ($size) dans le cadre de séance. La première fois, TapisSync ouvre une seconde " +
                    "une petite fenêtre de test pour caler l'image au pixel près.",
                Ui.MUTED,
            )
        }
    }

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

    private fun fillGrid(container: LinearLayout, list: List<LaunchableApp>) {
        val cols = if (resources.configuration.screenWidthDp >= 720) 6 else 4
        var row: LinearLayout? = null
        list.forEachIndexed { i, a ->
            if (i % cols == 0) {
                row = Ui.horizontal(this).apply { gravity = Gravity.TOP }
                container.addSpaced(row!!, this, if (i == 0) 0 else 10)
            }
            row!!.addView(cell(a), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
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

    private fun cell(a: LaunchableApp): View {
        val c = Ui.vertical(this).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = Ui.ChamferDrawable(
                Ui.SURFACE, Ui.BORDER,
                Ui.dp(this@CinemaPickerActivity, 10).toFloat(), Ui.dp(this@CinemaPickerActivity, 1).toFloat(),
            )
            val p = Ui.dp(this@CinemaPickerActivity, 12)
            setPadding(p, p, p, p)
            isClickable = true
            isFocusable = true
            contentDescription = "Ouvrir ${a.label}"
            setOnClickListener { open(a) }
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
        return c
    }

    private fun open(a: LaunchableApp) {
        if (busy) return
        busy = true
        lists.alpha = 0.4f
        if (app.prefs.cinemaFreeform != 1) status.set("Test de l'ouverture en fenêtre…", Ui.ACCENT)
        CinemaLauncher.launch(this, a.packageName) { outcome ->
            val ctx = applicationContext
            when (outcome) {
                CinemaLauncher.Outcome.FRAME -> finish()
                CinemaLauncher.Outcome.PLAIN -> {
                    Toast.makeText(
                        ctx,
                        "Ta tablette a refusé la fenêtre : ${a.label} s'ouvre en plein écran, avec l'affichage discret.",
                        Toast.LENGTH_LONG,
                    ).show()
                    finish()
                }
                CinemaLauncher.Outcome.FAILED -> {
                    busy = false
                    lists.alpha = 1f
                    showReadiness()
                    Toast.makeText(ctx, "Impossible d'ouvrir ${a.label}.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    companion object {
        fun show(ctx: Context) {
            ctx.startActivity(Intent(ctx, CinemaPickerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
