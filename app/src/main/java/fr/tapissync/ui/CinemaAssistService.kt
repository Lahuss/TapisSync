package fr.tapissync.ui

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import fr.tapissync.App
import fr.tapissync.AppLog

/**
 * Assistant du mode vidéo (service d'accessibilité, activé par l'utilisateur).
 *
 * Android place une nouvelle fenêtre « en cascade » quand une autre fenêtre est déjà ouverte
 * sur le bureau. Pour qu'une nouvelle appli s'ouvre pile dans le cadre, l'assistant réduit
 * d'abord l'appli précédente, en touchant le bouton « Réduire » de sa barre de titre.
 * Il permet aussi d'afficher le cadre par-dessus la barre d'état.
 * Il ne lit pas le contenu des applis : seulement la liste des fenêtres et leurs boutons de titre.
 */
class CinemaAssistService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())

    val overlayWindowManager: WindowManager
        get() = getSystemService(Context.WINDOW_SERVICE) as WindowManager

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        AppLog.add("Assistant", "Assistant du mode vidéo actif")
        App.instance.bar.onAssistChanged()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        if (instance === this) {
            instance = null
            AppLog.add("Assistant", "Assistant du mode vidéo arrêté")
            App.instance.bar.onAssistChanged()
        }
    }

    // ---------- Fenêtres ----------

    /** Zone visible de la fenêtre de l'appli [pkg], ou null si elle n'est pas à l'écran. */
    fun appBounds(pkg: String): Box? {
        val list = try {
            windows
        } catch (_: Exception) {
            return null
        }
        for (w in list) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = w.root ?: continue
            if (root.packageName?.toString() != pkg) continue
            val r = Rect()
            w.getBoundsInScreen(r)
            return Box(r.left, r.top, r.right, r.bottom)
        }
        return null
    }

    /** Liste des fenêtres pour le journal de diagnostic. */
    fun describeWindows(): String = try {
        windows.joinToString("; ") { w ->
            val r = Rect()
            w.getBoundsInScreen(r)
            "${w.root?.packageName ?: "?"} type ${w.type} ${r.toShortString()}"
        }
    } catch (e: Exception) {
        "fenêtres illisibles : ${e.message}"
    }

    // ---------- Bouton « Réduire » ----------

    /**
     * Réduit la fenêtre de [pkg], placée dans [l]. Cherche d'abord le bouton « Réduire » de sa
     * barre de titre ; à défaut, le touche à l'endroit où il se trouve sur la tablette.
     * [done] est appelé dans tous les cas, avec vrai si la fenêtre a été réduite.
     */
    fun minimize(pkg: String, l: CinemaLayout, done: (Boolean) -> Unit) {
        val bar = App.instance.bar
        // Le haut du cadre laisse passer les appuis le temps de toucher la barre de titre.
        bar.setTopPassThrough(true)
        main.postDelayed({
            val caption = Box(l.window.left, l.window.top, l.window.right, l.window.top + l.captionPx)
            val visible = appBounds(pkg)
            val aligned = visible != null && isAligned(visible, l, dp(12))
            AppLog.add("Assistant", "Réduction de $pkg (fenêtre ${visible ?: "invisible"}) ; ${describeWindows()}")
            val finish = {
                main.postDelayed({
                    bar.setTopPassThrough(false)
                    val stillThere = appBounds(pkg) != null
                    AppLog.add("Assistant", if (stillThere) "$pkg toujours visible après réduction" else "$pkg réduite")
                    done(!stillThere)
                }, 500L)
            }
            when {
                visible == null -> {
                    // Déjà réduite ou cachée : rien à toucher.
                    bar.setTopPassThrough(false)
                    done(true)
                }
                clickHeaderButton(caption, MINIMIZE_WORDS) -> finish()
                aligned && l.captionPx > 0 -> {
                    // Bouton introuvable dans l'arbre d'accessibilité : appui à sa position.
                    val x = l.window.right - dp(MINIMIZE_FROM_RIGHT_DP).toFloat()
                    val y = l.window.top + l.captionPx / 2f
                    tap(x, y) { finish() }
                }
                else -> {
                    AppLog.add("Assistant", "Fenêtre de $pkg pas à sa place : pas d'appui à l'aveugle")
                    bar.setTopPassThrough(false)
                    done(false)
                }
            }
        }, 200L)
    }

    /** Clique un bouton dont la description contient un des [words], dans la zone [zone]. */
    private fun clickHeaderButton(zone: Box, words: List<String>): Boolean {
        val list = try {
            windows
        } catch (_: Exception) {
            return false
        }
        val tol = dp(8)
        for (w in list) {
            val root = w.root ?: continue
            val node = find(root, 0) { n ->
                val label = ((n.contentDescription ?: n.text)?.toString() ?: "").lowercase()
                if (label.isEmpty() || words.none { label.contains(it) }) return@find false
                val r = Rect()
                n.getBoundsInScreen(r)
                r.centerX() in (zone.left - tol)..(zone.right + tol) && r.centerY() in (zone.top - tol)..(zone.bottom + tol)
            } ?: continue
            var target: AccessibilityNodeInfo? = node
            while (target != null && !target.isClickable) target = target.parent
            val ok = (target ?: node).performAction(AccessibilityNodeInfo.ACTION_CLICK)
            AppLog.add("Assistant", "Bouton « ${node.contentDescription ?: node.text} » touché : $ok")
            if (ok) return true
        }
        return false
    }

    private fun find(n: AccessibilityNodeInfo, depth: Int, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (match(n)) return n
        if (depth > 12) return null
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            find(c, depth + 1, match)?.let { return it }
        }
        return null
    }

    private fun tap(x: Float, y: Float, after: () -> Unit) {
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        AppLog.add("Assistant", "Appui à ${x.toInt()},${y.toInt()}")
        val sent = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = after()
            override fun onCancelled(gestureDescription: GestureDescription?) = after()
        }, null)
        if (!sent) after()
    }

    private fun dp(v: Number): Int = Ui.dp(this, v)

    companion object {
        /** Assistant en marche, ou null s'il n'est pas activé. */
        @Volatile
        var instance: CinemaAssistService? = null
            private set

        /** Mots du bouton « Réduire » de la barre de titre, en français et en anglais. */
        private val MINIMIZE_WORDS = listOf("réduire", "minimi", "reduce")

        /**
         * Position du bouton « Réduire » depuis le bord droit de la fenêtre, mesurée sur la
         * tablette Meswao (166 px à 1,5 : réduire, agrandir, fermer).
         */
        private const val MINIMIZE_FROM_RIGHT_DP = 110.7f

        /** La fenêtre visible [b] occupe-t-elle l'emplacement de la vidéo (barre de titre comprise ou non) ? */
        fun isAligned(b: Box, l: CinemaLayout, tol: Int): Boolean {
            fun near(a: Int, c: Int) = kotlin.math.abs(a - c) <= tol
            return near(b.left, l.video.left) && near(b.right, l.video.right) && near(b.bottom, l.video.bottom) &&
                (near(b.top, l.video.top) || near(b.top, l.window.top))
        }

        /** Vrai si l'assistant est coché dans les réglages d'accessibilité (même s'il n'a pas encore démarré). */
        fun isEnabled(ctx: Context): Boolean {
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return list.split(':').any { it.startsWith(ctx.packageName + "/") }
        }
    }
}
