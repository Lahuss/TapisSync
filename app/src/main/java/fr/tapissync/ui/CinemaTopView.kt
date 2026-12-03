package fr.tapissync.ui

import android.content.Context
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import fr.tapissync.run.RunSession
import fr.tapissync.run.WorkoutEngine.Phase
import fr.tapissync.workout.Format
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Une appli du mode vidéo, telle qu'affichée en haut du cadre. */
data class FrameApp(val packageName: String, val label: String, val icon: Drawable?)

/**
 * Haut du cadre Cinéma, du bord de l'écran jusqu'à l'image. Il cache la barre de titre de la
 * fenêtre de l'appli. Avec l'assistant, il passe aussi par-dessus la barre d'état : l'heure
 * est alors affichée ici.
 * Contenu : nom de la séance, temps, distance et avancement, puis les icônes des applis du mode
 * vidéo (un appui bascule sur l'appli) et une ligne de progression orange au ras de l'image.
 */
class CinemaTopView(
    ctx: Context,
    statusPx: Int,
    totalPx: Int,
    private val showClock: Boolean,
    apps: List<FrameApp>,
    private val onPick: (String) -> Unit,
    private val onMore: () -> Unit,
) : LinearLayout(ctx) {

    private val clock: TextView
    private val name: TextView
    private val totals: TextView
    private val strip = StripView(ctx)
    private val appViews = mutableListOf<Pair<String, View>>()
    private val clockFmt = SimpleDateFormat("HH:mm", Locale.FRANCE)
    // Un fond par vue : un même Drawable ne peut pas servir à plusieurs vues.
    private fun selected() = Ui.ChamferDrawable(Ui.ACCENT_DARK, Ui.ACCENT, Ui.dp(context, 7).toFloat(), Ui.dp(context, 2).toFloat())
    private fun normal() = Ui.ChamferDrawable(Ui.SURFACE, Ui.BORDER, Ui.dp(context, 7).toFloat(), Ui.dp(context, 1).toFloat())

    init {
        orientation = VERTICAL
        setBackgroundColor(Ui.BG)
        isClickable = true

        // Zone de la barre d'état : laissée vide, ses icônes s'affichent par-dessus.
        if (statusPx > 0) addView(View(ctx), LayoutParams(LayoutParams.MATCH_PARENT, statusPx))

        val stripH = Ui.dp(ctx, 4)
        val rowH = totalPx - statusPx - stripH
        val row = Ui.horizontal(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            val h = Ui.dp(ctx, 20)
            setPadding(h, 0, h, 0)
        }

        // À gauche : heure (si la barre d'état est couverte) et nom de la séance
        val left = Ui.horizontal(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        clock = Ui.display(ctx, "", 24f, Ui.TEXT).apply {
            visibility = if (showClock) View.VISIBLE else View.GONE
            setPadding(0, 0, Ui.dp(ctx, 16), 0)
        }
        left.addView(clock)
        name = Ui.label(ctx, "", 18f, Ui.MUTED).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        left.addView(name, Ui.lp(0, LayoutParams.WRAP_CONTENT, 1f))
        row.addView(left, Ui.lp(0, LayoutParams.WRAP_CONTENT, 1f))

        // Au centre : temps, distance, avancement
        totals = Ui.display(ctx, "", 24f, Ui.TEXT).apply { gravity = Gravity.CENTER_HORIZONTAL }
        row.addView(totals, Ui.lp(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        // À droite : les applis du mode vidéo
        val right = Ui.horizontal(ctx).apply { gravity = Gravity.CENTER_VERTICAL or Gravity.END }
        val size = minOf(Ui.dp(ctx, 46), (rowH - Ui.dp(ctx, 6)).coerceAtLeast(Ui.dp(ctx, 28)))
        for (a in apps.take(MAX_APPS)) {
            val v = ImageView(ctx).apply {
                setImageDrawable(a.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                val p = Ui.dp(ctx, 5)
                setPadding(p, p, p, p)
                background = normal()
                contentDescription = "Passer à ${a.label}"
                isClickable = true
                isFocusable = true
                setOnClickListener { onPick(a.packageName) }
            }
            right.addView(v, Ui.lp(size, size).apply { marginStart = Ui.dp(ctx, 8) })
            appViews += a.packageName to v
        }
        val more = Ui.label(ctx, if (apps.isEmpty()) "Applis vidéo" else "Applis", 17f, Ui.TEXT).apply {
            gravity = Gravity.CENTER
            background = normal()
            val p = Ui.dp(ctx, 12)
            setPadding(p, 0, p, 0)
            contentDescription = "Choisir les applis du mode vidéo"
            isClickable = true
            isFocusable = true
            setOnClickListener { onMore() }
        }
        right.addView(more, Ui.lp(LayoutParams.WRAP_CONTENT, size).apply { marginStart = Ui.dp(ctx, 8) })
        row.addView(right, Ui.lp(0, LayoutParams.WRAP_CONTENT, 1f))

        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        // Trop peu de place (pas de barre de titre) : la ligne de progression seule.
        if (rowH < Ui.dp(ctx, 26)) row.visibility = View.INVISIBLE
        addView(strip, LayoutParams(LayoutParams.MATCH_PARENT, stripH))
    }

    fun bind(s: RunSession, current: String?) {
        strip.setPlan(s.engine.steps)
        setCurrent(current)
        update(s)
    }

    /** Met en avant l'appli actuellement dans le cadre. */
    fun setCurrent(pkg: String?) {
        for ((p, v) in appViews) v.background = if (p == pkg) selected() else normal()
    }

    fun update(s: RunSession) {
        val e = s.engine
        if (showClock) clock.text = clockFmt.format(Date())
        name.text = s.workout.name
        val pos = when (e.phase) {
            Phase.READY -> 0.0
            Phase.FINISHED -> 1.0
            else -> strip.positionFor(e.index, e.stepProgress() ?: (e.stepElapsedMs() / 60_000.0).coerceAtMost(0.95))
        }
        strip.position = pos
        totals.text = "${Format.duration(e.totalElapsedMs() / 1000.0)}   ·   ${Format.distance(e.totalDistanceM)}   ·   " +
            if (e.phase == Phase.FINISHED) "terminé" else "${Math.round(pos * 100)} %"
    }

    companion object {
        /** Nombre d'icônes d'applis affichées en haut du cadre. */
        const val MAX_APPS = 6
    }
}
