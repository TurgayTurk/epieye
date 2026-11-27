package com.example.epiwatch.presentation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build

/** Berechtigung für den Pulssensor: ab Android 16 (Wear OS 6) die neue Gesundheits-Berechtigung. */
val PULS_RECHT: String =
    if (Build.VERSION.SDK_INT >= 36) "android.permission.health.READ_HEART_RATE" else Manifest.permission.BODY_SENSORS

/** Ohne bekannten Ruhepuls gilt ab hier ein Puls als erhöht (Tachykardie). */
const val PULS_HOCH_OHNE_RUHE = 100

/**
 * Puls während eines Verdachts oder Alarms – und auf Wunsch dauerhaft („Puls dauerhaft messen“).
 *
 * - Verdacht/Alarm: am Ende steht eine Zusammenfassung im Protokoll, z. B. „❤ Puls: 88 → max 142 → 121 bpm“.
 * - Dauerhaft: **Ruhepuls** = Median der Werte, bei denen die Uhr ruhig war und vorher keine Schritte kamen.
 *   Damit gilt ein Puls als „erhöht“, wenn er „Anstieg ab“ bpm darüber liegt (sonst ab [PULS_HOCH_OHNE_RUHE]).
 * - **Puls-Alarm** (fokal mit Bewusstseinsstörung): Puls plötzlich erhöht (kurz vorher noch normal), kaum Bewegung,
 *   vorher keine Schritte, „Puls-Alarm nach“ Sekunden lang → [beiPulsAlarm]. Der Countdown ist dann der Ansprech-Test.
 *
 * Die Werte kommen gebündelt (wie beim Beschleunigungssensor) – ausgewertet wird nach Messzeit.
 */
class PulsMessung(
    private val c: Context,
    private val sm: SensorManager,
    private val e: Einstellungen,
    /** Ist die Uhr gerade ruhig (kaum Bewegung, kein Verdacht)? */
    private val istRuhig: () -> Boolean,
    /** Messzeit (ns) des letzten Schritts, 0 = noch keiner. */
    private val letzterSchrittNs: () -> Long,
    /** Puls-Alarm: (bpm, Ruhepuls, Sekunden erhöht). */
    private val beiPulsAlarm: (Int, Int, Int) -> Unit,
) : SensorEventListener {

    private val sensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_HEART_RATE)
    private val werte = mutableListOf<Int>()
    private var startMs = 0L

    /** Werte für die Zusammenfassung sammeln (Verdacht/Alarm). */
    var laeuft = false
        private set
    private var dauerhaft = false
    private var latenzS = 0
    private var angemeldet = false
    private var angemeldetLatenz = -1

    /** Ruhepuls (bpm), 0 = noch unbekannt. */
    var ruhePuls = 0
        private set
    private val ruheWerte = ArrayDeque<Pair<Long, Int>>()   // (Messzeit ns, bpm), nur ruhige Werte
    private val letzte = ArrayDeque<Pair<Long, Int>>()      // alle Werte der letzten 3 Minuten
    private var hochSeitNs = 0L                             // 0 = nicht erhöht, -1 = erhöht, zählt aber nicht (Anstrengung)

    fun erlaubt(): Boolean = c.checkSelfPermission(PULS_RECHT) == PackageManager.PERMISSION_GRANTED
    fun vorhanden(): Boolean = sensor != null

    /** Größe des Hardware-Puffers – 0 heißt: ohne wache Uhr gehen Pulswerte verloren. */
    fun puffer(): Int = sensor?.fifoMaxEventCount ?: 0

    /** Dauerhaft messen an/aus; [latenz] = so lange darf der Sensor bündeln (wie die Bewegungsmessung). */
    fun dauerhaftSetzen(an: Boolean, latenz: Int) {
        dauerhaft = an
        latenzS = latenz
        if (!an) { ruhePuls = 0; ruheWerte.clear(); letzte.clear(); hochSeitNs = 0L; Waechter.ruhePuls = 0 }
        abgleichen()
    }

    /** Sensor an-/abmelden: bei Verdacht/Alarm sofort (Latenz 0), dauerhaft gebündelt. */
    private fun abgleichen() {
        val soll = (laeuft || dauerhaft) && sensor != null && erlaubt()
        val lat = if (laeuft) 0 else latenzS
        if (soll && angemeldet && lat == angemeldetLatenz) return
        if (angemeldet) { sm.unregisterListener(this); angemeldet = false }
        if (!soll) { Waechter.puls = 0; return }
        try {
            sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL, lat * 1_000_000)
            angemeldet = true
            angemeldetLatenz = lat
        } catch (_: SecurityException) {
        }
    }

    /** Gebündelte Werte jetzt abholen (z. B. wenn die Uhr geweckt wurde). */
    fun abholen() {
        if (angemeldet) sm.flush(this)
    }

    fun starten() {
        if (laeuft || sensor == null || !erlaubt()) return
        werte.clear()
        Waechter.pulsMax = 0
        startMs = System.currentTimeMillis()
        laeuft = true
        abgleichen()
    }

    /** Messung beenden und das Ergebnis ins Protokoll schreiben. */
    fun beenden(anlass: String) {
        if (!laeuft) return
        laeuft = false
        abgleichen()
        Waechter.pulsMax = 0
        val sek = (System.currentTimeMillis() - startMs) / 1000
        if (werte.isEmpty()) {
            Protokoll.schreiben(c, T("❤ Puls ({0}): kein Messwert in {1} s (Uhr zu locker?)", anlass, sek), Art.SYSTEM)
            return
        }
        Protokoll.schreiben(
            c,
            T("❤ Puls ({0}): {1} → max {2} → {3} bpm (Ø {4}, {5} s)", anlass, werte.first(), werte.max(), werte.last(), werte.average().toInt(), sek) +
                (if (ruhePuls > 0) " · " + T("Ruhepuls {0}", ruhePuls) else ""),
            Art.SYSTEM
        )
    }

    /** Ohne Protokoll beenden (Überwachung gestoppt). */
    fun abbrechen() {
        laeuft = false
        dauerhaft = false
        if (angemeldet) sm.unregisterListener(this)
        angemeldet = false
        Waechter.puls = 0
        Waechter.pulsMax = 0
    }

    /** Ist der aktuelle Puls deutlich erhöht (über Ruhepuls + Anstieg, ohne Ruhepuls ab 100)? */
    fun erhoeht(): Boolean {
        val p = Waechter.puls
        if (p <= 0) return false
        return if (ruhePuls > 0) p >= ruhePuls + e.pulsAnstieg else p >= PULS_HOCH_OHNE_RUHE
    }

    override fun onSensorChanged(event: SensorEvent) {
        val bpm = event.values[0].toInt()
        // Nur brauchbare Werte (kein Hautkontakt = 0 bzw. „unzuverlässig“)
        if (bpm !in 30..250 || event.accuracy < SensorManager.SENSOR_STATUS_ACCURACY_LOW) return
        Waechter.puls = bpm
        if (laeuft) {
            werte.add(bpm)
            if (bpm > Waechter.pulsMax) Waechter.pulsMax = bpm
        }
        if (dauerhaft) dauerhaftAuswerten(event.timestamp, bpm)
    }

    private fun dauerhaftAuswerten(t: Long, bpm: Int) {
        val schritt = letzterSchrittNs()
        val ohneSchritteNs = e.pulsOhneSchritteMinuten * 60_000_000_000L
        val keineSchritte = schritt == 0L || t - schritt > ohneSchritteNs

        // Verlauf der letzten 3 Minuten (für „kurz vorher noch normal“)
        letzte.addLast(t to bpm)
        while (letzte.isNotEmpty() && t - letzte.first().first > 180_000_000_000L) letzte.removeFirst()

        // Ruhepuls: ruhige Werte ohne Schritte davor, höchstens 30 Minuten alt, Median (mind. 30 Werte)
        if (keineSchritte && istRuhig() && (ruhePuls == 0 || bpm < ruhePuls + e.pulsAnstieg)) {
            ruheWerte.addLast(t to bpm)
            while (ruheWerte.size > 600 || (ruheWerte.isNotEmpty() && t - ruheWerte.first().first > 1_800_000_000_000L))
                ruheWerte.removeFirst()
            if (ruheWerte.size >= 30) {
                val s = ruheWerte.map { it.second }.sorted()
                ruhePuls = s[s.size / 2]
                Waechter.ruhePuls = ruhePuls
            }
        }

        // Puls-Alarm nur bei „fokal mit Bewusstseinsstörung“ und bekanntem Ruhepuls
        if (Anfallsarten.PULS_ART !in e.anfallsarten || ruhePuls == 0) { hochSeitNs = 0L; return }
        val grenze = ruhePuls + e.pulsAnstieg
        if (bpm >= grenze) {
            if (hochSeitNs == 0L) {
                // Plötzlicher Anstieg? 30–90 s vorher noch unter halbem Anstieg, und keine Schritte davor
                val vorher = letzte.filter { t - it.first in 30_000_000_000L..90_000_000_000L }.map { it.second }
                val ploetzlich = vorher.isNotEmpty() && vorher.average() < ruhePuls + e.pulsAnstieg / 2.0
                hochSeitNs = if (ploetzlich && keineSchritte) t else -1L
            }
            if (hochSeitNs > 0L && istRuhig() && keineSchritte) {
                val sek = ((t - hochSeitNs) / 1_000_000_000L).toInt()
                if (sek >= e.pulsAlarmSekunden) {
                    hochSeitNs = -1L      // erst wieder nach einem Abfall
                    beiPulsAlarm(bpm, ruhePuls, sek)
                }
            } else if (hochSeitNs > 0L && !keineSchritte) {
                hochSeitNs = -1L
            }
        } else if (bpm < grenze - 5) {
            hochSeitNs = 0L
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
