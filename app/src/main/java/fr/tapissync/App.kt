package fr.tapissync

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import fr.tapissync.ble.TreadmillManager
import fr.tapissync.garmin.GarminClient
import fr.tapissync.garmin.WorkoutSummary
import fr.tapissync.run.RunSession
import fr.tapissync.workout.Workout
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class App : Application() {

    lateinit var prefs: Prefs
        private set
    lateinit var garmin: GarminClient
        private set
    lateinit var treadmill: TreadmillManager
        private set
    lateinit var notificationManager: NotificationManager
        private set

    /** Fils pour le réseau (jamais sur le fil principal). */
    val io: ExecutorService = Executors.newFixedThreadPool(2)

    /** Séance en cours, s'il y en a une. */
    var session: RunSession? = null

    /** Bandeau de séance affiché par-dessus les autres applis. */
    lateinit var bar: fr.tapissync.ui.RunBar
        private set

    /** Réception du résultat de la fenêtre de test du mode cinéma. */
    var probeListener: ((fr.tapissync.ui.ProbeResult) -> Unit)? = null

    /** Séance choisie, transmise à l'écran d'aperçu. */
    var selectedWorkout: Workout? = null

    /** Dernières listes chargées, pour ne pas tout recharger à chaque retour à l'accueil. */
    var cachedScheduled: List<WorkoutSummary>? = null
    var cachedLibrary: List<WorkoutSummary>? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        fr.tapissync.ui.Ui.init(this)
        prefs = Prefs(this)
        garmin = GarminClient(prefs)
        // Pendant une séance, on cherche le tapis sans limite de durée.
        treadmill = TreadmillManager(this) { session != null }
        bar = fr.tapissync.ui.RunBar(this)
        notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(
            NotificationChannel(CHANNEL_RUN, "Séance en cours", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Étape et vitesse pendant la séance"
                setShowBadge(false)
            },
        )
    }

    companion object {
        const val CHANNEL_RUN = "run"
        lateinit var instance: App
            private set
    }
}
