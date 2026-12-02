package fr.tapissync.ui

import android.app.Activity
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
 * Choix d'une appli de vidéo ou de musique à ouvrir pendant la séance.
 * Affiché en panneau au-dessus de l'écran ; l'appli choisie s'ouvre au-dessus du bandeau.
 */
class MediaPickerActivity : Activity() {

    private lateinit var grid: LinearLayout
    private lateinit var others: LinearLayout
    private lateinit var othersButton: android.widget.Button
    private var apps: List<LaunchableApp> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = Ui.dp(this, 22)
        val root = Ui.vertical(this).apply { setPadding(pad, pad, pad, pad) }
        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)

        val head = Ui.horizontal(this)
        head.addView(Ui.header(this, "Médias", 34f), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(Ui.button(this, "Fermer", primary = false) { finish() },
            Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = Ui.dp(this@MediaPickerActivity, 16)
            })
        root.addView(head)

        val windows = MediaLauncher.windowsAvailable(this)
        val info = Ui.status(this)
        info.set(
            if (windows) "L'appli s'ouvre dans une fenêtre au-dessus du bandeau de séance."
            else "L'appli s'ouvre en plein écran, sous le bandeau. Range le bandeau avec Masquer si besoin.",
            if (windows) Ui.OK else Ui.WARN,
        )
        root.addSpaced(info, this, 10)
        if (!windows) {
            root.addSpaced(
                Ui.text(
                    this,
                    "Pour l'ouvrir en fenêtre : Paramètres › Options pour les développeurs › Activer les fenêtres de format libre " +
                        "et Forcer le redimensionnement des activités, puis redémarre la tablette.",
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

        apps = MediaLauncher.installedApps(this)
        val media = apps.filter { it.media }
        val rest = apps.filterNot { it.media }

        root.addSpaced(Ui.label(this, "Vidéo et musique", 21f), this, 20)
        grid = Ui.vertical(this)
        root.addSpaced(grid, this, 8)
        if (media.isEmpty()) {
            grid.addView(Ui.text(this, "Aucune appli de vidéo ou de musique reconnue. Choisis-la dans toutes les applis.", 15f, Ui.MUTED))
        } else {
            fillGrid(grid, media)
        }

        othersButton = Ui.button(this, "Afficher toutes les applis", primary = false) {
            others.visibility = if (others.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            othersButton.text = if (others.visibility == View.VISIBLE) "Masquer les autres applis" else "Afficher toutes les applis"
        }
        root.addSpaced(othersButton, this, 18)
        others = Ui.vertical(this).apply { visibility = View.GONE }
        fillGrid(others, rest)
        root.addSpaced(others, this, 8)

        sizeWindow()
    }

    /** Panneau en haut de l'écran, assez court pour ne pas passer sous le bandeau. */
    private fun sizeWindow() {
        val dm = resources.displayMetrics
        val barH = App.instance.bar.lastBarHeightPx.takeIf { it > 0 } ?: Ui.dp(this, 100)
        val w = minOf(Ui.dp(this, 960), dm.widthPixels - Ui.dp(this, 48))
        val h = (dm.heightPixels - barH - Ui.dp(this, 96)).coerceAtLeast(Ui.dp(this, 280))
        window.setLayout(w, h)
        window.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        window.attributes = window.attributes.apply { y = Ui.dp(this@MediaPickerActivity, 32) }
        window.setBackgroundDrawable(Ui.rounded(Ui.BG, 6, this, Ui.BORDER))
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0.55f)
    }

    private fun fillGrid(container: LinearLayout, list: List<LaunchableApp>) {
        val cols = if (resources.configuration.screenWidthDp >= 720) 6 else 4
        var row: LinearLayout? = null
        list.forEachIndexed { i, app ->
            if (i % cols == 0) {
                row = Ui.horizontal(this).apply { gravity = Gravity.TOP }
                container.addSpaced(row!!, this, if (i == 0) 0 else 10)
            }
            row!!.addView(cell(app), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i % cols != 0) marginStart = Ui.dp(this@MediaPickerActivity, 10)
            })
        }
        // Complète la dernière ligne pour garder des cases de même largeur.
        val r = row ?: return
        val missing = (cols - list.size % cols) % cols
        repeat(missing) {
            r.addView(View(this), Ui.lp(0, 1, 1f).apply { marginStart = Ui.dp(this@MediaPickerActivity, 10) })
        }
    }

    private fun cell(app: LaunchableApp): View {
        val c = Ui.vertical(this).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = Ui.ChamferDrawable(Ui.SURFACE, Ui.BORDER, Ui.dp(this@MediaPickerActivity, 10).toFloat(), Ui.dp(this@MediaPickerActivity, 1).toFloat())
            val p = Ui.dp(this@MediaPickerActivity, 12)
            setPadding(p, p, p, p)
            isClickable = true
            isFocusable = true
            contentDescription = "Ouvrir ${app.label}"
            setOnClickListener { open(app) }
        }
        c.addView(ImageView(this).apply {
            setImageDrawable(app.icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, Ui.lp(Ui.dp(this, 56), Ui.dp(this, 56)))
        c.addSpaced(Ui.label(this, app.label, 16f).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, this, 8)
        return c
    }

    private fun open(app: LaunchableApp) {
        if (MediaLauncher.launch(this, app.packageName)) {
            finish()
        } else {
            Toast.makeText(this, "Impossible d'ouvrir ${app.label}.", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        /** Ouvre le sélecteur depuis n'importe où (écran de séance ou bandeau). */
        fun show(ctx: android.content.Context) {
            ctx.startActivity(Intent(ctx, MediaPickerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
