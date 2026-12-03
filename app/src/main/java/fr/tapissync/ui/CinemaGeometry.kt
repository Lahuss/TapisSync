package fr.tapissync.ui

/** Rectangle en pixels écran (bord gauche et haut inclus, droit et bas exclus). */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val area: Int get() = width * height
    override fun toString(): String = "[$left,$top][$right,$bottom] ${width}×$height"
}

/**
 * Disposition « Cinéma » : la fenêtre de l'appli de streaming en haut au centre, et un cadre
 * qui couvre tout le reste de l'écran, bords compris :
 * - [top] : du haut de l'écran jusqu'à l'image. Il passe sous la barre d'état et cache la barre
 *   de titre qu'Android ajoute aux fenêtres libres ;
 * - [left] et [right] : les piliers, à hauteur de l'image ;
 * - [band] : de l'image jusqu'au bas de l'écran, zone de navigation comprise.
 * La fenêtre inclut la barre de titre : c'est la zone sous cette barre ([video]) qui est
 * exactement en 16:9, pour que l'image ne soit ni déformée ni entourée de bandes noires.
 */
data class CinemaLayout(
    val screenW: Int,
    val screenH: Int,
    val captionPx: Int,
    /** Fenêtre demandée à Android (barre de titre + image). */
    val window: Box,
    /** Image 16:9, seule partie de la fenêtre laissée visible. */
    val video: Box,
    val top: Box,
    val left: Box,
    val right: Box,
    val band: Box,
    /** Marge à garder en bas du bandeau, au-dessus de la barre de gestes. */
    val bandPadBottom: Int,
    /** Hauteur de la barre d'état, en haut de [top]. */
    val statusPx: Int,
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
     * @param minBandPx hauteur minimale du contenu du bandeau du bas (ses boutons doivent tenir)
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
        // Android garde les fenêtres libres entre la barre d'état et la barre de navigation.
        val stableTop = insetTop
        val stableBottom = screenH - insetBottom
        // Le bandeau descend jusqu'en bas de l'écran ; ses boutons restent au-dessus
        // de la moitié basse de la zone de navigation (barre de gestes).
        val bandPad = insetBottom / 2

        val pct = widthPct.coerceIn(MIN_WIDTH_PCT, MAX_WIDTH_PCT)
        // Largeur voulue, arrondie au multiple de 16 le plus proche : la hauteur (× 9/16) reste entière.
        val wanted = Math.round(screenW * pct / 100.0 / 16.0).toInt() * 16
        // Limite en hauteur : barre de titre + image + bandeau minimal doivent tenir.
        val maxByHeight = (screenH - stableTop - captionPx - minBandPx - bandPad).coerceAtLeast(9) * 16 / 9
        // La fenêtre doit rester dans la zone permise par Android.
        val maxByStable = (stableBottom - stableTop - captionPx).coerceAtLeast(9) * 16 / 9
        // Limite en largeur : deux piliers minimaux de chaque côté.
        val maxByWidth = screenW - insetLeft - insetRight - 2 * minPillarPx
        val w = (minOf(wanted, maxByHeight, maxByStable, maxByWidth) / 16 * 16).coerceAtLeast(160)
        val h = w * 9 / 16

        val x = (screenW - w) / 2
        val window = Box(x, stableTop, x + w, stableTop + captionPx + h)
        val video = Box(x, stableTop + captionPx, x + w, window.bottom)
        return CinemaLayout(
            screenW = screenW,
            screenH = screenH,
            captionPx = captionPx,
            window = window,
            video = video,
            top = Box(0, 0, screenW, video.top),
            left = Box(0, video.top, x, video.bottom),
            right = Box(video.right, video.top, screenW, video.bottom),
            band = Box(0, video.bottom, screenW, screenH),
            bandPadBottom = bandPad,
            statusPx = insetTop,
        )
    }
}
