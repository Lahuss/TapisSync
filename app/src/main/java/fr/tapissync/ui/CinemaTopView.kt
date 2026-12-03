package fr.tapissync.ui

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import fr.tapissync.run.RunSession
import fr.tapissync.run.WorkoutEngine.Phase
import fr.tapissync.workout.Format

/**
 * Haut du cadre Cinéma, du bord de l'écran jusqu'à l'image. Il passe sous la barre d'état
 * (dont les icônes restent visibles) et cache la barre de titre de la fenêtre de l'appli.
 * Dans la place libérée : nom de la séance, temps et distance, avancement, et une ligne
 * de progression orange qui borde le haut de l'image.
 */
class CinemaTopView(ctx: Context, statusPx: Int, totalPx: Int) : LinearLayout(ctx) {

    private val name: TextView
    private val totals: TextView
    private val percent: TextView
    private val strip = StripView(ctx)

    init {
        orientation = VERTICAL
        setBackgroundColor(Ui.BG)
        isClickable = true

        // Zone de la barre d'état : laissée vide, ses icônes s'affichent par-dessus.
        addView(View(ctx), LayoutParams(LayoutParams.MATCH_PARENT, statusPx))

        val row = Ui.horizontal(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            val h = Ui.dp(ctx, 24)
            setPadding(h, 0, h, 0)
        }
        name = Ui.label(ctx, "", 18f, Ui.MUTED).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        row.addView(name, Ui.lp(0, LayoutParams.WRAP_CONTENT, 1f))
        totals = Ui.display(ctx, "", 24f, Ui.TEXT).apply { gravity = Gravity.CENTER_HORIZONTAL }
        row.addView(totals, Ui.lp(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        percent = Ui.label(ctx, "", 18f, Ui.ACCENT).apply {
            gravity = Gravity.END
            maxLines = 1
        }
        row.addView(percent, Ui.lp(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        val stripH = Ui.dp(ctx, 4)
        // Trop peu de place sous la barre d'état (pas de barre de titre) : la ligne de progression seule.
        if (totalPx - statusPx - stripH < Ui.dp(ctx, 26)) row.visibility = View.INVISIBLE
        addView(strip, LayoutParams(LayoutParams.MATCH_PARENT, stripH))
    }

    fun bind(s: RunSession) {
        strip.setPlan(s.engine.steps)
        update(s)
    }

    fun update(s: RunSession) {
        val e = s.engine
        name.text = s.workout.name
        val pos = when (e.phase) {
            Phase.READY -> 0.0
            Phase.FINISHED -> 1.0
            else -> strip.positionFor(e.index, e.stepProgress() ?: (e.stepElapsedMs() / 60_000.0).coerceAtMost(0.95))
        }
        strip.position = pos
        totals.text = "${Format.duration(e.totalElapsedMs() / 1000.0)}   ·   ${Format.distance(e.totalDistanceM)}"
        percent.text = if (e.phase == Phase.FINISHED) "Séance terminée" else "${Math.round(pos * 100)} % de la séance"
    }
}
