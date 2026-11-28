package com.example.epiwatch.presentation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager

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
 * - **Kurzmessung** (Standard, spart Akku): Ist „dauerhaft“ aus, misst die Uhr alle „Ruhepuls messen alle“ Minuten
 *   ca. 40 s, wenn sie ruhig ist und vorher keine Schritte kamen. Die ersten 10 s (Sensor pendelt sich ein) zählen nicht.
 *   So ist der Ruhepuls bekannt – für „Puls bestätigt Anfall“ (+[Einstellungen.pulsProzent] %) und das Lernen (Puls über Ruhe).
 * - **Test ohne Puls** ([Waechter.pulsTest]): Puls bestätigt nichts und kommt nicht in die Lern-Merkmale.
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

    // Kurzmessung (Ruhepuls ohne Dauermessung)
    private val hand = Handler(Looper.getMainLooper())
    private var stichprobe = false
    private var stichStartNs = 0L
    private var stichLetzteMs = 0L
    private var stichWach: PowerManager.WakeLock? = null
    private var testVorher = false

    fun erlaubt(): Boolean = c.checkSelfPermission(PULS_RECHT) == PackageManager.PERMISSION_GRANTED
    fun vorhanden(): Boolean = sensor != null

    /** Größe des Hardware-Puffers – 0 heißt: ohne wache Uhr gehen Pulswerte verloren. */
    fun puffer(): Int = sensor?.fifoMaxEventCount ?: 0

    /** Dauerhaft messen an/aus; [latenz] = so lange darf der Sensor bündeln (wie die Bewegungsmessung). */
    fun dauerhaftSetzen(an: Boolean, latenz: Int) {
        dauerhaft = an
        latenzS = latenz
        if (!an) {
            letzte.clear(); hochSeitNs = 0L
            // Ruhepuls behalten, wenn er per Kurzmessung weiter gepflegt wird
            if (e.pulsStichprobeMin == 0) { ruhePuls = 0; ruheWerte.clear(); Waechter.ruhePuls = 0 }
        }
        abgleichen()
    }

    /** Sensor an-/abmelden: bei Verdacht/Alarm sofort (Latenz 0), dauerhaft gebündelt. */
    private fun abgleichen() {
        val soll = (laeuft || dauerhaft || stichprobe) && sensor != null && erlaubt()
        val lat = if (laeuft || stichprobe) 0 else latenzS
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
        stichprobeEnde(false)
        if (angemeldet) sm.unregisterListener(this)
        angemeldet = false
        Waechter.puls = 0
        Waechter.pulsMax = 0
    }

    /** Ist der aktuelle Puls deutlich erhöht (über Ruhepuls + Anstieg, ohne Ruhepuls ab 100)? */
    fun erhoeht(): Boolean {
        val p = Waechter.puls
        if (p <= 0 || Waechter.pulsTest()) return false
        // Studien (Anfall-Tachykardie): über 20 % über dem Ruhepuls ODER über 100 bpm
        return p >= PULS_HOCH_OHNE_RUHE || (ruhePuls > 0 && p >= ruhePuls * (100 + e.pulsProzent) / 100)
    }

    /**
     * Jede Sekunde bzw. beim Wecken: Test ohne Puls abgelaufen? Kurzmessung fällig?
     * [ohneSchritte] = so lange (Einstellung) keine Schritte, [pause] = Überwachung pausiert (nicht getragen, lädt).
     */
    fun takt(pause: Boolean) {
        val test = Waechter.pulsTest()
        if (test != testVorher) {
            testVorher = test
            Protokoll.schreiben(c, if (test) T("Test ohne Puls: Puls bestätigt nichts und zählt nicht beim Lernen (bis {0})",
                java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY).format(java.util.Date(Waechter.pulsTestBis)))
                else T("Test ohne Puls beendet – Puls zählt wieder"), Art.SYSTEM)
            Sync.einstellungenSenden(c)
        }
        val min = e.pulsStichprobeMin
        if (min <= 0 || dauerhaft || laeuft || stichprobe || pause || sensor == null || !erlaubt()) return
        val jetzt = System.currentTimeMillis()
        if (jetzt - stichLetzteMs < min * 60_000L) return
        if (!istRuhig() || !ohneSchritte(android.os.SystemClock.elapsedRealtimeNanos())) return
        stichLetzteMs = jetzt
        stichprobe = true
        stichStartNs = android.os.SystemClock.elapsedRealtimeNanos()
        // Uhr bis zum Ende wach halten, sonst kommen die Werte erst beim nächsten Wecken
        stichWach = (c.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EpiEye:Ruhepuls").apply { setReferenceCounted(false); acquire(STICH_S * 1000L + 5000L) }
        abgleichen()
        hand.postDelayed({ stichprobeEnde(true) }, STICH_S * 1000L)
    }

    private fun stichprobeEnde(normal: Boolean) {
        if (!stichprobe) return
        stichprobe = false
        hand.removeCallbacksAndMessages(null)
        if (normal && angemeldet) sm.flush(this)
        abgleichen()
        stichWach?.let { if (it.isHeld) it.release() }
        stichWach = null
    }

    private fun ohneSchritte(t: Long): Boolean {
        val schritt = letzterSchrittNs()
        return schritt == 0L || t - schritt > e.pulsOhneSchritteMinuten * 60_000_000_000L
    }

    /** Ruhiger Wert ohne Schritte davor → zählt zum Ruhepuls (Median). */
    private fun ruheSammeln(t: Long, bpm: Int, keineSchritte: Boolean) {
        if (!keineSchritte || !istRuhig() || (ruhePuls != 0 && bpm >= ruhePuls * (100 + e.pulsProzent) / 100)) return
        // dauerhaft: 30 min, mind. 30 Werte · Kurzmessung: 60 min, mind. 10 Werte
        val alterNs = if (dauerhaft) 1_800_000_000_000L else 3_600_000_000_000L
        val mind = if (dauerhaft) 30 else 10
        ruheWerte.addLast(t to bpm)
        while (ruheWerte.size > 600 || (ruheWerte.isNotEmpty() && t - ruheWerte.first().first > alterNs)) ruheWerte.removeFirst()
        if (ruheWerte.size >= mind) {
            val s = ruheWerte.map { it.second }.sorted()
            val neu = s[s.size / 2]
            if (ruhePuls == 0 || kotlin.math.abs(neu - ruhePuls) >= 5)
                Protokoll.schreiben(c, T("❤ Ruhepuls {0} bpm", neu) + if (dauerhaft) "" else " (" + T("Kurzmessung") + ")", Art.SYSTEM)
                    .also { Waechter.ruhePuls = neu; Sync.einstellungenSenden(c) }
            ruhePuls = neu
            Waechter.ruhePuls = ruhePuls
        }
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
        else if (stichprobe && event.timestamp - stichStartNs > 10_000_000_000L)   // erste 10 s: Sensor pendelt sich ein
            ruheSammeln(event.timestamp, bpm, ohneSchritte(event.timestamp))
    }

    private fun dauerhaftAuswerten(t: Long, bpm: Int) {
        val keineSchritte = ohneSchritte(t)

        // Verlauf der letzten 3 Minuten (für „kurz vorher noch normal“)
        letzte.addLast(t to bpm)
        while (letzte.isNotEmpty() && t - letzte.first().first > 180_000_000_000L) letzte.removeFirst()

        // Ruhepuls: ruhige Werte ohne Schritte davor, höchstens 30 Minuten alt, Median (mind. 30 Werte)
        ruheSammeln(t, bpm, keineSchritte)

        // Puls-Alarm nur bei „fokal mit Bewusstseinsstörung“ und bekanntem Ruhepuls (nicht im Test ohne Puls)
        if (Anfallsarten.PULS_ART !in e.anfallsarten || ruhePuls == 0 || Waechter.pulsTest()) { hochSeitNs = 0L; return }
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

    companion object {
        /** Dauer einer Kurzmessung (s). */
        const val STICH_S = 40
    }
}
