package fr.tapissync

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.ContextThemeWrapper
import android.os.Looper
import android.view.View.MeasureSpec
import fr.tapissync.ble.Ftms
import fr.tapissync.garmin.WorkoutSummary
import fr.tapissync.run.RunSession
import fr.tapissync.ui.BarView
import fr.tapissync.ui.Box
import fr.tapissync.ui.CinemaGeometry
import fr.tapissync.ui.PillarView
import fr.tapissync.ui.MainActivity
import fr.tapissync.ui.HudView
import fr.tapissync.ui.StripView
import fr.tapissync.ui.PreviewActivity
import fr.tapissync.ui.RunActivity
import fr.tapissync.ui.SettingsActivity
import fr.tapissync.workout.GarminWorkoutParser
import fr.tapissync.workout.SpeedPlanner
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.time.LocalDate

/**
 * Rendu des principaux écrans en PNG (build/screens), pour vérifier le design
 * sans appareil. Ce n'est pas un test fonctionnel : il ne vérifie rien d'autre que l'affichage.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ScreensTest {

    private val sample = """
    {"workoutId": 1, "workoutName": "Fractionné 5 x 1 km", "sportType": {"sportTypeKey": "running"},
     "workoutSegments": [{"workoutSteps": [
       {"type": "ExecutableStepDTO", "stepOrder": 1, "stepType": {"stepTypeKey": "warmup"},
        "endCondition": {"conditionTypeKey": "time"}, "endConditionValue": 600.0,
        "targetType": {"workoutTargetTypeKey": "no.target"}},
       {"type": "RepeatGroupDTO", "stepOrder": 2, "stepType": {"stepTypeKey": "repeat"},
        "numberOfIterations": 5, "skipLastRestStep": true, "workoutSteps": [
          {"type": "ExecutableStepDTO", "stepOrder": 3, "stepType": {"stepTypeKey": "interval"},
           "endCondition": {"conditionTypeKey": "distance"}, "endConditionValue": 1000.0,
           "targetType": {"workoutTargetTypeKey": "pace.zone"},
           "targetValueOne": 3.4482758620689653, "targetValueTwo": 3.5714285714285716},
          {"type": "ExecutableStepDTO", "stepOrder": 4, "stepType": {"stepTypeKey": "recovery"},
           "endCondition": {"conditionTypeKey": "time"}, "endConditionValue": 120.0,
           "targetType": {"workoutTargetTypeKey": "no.target"}}]},
       {"type": "ExecutableStepDTO", "stepOrder": 5, "stepType": {"stepTypeKey": "cooldown"},
        "endCondition": {"conditionTypeKey": "time"}, "endConditionValue": 600.0,
        "targetType": {"workoutTargetTypeKey": "no.target"}}]}]}
    """.trimIndent()

    private fun workout() = GarminWorkoutParser.parse(JSONObject(sample))

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun capture(activity: Activity, name: String) {
        idle()
        val dm = activity.resources.displayMetrics
        val v = activity.window.decorView
        v.measure(
            MeasureSpec.makeMeasureSpec(dm.widthPixels, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(dm.heightPixels, MeasureSpec.EXACTLY),
        )
        v.layout(0, 0, dm.widthPixels, dm.heightPixels)
        val bmp = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        val dir = File("build/screens").apply { mkdirs() }
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun setupApp() {
        val app = App.instance
        app.prefs.diRefreshToken = "test"
        app.prefs.garminDisplayName = "Thomas"
        val today = LocalDate.now()
        app.cachedScheduled = listOf(
            WorkoutSummary(1, 11, null, "workout", "Fractionné 5 x 1 km", today, "running", 2940.0),
            WorkoutSummary(2, 12, null, "workout", "Footing 45 min", today.plusDays(2), "running", 2700.0),
            WorkoutSummary(3, 13, null, "workout", "Seuil 3 x 10 min", today.plusDays(4), "running", 3300.0),
            WorkoutSummary(4, 14, null, "workout", "Sortie longue tapis", today.plusDays(6), "running", 4500.0),
        )
    }

    private fun runScreen(name: String) {
        val app = App.instance
        val w = workout()
        val plan = SpeedPlanner.plan(w, app.prefs.speedSettings)
        val s = RunSession(app, w, plan)
        app.session = s
        val act = Robolectric.buildActivity(RunActivity::class.java).setup().get()
        s.start()
        // 10 min d'échauffement puis 100 s de fractionné, avec les données du tapis.
        var dist = 0
        for (i in 0 until 700) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            val warm = i < 600
            dist += if (warm) 2 else 3
            s.onData(Ftms.TreadmillData(speedKmh = if (warm) 9.0 else 12.6, distanceM = dist))
        }
        capture(act, name)
        s.release()
        app.session = null
    }

    /** Bandeau dessiné en bas d'un écran factice qui figure une vidéo Kinomap ou Netflix. */
    private fun captureBar(name: String) {
        val app = App.instance
        val w = workout()
        val s = RunSession(app, w, SpeedPlanner.plan(w, app.prefs.speedSettings))
        s.start()
        var dist = 0
        for (i in 0 until 700) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            val warm = i < 600
            dist += if (warm) 2 else 3
            s.onData(Ftms.TreadmillData(speedKmh = if (warm) 9.0 else 12.6, distanceM = dist))
        }
        val bar = BarView(ContextThemeWrapper(app, R.style.AppTheme), onOpen = {})
        bar.bind(s)
        val dm = app.resources.displayMetrics
        // Tablette : bandeau tel qu'il apparaît quand le cadre Cinéma a été masqué.
        if (dm.widthPixels > dm.heightPixels) bar.setCinemaAvailable(true)
        bar.measure(
            MeasureSpec.makeMeasureSpec(dm.widthPixels, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        bar.layout(0, 0, dm.widthPixels, bar.measuredHeight)
        val bmp = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply {
            shader = LinearGradient(0f, 0f, dm.widthPixels.toFloat(), dm.heightPixels.toFloat(),
                0xFF2B4A63.toInt(), 0xFF0E1A24.toInt(), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, dm.widthPixels.toFloat(), dm.heightPixels.toFloat(), p)
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF; textSize = dm.density * 28 }
        c.drawText("Vidéo Kinomap ou Netflix", dm.density * 32, dm.density * 56, label)
        c.save()
        c.translate(0f, (dm.heightPixels - bar.measuredHeight).toFloat())
        bar.draw(c)
        c.restore()
        val dir = File("build/screens").apply { mkdirs() }
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        // Forme discrète : ligne de progression en bas, pastille en haut à droite.
        val themed = ContextThemeWrapper(app, R.style.AppTheme)
        for (announce in listOf(false, true)) {
            val hud = HudView(themed, onTap = {}, onMoved = { _, _ -> })
            hud.update(s)
            if (announce) hud.announceStep()
            hud.measure(
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            hud.layout(0, 0, hud.measuredWidth, hud.measuredHeight)
            val strip = StripView(themed)
            strip.setPlan(s.engine.steps)
            strip.position = strip.positionFor(s.engine.index, s.engine.stepProgress() ?: 0.0)
            val stripH = (dm.density * 5).toInt()
            strip.measure(
                MeasureSpec.makeMeasureSpec(dm.widthPixels, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(stripH, MeasureSpec.EXACTLY),
            )
            strip.layout(0, 0, dm.widthPixels, stripH)
            val bmp2 = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)
            val c2 = Canvas(bmp2)
            c2.drawRect(0f, 0f, dm.widthPixels.toFloat(), dm.heightPixels.toFloat(), p)
            c2.drawText("Vidéo Kinomap ou Netflix", dm.density * 32, dm.density * 56, label)
            c2.save()
            c2.translate(dm.widthPixels - hud.measuredWidth - dm.density * 24, dm.density * 24)
            hud.draw(c2)
            c2.restore()
            c2.save()
            c2.translate(0f, (dm.heightPixels - stripH).toFloat())
            c2.saveLayerAlpha(0f, 0f, dm.widthPixels.toFloat(), stripH.toFloat(), (255 * 0.8f).toInt())
            strip.draw(c2)
            c2.restore()
            c2.restore()
            FileOutputStream(File(dir, if (announce) "$name-discret-etape.png" else "$name-discret.png")).use {
                bmp2.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        s.release()
    }

    /** Cadre Cinéma : fenêtre 16:9 (barre de titre + vidéo factice), piliers et bandeau autour. */
    private fun captureCinema(name: String) {
        val app = App.instance
        val w = workout()
        val s = RunSession(app, w, SpeedPlanner.plan(w, app.prefs.speedSettings))
        s.start()
        var dist = 0
        for (i in 0 until 700) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            val warm = i < 600
            dist += if (warm) 2 else 3
            s.onData(Ftms.TreadmillData(speedKmh = if (warm) 9.0 else 12.6, distanceM = dist))
        }
        val dm = app.resources.displayMetrics
        val d = dm.density
        // Comme sur la tablette : barre d'état 24 dp, barre de titre 42 dp, barre de gestes 32 dp.
        val l = CinemaGeometry.compute(
            dm.widthPixels, dm.heightPixels, 0, (24 * d).toInt(), 0, (32 * d).toInt(),
            captionPx = (42 * d).toInt(), widthPct = CinemaGeometry.DEFAULT_WIDTH_PCT,
            minBandPx = (68 * d).toInt(), minPillarPx = (56 * d).toInt(),
        )
        val themed = ContextThemeWrapper(app, R.style.AppTheme)
        val dir = File("build/screens").apply { mkdirs() }

        for (announce in listOf(false, true)) {
            val bmp = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            // Fond d'écran du bureau, qui ne doit plus se voir nulle part.
            c.drawColor(0xFFE0904A.toInt())
            // Barre de titre de la fenêtre (dessinée par Android, cachée par le cadre)
            val caption = Paint().apply { color = 0xFFF2BF43.toInt() }
            c.drawRect(l.window.left.toFloat(), l.window.top.toFloat(), l.window.right.toFloat(), l.video.top.toFloat(), caption)
            // Vidéo factice
            val video = Paint().apply {
                shader = LinearGradient(
                    l.video.left.toFloat(), l.video.top.toFloat(), l.video.right.toFloat(), l.video.bottom.toFloat(),
                    0xFF2B4A63.toInt(), 0xFF0E1A24.toInt(), Shader.TileMode.CLAMP,
                )
            }
            c.drawRect(l.video.left.toFloat(), l.video.top.toFloat(), l.video.right.toFloat(), l.video.bottom.toFloat(), video)
            val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FFFFFF.toInt(); textSize = 26 * d; textAlign = Paint.Align.CENTER }
            val cx = (l.video.left + l.video.right) / 2f
            val cy = (l.video.top + l.video.bottom) / 2f
            c.drawText("Vidéo Kinomap ou Netflix", cx, cy, big)
            big.textSize = 16 * d
            c.drawText("16:9 · ${l.video.width} × ${l.video.height} px", cx, cy + 28 * d, big)

            fun place(v: android.view.View, b: Box) {
                v.measure(
                    MeasureSpec.makeMeasureSpec(b.width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(b.height, MeasureSpec.EXACTLY),
                )
                v.layout(0, 0, b.width, b.height)
                c.save()
                c.translate(b.left.toFloat(), b.top.toFloat())
                v.draw(c)
                c.restore()
            }
            // Icônes factices des applis du mode vidéo (aucune appli installée sous Robolectric).
            fun icon(color: Int) = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(color)
            }
            val apps = listOf(
                fr.tapissync.ui.FrameApp("com.kinomap", "Kinomap", icon(0xFF2E7D32.toInt())),
                fr.tapissync.ui.FrameApp("com.netflix", "Netflix", icon(0xFFE50914.toInt())),
                fr.tapissync.ui.FrameApp("com.youtube", "YouTube", icon(0xFFFF0000.toInt())),
                fr.tapissync.ui.FrameApp("com.spotify", "Spotify", icon(0xFF1DB954.toInt())),
            )
            // Avec l'assistant (2e capture) : le haut du cadre couvre la barre d'état et affiche l'heure.
            val trusted = announce
            place(
                fr.tapissync.ui.CinemaTopView(
                    themed, if (trusted) 0 else l.statusPx, l.top.height, trusted, apps, {}, {},
                ).apply { bind(s, "com.kinomap") },
                l.top,
            )
            place(PillarView(themed, PillarView.Kind.SPEED).apply { update(s) }, l.left)
            place(PillarView(themed, PillarView.Kind.REMAINING).apply { update(s) }, l.right)
            val band = BarView(themed, onOpen = {}, cinema = true)
            band.setPadding(0, 0, 0, l.bandPadBottom)
            band.bind(s)
            if (announce) band.announceStep()
            place(band, l.band)

            // Ce qu'Android dessine par-dessus : icônes de la barre d'état, barre de gestes.
            if (!trusted) {
                val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 14 * d }
                c.drawText("13:51", 12 * d, 17 * d, text)
                val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt() }
                c.drawRoundRect(cx - 54 * d, dm.heightPixels - 10 * d, cx + 54 * d, dm.heightPixels - 6 * d, 2 * d, 2 * d, handle)
            }
            FileOutputStream(File(dir, if (announce) "$name-etape.png" else "$name.png")).use {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        s.release()
    }

    @Test
    @Config(qualifiers = "w1280dp-h720dp-land-hdpi")
    fun cinemaTablette() {
        captureCinema("tablette-cinema")
    }

    @Test
    @Config(qualifiers = "w1280dp-h720dp-land-hdpi")
    fun bandeauTablette() {
        captureBar("tablette-bandeau")
    }

    @Test
    @Config(qualifiers = "w400dp-h880dp-port-xxhdpi")
    fun bandeauTelephone() {
        captureBar("telephone-bandeau")
    }

    @Test
    @Config(qualifiers = "w1280dp-h720dp-land-hdpi")
    fun tablette() {
        setupApp()
        capture(Robolectric.buildActivity(MainActivity::class.java).setup().get(), "tablette-accueil")
        App.instance.selectedWorkout = workout()
        capture(Robolectric.buildActivity(PreviewActivity::class.java).setup().get(), "tablette-apercu")
        runScreen("tablette-seance")
        capture(Robolectric.buildActivity(SettingsActivity::class.java).setup().get(), "tablette-reglages")
    }

    @Test
    @Config(qualifiers = "w400dp-h880dp-port-xxhdpi")
    fun telephone() {
        setupApp()
        capture(Robolectric.buildActivity(MainActivity::class.java).setup().get(), "telephone-accueil")
        App.instance.selectedWorkout = workout()
        capture(Robolectric.buildActivity(PreviewActivity::class.java).setup().get(), "telephone-apercu")
        runScreen("telephone-seance")
    }
}
