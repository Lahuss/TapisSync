package fr.tapissync.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import fr.tapissync.App
import fr.tapissync.ui.Ui.addSpaced
import fr.tapissync.workout.Format
import fr.tapissync.workout.SpeedPlanner
import fr.tapissync.workout.SpeedSettings

class SettingsActivity : Activity() {

    private val prefs get() = App.instance.prefs
    private lateinit var seek: SeekBar
    private lateinit var seekLabel: TextView
    private lateinit var example: TextView
    private val presetButtons = mutableListOf<Pair<android.widget.Button, Int>>()
    private lateinit var correction: EditText
    private lateinit var warmup: EditText
    private lateinit var active: EditText
    private lateinit var recovery: EditText
    private lateinit var rest: EditText
    private lateinit var cooldown: EditText
    private lateinit var minKmh: EditText
    private lateinit var maxKmh: EditText
    private lateinit var endKmh: EditText
    private lateinit var incline: EditText
    private lateinit var bar: Switch
    private lateinit var overlayStatus: Ui.StatusLine
    private lateinit var overlayButton: android.widget.Button
    private lateinit var voice: Switch
    private lateinit var cinemaSize: SeekBar
    private lateinit var cinemaSizeLabel: TextView
    private lateinit var cinemaStatus: Ui.StatusLine
    private lateinit var assistStatus: Ui.StatusLine
    private lateinit var assistButton: android.widget.Button
    private lateinit var beep: Switch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val s = prefs.speedSettings
        val root = Ui.page(this, "Réglages", "Comment les allures Garmin deviennent des vitesses tapis.")

        // Position dans la plage
        val c1 = Ui.card(this)
        c1.addView(Ui.label(this, "Où viser dans la plage d'allure", 21f))
        c1.addSpaced(Ui.text(this, "Garmin donne une plage (ex. 4:40–4:50 /km). Choisis où l'appli se place dedans.", 14f, Ui.MUTED), this, 4)
        seekLabel = Ui.text(this, "", 15f, Ui.ACCENT, bold = true)
        c1.addSpaced(seekLabel, this, 10)
        seek = SeekBar(this).apply {
            max = 100
            progress = Math.round(s.rangePosition * 100).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) = updateExample()
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }
        c1.addSpaced(seek, this, 6)
        val presets = Ui.horizontal(this)
        listOf("Lent" to 0, "Milieu" to 50, "Rapide" to 100).forEachIndexed { i, (label, v) ->
            if (i > 0) presets.addView(android.view.View(this), Ui.lp(Ui.dp(this, 8), 1))
            val b = Ui.button(this, label, primary = false) { seek.progress = v }
            presetButtons += b to v
            presets.addView(b, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        c1.addSpaced(presets, this, 8)
        example = Ui.text(this, "", 14f, Ui.MUTED)
        c1.addSpaced(example, this, 10)
        root.addSpaced(c1, this, 16)

        // Correction
        val c2 = Ui.card(this)
        c2.addView(Ui.label(this, "Correction de vitesse (%)", 21f))
        c2.addSpaced(Ui.text(this, "Si ta montre mesure une allure plus lente que celle du tapis, mets par exemple +2. S'applique seulement aux étapes avec une allure Garmin.", 14f, Ui.MUTED), this, 4)
        correction = Ui.numberField(this, s.correctionPct, signed = true)
        c2.addSpaced(correction, this, 8)
        root.addSpaced(c2, this, 12)

        // Vitesses par défaut
        val c3 = Ui.card(this)
        c3.addView(Ui.label(this, "Vitesses sans cible d'allure (km/h)", 21f))
        c3.addSpaced(Ui.text(this, "Utilisées pour les étapes Garmin sans allure (cible cardio, aucune cible…).", 14f, Ui.MUTED), this, 4)
        warmup = field(c3, "Échauffement", s.warmupKmh)
        active = field(c3, "Course", s.activeKmh)
        recovery = field(c3, "Récupération", s.recoveryKmh)
        rest = field(c3, "Repos", s.restKmh)
        cooldown = field(c3, "Retour au calme", s.cooldownKmh)
        root.addSpaced(c3, this, 12)

        // Sécurité
        val c4 = Ui.card(this)
        c4.addView(Ui.label(this, "Sécurité et fin de séance", 21f))
        minKmh = field(c4, "Vitesse minimale (km/h)", s.minKmh)
        maxKmh = field(c4, "Vitesse maximale (km/h)", s.maxKmh)
        endKmh = field(c4, "Marche après la séance (km/h, 0 = arrêt)", prefs.endSpeedKmh)
        incline = field(c4, "Pente au départ (%, vide = ne pas toucher)", prefs.startInclinePct, signed = true)
        root.addSpaced(c4, this, 12)

        // Pendant la séance
        val c7 = Ui.card(this)
        c7.addView(Ui.label(this, "Pendant la séance", 21f))
        bar = Switch(this).apply {
            text = "Suivre la séance par-dessus les autres applis"
            setTextColor(Ui.TEXT)
            textSize = 16f
            isChecked = prefs.barEnabled
        }
        c7.addSpaced(bar, this, 12)
        c7.addSpaced(
            Ui.text(this, "Une fine ligne de progression en bas de l'écran et une petite pastille (vitesse, temps restant, étape) restent par-dessus Kinomap ou Netflix. Touche la pastille pour ouvrir le bandeau complet ; fais-la glisser pour la déplacer. Sans cette option, l'écran de séance passe en petite fenêtre flottante.", 14f, Ui.MUTED),
            this, 4,
        )
        overlayStatus = Ui.status(this)
        c7.addSpaced(overlayStatus, this, 12)
        overlayButton = Ui.button(this, "Autoriser l'affichage par-dessus les autres applis", primary = false) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        c7.addSpaced(overlayButton, this, 10)
        c7.addSpaced(
            Ui.text(this, "Si l'option est grisée : Paramètres › Applis › TapisSync › menu ⋮ › Autoriser les paramètres restreints, puis réessaie.", 14f, Ui.MUTED),
            this, 6,
        )
        root.addSpaced(c7, this, 12)

        // Mode cinéma
        val c8 = Ui.card(this)
        c8.addView(Ui.label(this, "Vidéo : mode Console", 21f))
        c8.addSpaced(
            Ui.text(this, "Le bouton Vidéo de l'écran de séance ouvre Kinomap, Netflix… dans une fenêtre 16:9 entourée de la vitesse, du reste de l'étape et des boutons. La fenêtre est calée sur le format de l'image : elle n'est jamais déformée. La console couvre tout le reste de l'écran, barre de titre de la fenêtre comprise. Son bouton « Plein écran » passe l'appli en plein écran avec l'affichage discret ; « Console » l'y remet. Chaque changement se fait derrière un fondu au noir.", 14f, Ui.MUTED),
            this, 4,
        )
        cinemaSizeLabel = Ui.text(this, "", 15f, Ui.ACCENT, bold = true)
        c8.addSpaced(cinemaSizeLabel, this, 12)
        cinemaSize = SeekBar(this).apply {
            min = CinemaGeometry.MIN_WIDTH_PCT
            max = CinemaGeometry.MAX_WIDTH_PCT
            progress = prefs.cinemaWidthPct
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) = updateCinemaSize()
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }
        c8.addSpaced(cinemaSize, this, 6)
        cinemaStatus = Ui.status(this)
        c8.addSpaced(cinemaStatus, this, 12)
        c8.addSpaced(Ui.button(this, "Tester l'ouverture en fenêtre", primary = false) {
            cinemaStatus.set("Test en cours…", Ui.ACCENT)
            CinemaLauncher.probe(this) { r ->
                updateCinemaStatus()
                updateCinemaSize()
                if (r == null) cinemaStatus.set("La fenêtre de test n'a pas répondu. Réessaie après avoir redémarré la tablette.", Ui.WARN)
            }
        }, this, 10)
        c8.addSpaced(
            Ui.text(this, "Si la tablette refuse la fenêtre : Paramètres › Options pour les développeurs › Activer les fenêtres de format libre et Forcer le redimensionnement des activités, puis redémarre la tablette.", 14f, Ui.MUTED),
            this, 6,
        )
        c8.addSpaced(Ui.button(this, "Choisir les applis du mode vidéo", primary = false) {
            CinemaPickerActivity.show(this, edit = true)
        }, this, 14)
        c8.addSpaced(Ui.label(this, "Assistant du mode vidéo", 19f), this, 18)
        c8.addSpaced(
            Ui.text(this, "Pour que les applis s'ouvrent toujours pile dans le cadre : l'assistant réduit les autres fenêtres avant chaque ouverture (sinon Android place la nouvelle fenêtre en cascade), vérifie la position et, si besoin, ferme et rouvre l'appli. Il pose aussi le cadre par-dessus la barre d'état. Il s'active dans les réglages d'accessibilité et ne lit pas le contenu des applis.", 14f, Ui.MUTED),
            this, 4,
        )
        assistStatus = Ui.status(this)
        c8.addSpaced(assistStatus, this, 10)
        assistButton = Ui.button(this, "Activer l'assistant", primary = false) {
            CinemaPickerActivity.openAccessibilitySettings(this)
        }
        c8.addSpaced(assistButton, this, 10)
        root.addSpaced(c8, this, 12)
        updateCinemaSize()
        updateCinemaStatus()

        // Sons
        val c5 = Ui.card(this)
        voice = Switch(this).apply {
            text = "Annonces vocales à chaque étape"
            setTextColor(Ui.TEXT)
            isChecked = prefs.voiceEnabled
        }
        c5.addView(voice)
        beep = Switch(this).apply {
            text = "Bips avant chaque changement"
            setTextColor(Ui.TEXT)
            isChecked = prefs.beepEnabled
        }
        c5.addSpaced(beep, this, 8)
        root.addSpaced(c5, this, 12)

        root.addSpaced(Ui.button(this, "Enregistrer") {
            if (save()) {
                Toast.makeText(this, "Réglages enregistrés", Toast.LENGTH_SHORT).show()
                finish()
            }
        }, this, 20)
        updateExample()
    }

    override fun onResume() {
        super.onResume()
        val ok = Settings.canDrawOverlays(this)
        overlayStatus.set(
            if (ok) "Affichage par-dessus les autres applis autorisé" else "Affichage par-dessus les autres applis non autorisé",
            if (ok) Ui.OK else Ui.WARN,
        )
        overlayButton.visibility = if (ok) android.view.View.GONE else android.view.View.VISIBLE
        val assistOn = CinemaAssistService.instance != null
        val assistChecked = CinemaAssistService.isEnabled(this)
        assistStatus.set(
            when {
                assistOn -> "Assistant actif"
                assistChecked -> "Assistant activé, en attente de démarrage"
                else -> "Assistant non activé"
            },
            if (assistOn) Ui.OK else Ui.MUTED,
        )
        assistButton.text = if (assistOn || assistChecked) "Réglages d'accessibilité" else "Activer l'assistant"
    }

    private fun updateCinemaSize() {
        val l = CinemaLauncher.layout(this, cinemaSize.progress)
        val pct = Math.round(l.video.width * 100.0 / l.screenW)
        cinemaSizeLabel.text = "Taille de la vidéo : ${l.video.width} × ${l.video.height} px ($pct % de la largeur de l'écran)"
    }

    private fun updateCinemaStatus() {
        val p = prefs
        when (p.cinemaFreeform) {
            1 -> cinemaStatus.set(p.cinemaTestInfo ?: "Fenêtres libres disponibles.", Ui.OK)
            0 -> cinemaStatus.set(p.cinemaTestInfo ?: "La tablette a refusé la fenêtre libre.", Ui.WARN)
            else -> cinemaStatus.set("Pas encore testé : le test se fait tout seul à la première vidéo.", Ui.MUTED)
        }
    }

    private fun field(
        parent: LinearLayout, label: String, value: Double,
        signed: Boolean = false, decimals: Boolean = true,
    ): EditText {
        val row = Ui.horizontal(this)
        row.addView(Ui.text(this, label, 15f), Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val f = Ui.numberField(this, value, decimals = decimals, signed = signed)
        row.addView(f, Ui.lp(Ui.dp(this, 110), LinearLayout.LayoutParams.WRAP_CONTENT))
        parent.addSpaced(row, this, 10)
        return f
    }

    private fun updateExample() {
        val pos = seek.progress / 100.0
        presetButtons.forEach { (b, v) -> Ui.styleTab(b, seek.progress == v) }
        seekLabel.text = when (seek.progress) {
            0 -> "Bout lent de la plage"
            50 -> "Milieu de la plage"
            100 -> "Bout rapide de la plage"
            else -> "${seek.progress} % vers le rapide"
        }
        // Exemple : plage 4:40–4:50 /km
        val v = SpeedPlanner.speedInRange(1000.0 / 290.0, 1000.0 / 280.0, pos)
        example.text = "Exemple : 4:40–4:50 /km → ${Format.pace(v)} /km, soit ${Format.kmh(Math.round(v * 10) / 10.0)} km/h"
    }

    private fun num(e: EditText, label: String, min: Double, max: Double): Double? {
        val v = Ui.parseNumber(e.text)
        if (v == null || v < min || v > max) {
            e.error = "$label : entre ${Format.num1(min)} et ${Format.num1(max)}"
            e.requestFocus()
            return null
        }
        return v
    }

    private fun save(): Boolean {
        val corr = num(correction, "Correction", -20.0, 20.0) ?: return false
        val w = num(warmup, "Échauffement", 0.5, 25.0) ?: return false
        val a = num(active, "Course", 0.5, 25.0) ?: return false
        val r = num(recovery, "Récupération", 0.5, 25.0) ?: return false
        val re = num(rest, "Repos", 0.5, 25.0) ?: return false
        val cd = num(cooldown, "Retour au calme", 0.5, 25.0) ?: return false
        val mn = num(minKmh, "Minimum", 0.5, 10.0) ?: return false
        val mx = num(maxKmh, "Maximum", 3.0, 25.0) ?: return false
        if (mx <= mn) {
            maxKmh.error = "Le maximum doit dépasser le minimum"
            return false
        }
        val end = num(endKmh, "Marche", 0.0, 8.0) ?: return false
        val inc = if (incline.text.isNullOrBlank()) Double.NaN else (num(incline, "Pente", -5.0, 20.0) ?: return false)
        prefs.speedSettings = SpeedSettings(
            rangePosition = seek.progress / 100.0,
            correctionPct = corr,
            warmupKmh = w, activeKmh = a, recoveryKmh = r, restKmh = re, cooldownKmh = cd,
            minKmh = mn, maxKmh = mx,
        )
        prefs.endSpeedKmh = end
        prefs.startInclinePct = inc
        prefs.voiceEnabled = voice.isChecked
        prefs.beepEnabled = beep.isChecked
        prefs.barEnabled = bar.isChecked
        prefs.cinemaWidthPct = cinemaSize.progress
        return true
    }
}
