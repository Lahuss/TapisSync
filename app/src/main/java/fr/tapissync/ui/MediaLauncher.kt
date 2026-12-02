package fr.tapissync.ui

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.Settings
import android.view.WindowInsets
import android.view.WindowManager
import fr.tapissync.App
import fr.tapissync.AppLog

/** Une appli que l'on peut ouvrir depuis TapisSync. */
data class LaunchableApp(val packageName: String, val label: String, val icon: Drawable?, val media: Boolean)

/**
 * Ouvre les applis de vidéo et de musique au-dessus du bandeau de séance.
 * Si la tablette gère les fenêtres de format libre, l'appli s'ouvre dans une fenêtre
 * qui occupe l'écran sauf la place du bandeau ; sinon elle s'ouvre en plein écran.
 */
object MediaLauncher {

    /** Mots qui désignent une appli de vidéo, de musique ou d'entraînement vidéo. */
    private val MEDIA_HINTS = listOf(
        "netflix", "youtube", "kinomap", "spotify", "deezer", "avod", "primevideo", "disney",
        "canal", "plex", "videolan", "vlc", "twitch", "molotov", "arte", "francetv", "pluzz",
        "m6", "tf1", "music", "tidal", "qobuz", "podcast", "radio", "kodi", "zwift", "rouvy",
        "peloton", "salto", "crunchyroll", "paramount", "hbo", "max", "apple.atve", "soundcloud",
    )

    /** Vrai si la tablette déclare gérer les fenêtres libres (ou si l'option développeur est active). */
    fun windowsAvailable(ctx: Context): Boolean {
        val feature = ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)
        val devOption = try {
            Settings.Global.getInt(ctx.contentResolver, "enable_freeform_support", 0) == 1
        } catch (_: Exception) {
            false
        }
        return feature || devOption
    }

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

    /** Zone de la fenêtre : tout l'écran, moins les barres système et la hauteur du bandeau. */
    fun windowBounds(ctx: Context): Rect {
        val barHeight = App.instance.bar.lastBarHeightPx.takeIf { it > 0 } ?: Ui.dp(ctx, 100)
        val wm = ctx.getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = wm.maximumWindowMetrics
            val b = metrics.bounds
            val ins = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
            Rect(b.left + ins.left, b.top + ins.top, b.right - ins.right, b.bottom - ins.bottom - barHeight)
        } else {
            val dm = ctx.resources.displayMetrics
            Rect(0, Ui.dp(ctx, 24), dm.widthPixels, dm.heightPixels - Ui.dp(ctx, 48) - barHeight)
        }
    }

    /** Ouvre l'appli ; renvoie faux si elle ne peut pas être lancée. */
    fun launch(ctx: Context, pkg: String): Boolean {
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val bounds = windowBounds(ctx)
        // Sans fenêtres libres, Android ignore simplement ces dimensions : plein écran.
        val options = ActivityOptions.makeBasic().setLaunchBounds(bounds)
        return try {
            ctx.startActivity(intent, options.toBundle())
            App.instance.prefs.addRecentMediaApp(pkg)
            AppLog.add("Médias", "Ouverture de $pkg dans $bounds (fenêtres ${if (windowsAvailable(ctx)) "oui" else "non"})")
            true
        } catch (e: Exception) {
            AppLog.add("Médias", "Ouverture impossible de $pkg : ${e.message}")
            false
        }
    }
}
