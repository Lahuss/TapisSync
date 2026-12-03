package fr.tapissync.ui

/** Rectangle en pixels écran (bord gauche et haut inclus, droit et bas exclus). */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    override fun toString(): String = "[$left,$top][$right,$bottom] ${width}×$height"
}

/**
 * Disposition « Cinéma » : la fenêtre de l'appli de streaming en haut au centre, deux piliers
 * de part et d'autre (vitesse, reste de l'étape) et un bandeau en bas sur toute la largeur.
 * La fenêtre inclut la barre de titre qu'Android ajoute aux fenêtres libres : c'est la zone
 * sous cette barre ([video]) qui est exactement en 16:9, pour que l'image ne soit ni déformée
 * ni entourée de bandes noires.
 */
data class CinemaLayout(
    val screenW: Int,
    val screenH: Int,
    val captionPx: Int,
    val window: Box,
    val video: Box,
    val left: Box,
    val right: Box,
    val band: Box,
)

object CinemaGeometry {

    const val DEFAULT_WIDTH_PCT = 83
    const val MIN_WIDTH_PCT = 70
    const val MAX_WIDTH_PCT = 90

    /**
     * Calcule la disposition.
     * @param insetLeft…insetBottom zones réservées par Android (barre d'état, barre de navigation)
     * @param captionPx hauteur de la barre de titre des fenêtres libres
     * @param widthPct largeur souhaitée de la vidéo, en % de la largeur de l'écran
     * @param minBandPx hauteur minimale du bandeau du bas (ses boutons doivent tenir)
     * @param minPillarPx largeur minimale des piliers
     */
    fun compute(
        screenW: Int,
        screenH: Int,
        insetLeft: Int,
        insetTop: Int,
        insetRight: Int,
        insetBottom: Int,
        captionPx: Int,
        widthPct: Int,
        minBandPx: Int,
        minPillarPx: Int,
    ): CinemaLayout {
        val availL = insetLeft
        val availR = screenW - insetRight
        val availT = insetTop
        val availB = screenH - insetBottom
        val availW = (availR - availL).coerceAtLeast(16)

        val pct = widthPct.coerceIn(MIN_WIDTH_PCT, MAX_WIDTH_PCT)
        // Largeur voulue, arrondie au multiple de 16 le plus proche : la hauteur (× 9/16) reste entière.
        val wanted = Math.round(screenW * pct / 100.0 / 16.0).toInt() * 16
        // Limite en hauteur : barre de titre + vidéo + bandeau minimal doivent tenir.
        val maxByHeight = (availB - availT - captionPx - minBandPx).coerceAtLeast(9) * 16 / 9
        // Limite en largeur : deux piliers minimaux de chaque côté.
        val maxByWidth = availW - 2 * minPillarPx
        val w = (minOf(wanted, maxByHeight, maxByWidth) / 16 * 16).coerceAtLeast(160)
        val h = w * 9 / 16

        val x = availL + (availW - w) / 2
        val window = Box(x, availT, x + w, availT + captionPx + h)
        return CinemaLayout(
            screenW = screenW,
            screenH = screenH,
            captionPx = captionPx,
            window = window,
            video = Box(x, availT + captionPx, x + w, window.bottom),
            left = Box(availL, availT, x, window.bottom),
            right = Box(window.right, availT, availR, window.bottom),
            band = Box(availL, window.bottom, availR, availB),
        )
    }
}
