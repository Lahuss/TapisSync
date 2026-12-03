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
        // La fenêtre = barre de titre + image, dans la zone permise par Android.
        assertEquals(l.window.top + l.captionPx, l.video.top)
        assertEquals(l.window.bottom, l.video.bottom)
        assertEquals(insetTop, l.window.top)
        assertTrue(l.window.bottom <= l.screenH - insetBottom)
        // Le haut du cadre couvre la barre d'état et la barre de titre.
        assertEquals(0, l.top.top)
        assertEquals(l.video.top, l.top.bottom)
        // Piliers collés à l'image, de même largeur à un pixel près.
        assertEquals(l.video.left, l.left.right)
        assertEquals(l.video.right, l.right.left)
        assertTrue(kotlin.math.abs(l.left.width - l.right.width) <= 1)
        // Bandeau sous l'image jusqu'en bas de l'écran, assez haut pour ses boutons.
        assertEquals(l.video.bottom, l.band.top)
        assertEquals(l.screenH, l.band.bottom)
        assertTrue(l.band.height - l.bandPadBottom >= minBand)
        // Le cadre et l'image couvrent exactement tout l'écran.
        val area = l.video.area + l.top.area + l.left.area + l.right.area + l.band.area
        assertEquals(l.screenW * l.screenH, area)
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
    fun tabletteMeswao() {
        // Mesures relevées sur la capture : barre d'état 36 px, barre de titre 63 px, gestes 48 px.
        val l = CinemaGeometry.compute(1920, 1080, 0, 36, 0, 48, captionPx = 63, widthPct = 83, minBandPx = 102, minPillarPx = 84)
        check(l, 36, 48, 102)
        assertEquals(1520, l.video.width)
        assertEquals(855, l.video.height)
        assertEquals(99, l.top.height)
        assertEquals(200, l.left.width)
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
