package fr.tapissync.ui

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import fr.tapissync.App
import kotlin.math.abs

/**
 * Petite fenêtre de test, ouverte une fois à l'emplacement prévu pour la vidéo.
 * Elle mesure ce qu'Android lui a réellement donné (position, taille, barre de titre)
 * puis se ferme aussitôt. TapisSync s'en sert pour caler la vidéo pile dans le cadre.
 */
class WindowProbeActivity : Activity() {

    private var measured = false
    private lateinit var content: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = FrameLayout(this).apply { setBackgroundColor(Ui.BG) }
        content.addView(
            Ui.label(this, "TapisSync prépare le mode Console…", 24f, Ui.ACCENT),
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        setContentView(content)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Laisse le temps à l'animation d'ouverture de la fenêtre de se terminer.
        if (hasFocus && !measured) content.postDelayed(::measure, 600L)
    }

    override fun onResume() {
        super.onResume()
        // Sécurité si la fenêtre ne reçoit jamais le focus.
        content.postDelayed({ if (!measured) measure() }, 2500L)
    }

    private fun measure() {
        if (measured || isFinishing) return
        measured = true
        val decor = window.decorView
        val bounds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds.let { Box(it.left, it.top, it.right, it.bottom) }
        } else {
            val loc = IntArray(2)
            decor.getLocationOnScreen(loc)
            Box(loc[0], loc[1], loc[0] + decor.width, loc[1] + decor.height)
        }
        // Barre de titre : annoncée comme marge par Android, ou contenu décalé vers le bas.
        val captionInset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            decor.rootWindowInsets?.getInsets(WindowInsets.Type.captionBar())?.top ?: 0
        } else {
            0
        }
        val root = findViewById<View>(android.R.id.content)
        val loc = IntArray(2)
        root.getLocationOnScreen(loc)
        val offset = loc[1] - bounds.top
        val caption = maxOf(captionInset, offset).coerceIn(0, Ui.dp(this, 96))

        val r = intent.getIntArrayExtra(EXTRA_BOUNDS)
        val requested = if (r != null && r.size == 4) Box(r[0], r[1], r[2], r[3]) else bounds
        val screen = CinemaLauncher.screen(this)
        val freeform = bounds.width < screen.w - Ui.dp(this, 4) &&
            abs(bounds.width - requested.width) <= requested.width * 0.1 &&
            abs(bounds.height - requested.height) <= requested.height * 0.15

        val result = ProbeResult(freeform, caption, requested, bounds)
        finishAndRemoveTask()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        // Résultat transmis une fois la fenêtre de test fermée : tant qu'elle est ouverte, Android
        // placerait la vraie appli en cascade à côté d'elle au lieu de la mettre dans le cadre.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            App.instance.probeListener?.invoke(result)
        }, 700L)
    }

    companion object {
        const val EXTRA_BOUNDS = "bounds"
    }
}
