package fr.tapissync.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import fr.tapissync.run.RunSession
import fr.tapissync.run.WorkoutEngine.Phase
import fr.tapissync.workout.Format
import kotlin.math.ceil

/**
 * Pilier du cadre Cinéma, de part et d'autre de la vidéo.
 * - [Kind.SPEED] : vitesse cible (grand chiffre orange) et allure ;
 * - [Kind.REMAINING] : temps ou distance restante de l'étape, et numéro d'étape.
 * Les tailles de texte suivent la largeur du pilier, pour rester lisibles quelle que soit
 * la taille choisie pour la vidéo.
 */
class PillarView(ctx: Context, private val kind: Kind) : View(ctx) {

    enum class Kind { SPEED, REMAINING }

    private var label = ""
    private var labelColor = Ui.MUTED
    private var value = "--"
    private var valueColor = if (kind == Kind.SPEED) Ui.ACCENT else Ui.TEXT
    private var unit = ""
    private var value2 = ""
    private var value2Color = Ui.TEXT
    private var unit2 = ""

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Ui.label
        textAlign = Paint.Align.CENTER
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Ui.display
        textAlign = Paint.Align.CENTER
    }
    private val bounds = Rect()

    init {
        setBackgroundColor(Ui.BG)
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun update(s: RunSession) {
        val e = s.engine
        val finished = e.phase == Phase.FINISHED
        val paused = e.phase == Phase.PAUSED
        when (kind) {
            Kind.SPEED -> {
                val t = if (finished) null else e.targetKmh()
                set(
                    label = if (paused) "Pause" else "Vitesse",
                    labelColor = if (paused) Ui.WARN else Ui.MUTED,
                    value = t?.let { Format.kmh(it) } ?: "--",
                    unit = "km/h",
                    value2 = t?.let { Format.pace(it) } ?: "",
                    unit2 = if (t != null) "min/km" else "",
                )
            }
            Kind.REMAINING -> {
                val n = e.steps.size
                val stepText = "${(e.index + 1).coerceIn(1, n.coerceAtLeast(1))}/$n"
                val remS = e.stepRemainingS()
                val remM = e.stepRemainingM()
                when {
                    finished -> set(
                        "Total", Ui.MUTED,
                        if (e.totalDistanceM >= 1000) Format.num2(e.totalDistanceM / 1000.0) else "${Math.round(e.totalDistanceM)}",
                        if (e.totalDistanceM >= 1000) "km" else "mètres",
                        Format.duration(e.totalElapsedMs() / 1000.0), "durée",
                    )
                    e.phase == Phase.READY -> set("Reste", Ui.MUTED, "--", "", stepText, "étape")
                    remS != null -> set("Reste", Ui.MUTED, Format.duration(ceil(remS)), "min", stepText, "étape")
                    remM != null -> if (remM >= 1000) {
                        set("Reste", Ui.MUTED, Format.num2(remM / 1000.0), "km", stepText, "étape")
                    } else {
                        set("Reste", Ui.MUTED, "${ceil(remM).toInt()}", "mètres", stepText, "étape")
                    }
                    else -> set("Écoulé", Ui.MUTED, Format.duration(e.stepElapsedMs() / 1000.0), "puis Suivant", stepText, "étape")
                }
                valueColor = if (paused) Ui.WARN else Ui.TEXT
                value2Color = Ui.ACCENT
            }
        }
        contentDescription = "$label $value $unit, $value2 $unit2"
        invalidate()
    }

    private fun set(label: String, labelColor: Int, value: String, unit: String, value2: String, unit2: String) {
        this.label = label
        this.labelColor = labelColor
        this.value = value
        this.unit = unit
        this.value2 = value2
        this.unit2 = unit2
    }

    private fun lineHeight(p: Paint): Float = p.fontMetrics.let { it.descent - it.ascent }

    private fun capHeight(p: Paint): Float {
        p.getTextBounds("8", 0, 1, bounds)
        return bounds.height().toFloat()
    }

    /** Taille de texte qui fait tenir [s] dans [maxW], sans dépasser [size]. */
    private fun fit(p: Paint, s: String, size: Float, maxW: Float): Float {
        p.textSize = size
        val w = p.measureText(s)
        return if (w > maxW && w > 0) size * maxW / w else size
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val maxW = w * 0.86f
        val cx = w / 2f

        // Proportions de la maquette « Cinéma » (pilier de 160 px : 20 / 76 / 34 / 18 px).
        var scale = 1f
        var labelSize = 0f
        var valueSize = 0f
        var value2Size = 0f
        var unit2Size = 0f
        var total = 0f
        for (pass in 0 until 2) {
            val base = w * 0.125f * scale
            labelSize = minOf(fit(labelPaint, label, base, maxW), fit(labelPaint, unit, base, maxW))
            valueSize = fit(valuePaint, value, w * 0.475f * scale, maxW)
            value2Size = fit(valuePaint, value2, w * 0.21f * scale, maxW)
            unit2Size = fit(labelPaint, unit2, w * 0.11f * scale, maxW)
            labelPaint.textSize = labelSize
            val lh = lineHeight(labelPaint)
            valuePaint.textSize = valueSize
            val vh = capHeight(valuePaint)
            valuePaint.textSize = value2Size
            val v2h = capHeight(valuePaint)
            labelPaint.textSize = unit2Size
            val u2h = lineHeight(labelPaint)
            total = lh + valueSize * 0.22f + vh + valueSize * 0.12f + lh +
                if (value2.isNotEmpty()) valueSize * 0.4f + v2h + value2Size * 0.25f + u2h else 0f
            // Pilier peu haut : tout est réduit d'autant.
            if (total > h * 0.9f) scale *= h * 0.9f / total else break
        }

        var y = (h - total) / 2f

        // Libellé (« Vitesse », « Reste »)
        labelPaint.textSize = labelSize
        labelPaint.color = labelColor
        var fm = labelPaint.fontMetrics
        canvas.drawText(label, cx, y - fm.ascent, labelPaint)
        y += fm.descent - fm.ascent + valueSize * 0.22f

        // Grand chiffre
        valuePaint.textSize = valueSize
        valuePaint.color = valueColor
        if (kind == Kind.SPEED && valueColor == Ui.ACCENT) {
            valuePaint.setShadowLayer(valueSize * 0.2f, 0f, 0f, 0xAAFF6A00.toInt())
        } else {
            valuePaint.clearShadowLayer()
        }
        val vh = capHeight(valuePaint)
        canvas.drawText(value, cx, y + vh, valuePaint)
        valuePaint.clearShadowLayer()
        y += vh + valueSize * 0.12f

        // Unité
        labelPaint.color = Ui.MUTED
        canvas.drawText(unit, cx, y - fm.ascent, labelPaint)
        y += fm.descent - fm.ascent

        if (value2.isEmpty()) return
        y += valueSize * 0.4f

        // Chiffre secondaire (allure, numéro d'étape)
        valuePaint.textSize = value2Size
        valuePaint.color = value2Color
        val v2h = capHeight(valuePaint)
        canvas.drawText(value2, cx, y + v2h, valuePaint)
        y += v2h + value2Size * 0.25f

        labelPaint.textSize = unit2Size
        labelPaint.color = Ui.MUTED
        fm = labelPaint.fontMetrics
        canvas.drawText(unit2, cx, y - fm.ascent, labelPaint)
    }
}
