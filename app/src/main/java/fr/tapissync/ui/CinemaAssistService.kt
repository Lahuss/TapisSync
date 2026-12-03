package fr.tapissync.ui

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import kotlin.math.abs

/**
 * Assistant du mode vidéo (service d'accessibilité, activé par l'utilisateur).
 *
 * Android ne respecte la position demandée pour une nouvelle fenêtre que si aucune autre fenêtre
 * n'est active sur le bureau ; sinon il la place « en cascade » (au centre ou dans un coin).
 * L'assistant réduit donc les autres fenêtres avant chaque ouverture, vérifie ensuite que
 * l'appli est bien dans le cadre et, sinon, la ferme et la rouvre. Il permet aussi d'afficher
 * le cadre par-dessus la barre d'état.
 * Il ne lit pas le contenu des applis : seulement la liste des fenêtres et les boutons de leur
 * barre de titre (réduire, agrandir, fermer).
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

    override fun onUnbind(intent: Intent?): Boolean {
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

    private fun appWindows(): List<Pair<String, Box>> {
        val list = try {
            windows
        } catch (_: Exception) {
            return emptyList()
        }
        val out = mutableListOf<Pair<String, Box>>()
        for (w in list) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val pkg = w.root?.packageName?.toString() ?: continue
            val r = Rect()
            w.getBoundsInScreen(r)
            out += pkg to Box(r.left, r.top, r.right, r.bottom)
        }
        return out
    }

    /** Zone visible de la fenêtre de l'appli [pkg], ou null si elle n'est pas à l'écran. */
    fun appBounds(pkg: String): Box? = appWindows().firstOrNull { it.first == pkg }?.second

    /** Liste des fenêtres pour le journal de diagnostic. */
    fun describeWindows(): String = appWindows().joinToString("; ") { "${it.first} ${it.second}" }
        .ifEmpty { "aucune fenêtre d'appli" }

    /** Applis à ne jamais réduire : TapisSync, l'interface système, l'écran d'accueil. */
    private fun ignored(): Set<String> {
        val home = try {
            packageManager.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY,
            )?.activityInfo?.packageName
        } catch (_: Exception) {
            null
        }
        return setOfNotNull(packageName, "com.android.systemui", "android", home)
    }

    fun isFullscreen(b: Box): Boolean {
        val s = CinemaLauncher.screen(this)
        return b.width >= s.w - dp(4) && b.height >= s.h - s.top - s.bottom - dp(8)
    }

    // ---------- Boutons de la barre de titre ----------

    /**
     * Réduit toutes les fenêtres d'applis visibles sauf celle de [exceptPkg], une par une.
     * Android place alors la prochaine fenêtre exactement où TapisSync le demande.
     */
    fun minimizeAll(exceptPkg: String?, l: CinemaLayout, done: () -> Unit) {
        val skip = ignored()
        val targets = appWindows().filter { it.first != exceptPkg && it.first !in skip && !isFullscreen(it.second) }
        if (targets.isNotEmpty()) AppLog.add("Assistant", "À réduire : ${targets.joinToString { "${it.first} ${it.second}" }}")
        fun next(i: Int) {
            if (i >= targets.size) {
                done()
                return
            }
            val (pkg, b) = targets[i]
            pressHeader(b, l, MINIMIZE_WORDS, MINIMIZE_FROM_RIGHT_DP) { ok ->
                AppLog.add("Assistant", if (ok) "$pkg réduite" else "$pkg : bouton « Réduire » introuvable")
                main.postDelayed({ next(i + 1) }, if (ok) 550L else 50L)
            }
        }
        next(0)
    }

    /** Ferme la fenêtre [b] de [pkg] (bouton « Fermer » de sa barre de titre). */
    fun close(pkg: String, b: Box, l: CinemaLayout, done: (Boolean) -> Unit) {
        pressHeader(b, l, CLOSE_WORDS, CLOSE_FROM_RIGHT_DP) { ok ->
            AppLog.add("Assistant", if (ok) "$pkg fermée pour être rouverte" else "$pkg : bouton « Fermer » introuvable")
            main.postDelayed({ done(ok) }, if (ok) 700L else 0L)
        }
    }

    /** Agrandit la fenêtre [b] de [pkg] (bouton « Agrandir »). */
    fun maximize(pkg: String, b: Box, l: CinemaLayout, done: (Boolean) -> Unit) {
        pressHeader(b, l, MAXIMIZE_WORDS, MAXIMIZE_FROM_RIGHT_DP) { ok ->
            AppLog.add("Assistant", if (ok) "$pkg agrandie" else "$pkg : bouton « Agrandir » introuvable")
            done(ok)
        }
    }

    /**
     * Touche un bouton de la barre de titre de la fenêtre [b]. Cherche d'abord le bouton par son nom ;
     * à défaut, l'appuie à sa position, mais seulement si la fenêtre a exactement la taille de celles
     * ouvertes par TapisSync (on sait alors où est sa barre de titre). Jamais d'appui à l'aveugle.
     */
    private fun pressHeader(b: Box, l: CinemaLayout, words: List<String>, fromRightDp: Float, after: (Boolean) -> Unit) {
        val cap = l.captionPx
        // La barre de titre est en haut de la fenêtre, ou juste au-dessus si la zone annoncée l'exclut.
        val zone = Box(b.left, b.top - cap, b.right, b.top + cap)
        if (clickHeaderButton(zone, words)) {
            after(true)
            return
        }
        if (cap <= 0) {
            after(false)
            return
        }
        val tol = dp(10)
        val sameWidth = abs(b.width - l.window.width) <= tol
        val headerY = when {
            sameWidth && abs(b.height - l.window.height) <= tol -> b.top + cap / 2f
            sameWidth && abs(b.height - l.video.height) <= tol -> b.top - cap / 2f
            else -> null
        }
        if (headerY == null) {
            after(false)
            return
        }
        tap(b.right - dp(fromRightDp).toFloat(), headerY) { after(true) }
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
            // Le cadre et le fondu au noir de TapisSync ne contiennent aucun bouton de fenêtre.
            if (w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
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

        /** Noms des boutons de la barre de titre, en français et en anglais. */
        private val MINIMIZE_WORDS = listOf("réduire", "minimi")
        private val MAXIMIZE_WORDS = listOf("agrandir", "maximi")
        private val CLOSE_WORDS = listOf("fermer", "close")

        /**
         * Position des boutons depuis le bord droit de la fenêtre, mesurée sur la tablette Meswao
         * (à 1,5 : réduire 166 px, agrandir 96 px, fermer 32 px).
         */
        private const val MINIMIZE_FROM_RIGHT_DP = 110.7f
        private const val MAXIMIZE_FROM_RIGHT_DP = 64f
        private const val CLOSE_FROM_RIGHT_DP = 21.3f

        /** La fenêtre visible [b] occupe-t-elle l'emplacement de la vidéo (barre de titre comprise ou non) ? */
        fun isAligned(b: Box, l: CinemaLayout, tol: Int): Boolean {
            fun near(a: Int, c: Int) = abs(a - c) <= tol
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
