package fr.tapissync

import fr.tapissync.ui.CinemaGeometry
import fr.tapissync.ui.CinemaLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaGeometryTest {

    private fun check(l: CinemaLayout, insetTop: Int, insetBottom: Int, minBand: Int) {
        // Image en 16:9 exact, largeur multiple de 16.
        assertEquals(0, l.video.width % 16)
        assertEquals(l.video.width * 9, l.video.height * 16)
        // La fenêtre = barre de titre + image.
        assertEquals(l.window.top + l.captionPx, l.video.top)
        assertEquals(l.window.bottom, l.video.bottom)
        assertEquals(insetTop, l.window.top)
        // Piliers collés à la fenêtre, de même largeur à un pixel près.
        assertEquals(l.window.left, l.left.right)
        assertEquals(l.window.right, l.right.left)
        assertTrue(kotlin.math.abs(l.left.width - l.right.width) <= 1)
        // Bandeau sous la fenêtre jusqu'au bas de la zone utile, assez haut pour ses boutons.
        assertEquals(l.window.bottom, l.band.top)
        assertEquals(l.screenH - insetBottom, l.band.bottom)
        assertTrue(l.band.height >= minBand)
        // Les quatre zones couvrent exactement l'écran utile.
        val area = l.window.width * l.window.height + l.left.width * l.left.height +
            l.right.width * l.right.height + l.band.width * l.band.height
        assertEquals(l.screenW * (l.screenH - insetTop - insetBottom), area)
    }

    @Test
    fun tabletteSansBarreDeNavigation() {
        val l = CinemaGeometry.compute(1920, 1080, 0, 36, 0, 0, captionPx = 48, widthPct = 83, minBandPx = 102, minPillarPx = 84)
        check(l, 36, 0, 102)
        assertEquals(1584, l.video.width)
        assertEquals(891, l.video.height)
        assertEquals(168, l.left.width)
        assertEquals(105, l.band.height)
    }

    @Test
    fun barreDeNavigationEnBas() {
        val l = CinemaGeometry.compute(1920, 1080, 0, 36, 0, 72, captionPx = 48, widthPct = 83, minBandPx = 102, minPillarPx = 84)
        check(l, 36, 72, 102)
        assertTrue(l.video.width < 1584)
    }

    @Test
    fun petiteVideoDemandee() {
        val l = CinemaGeometry.compute(1920, 1080, 0, 36, 0, 0, captionPx = 48, widthPct = 70, minBandPx = 102, minPillarPx = 84)
        check(l, 36, 0, 102)
        assertEquals(1344, l.video.width)
        assertTrue(l.band.height > 200)
    }

    @Test
    fun tailleBornee() {
        val big = CinemaGeometry.compute(1920, 1080, 0, 36, 0, 0, captionPx = 0, widthPct = 100, minBandPx = 102, minPillarPx = 84)
        check(big, 36, 0, 102)
        assertTrue(big.video.width <= 1920 * 0.9)
        assertTrue(big.left.width >= 84)
    }

    @Test
    fun ecranPlusPetit() {
        val l = CinemaGeometry.compute(1280, 800, 0, 24, 0, 48, captionPx = 32, widthPct = 83, minBandPx = 68, minPillarPx = 56)
        check(l, 24, 48, 68)
    }
}
