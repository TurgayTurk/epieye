package com.example.epiwatch.presentation

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.BatteryManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.media.AudioManager
import android.media.ToneGenerator
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorEventListener2
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import com.google.android.gms.wearable.Wearable
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Hintergrund-Überwachung.
 *
 * Läuft als Vordergrund-Dienst weiter, auch wenn der Bildschirm aus ist oder die App
 * geschlossen wurde (erkennbar an der Benachrichtigung "EpiEye überwacht").
 * Wird nach einem Neustart der Uhr automatisch wieder gestartet, wenn sie vorher an war.
 *
 * Ablauf: Bewegung messen → jede Sekunde auswerten → Verdacht hält an → Countdown (abbrechbar)
 *         → Notruf (SMS + Anrufe, bevorzugt über das Handy).
 */
class UeberwachungsDienst : Service(), SensorEventListener {

    companion object {
        const val AKTION_START = "com.example.epiwatch.START"
        const val AKTION_STOPP = "com.example.epiwatch.STOPP"
        const val AKTION_GUT = "com.example.epiwatch.GUT"
        /** Wächter (alle 15 min): läuft die Überwachung noch? Sonst neu starten. */
        const val AKTION_PRUEFEN = "com.example.epiwatch.PRUEFEN"
        private const val WAECHTER_MINUTEN = 15L
        /** Zeit-Wecker im Modus „Schlafen + Wecken“ (vom WeckEmpfaenger ausgelöst). */
        const val AKTION_WECKEN = "com.example.epiwatch.WECKEN"
        /** Uhr lange abgenommen → einmal „Uhr wieder anlegen?“ (AlarmManager). */
        const val AKTION_ERINNERN = "com.example.epiwatch.ERINNERN"
        /** So lange muss die Uhr abgenommen sein, bevor pausiert wird (kurz Armband richten ≠ abgenommen). */
        private const val ABGENOMMEN_PAUSE_MS = 5_000L

        /** Laufender Dienst – damit der Zeit-Wecker ihn direkt wecken kann. */
        @Volatile var instanz: UeberwachungsDienst? = null

        private const val KANAL_LAUFEND = "ueberwachung"
        private const val KANAL_ALARM = "alarm"
        private const val KANAL_VERDACHT = "verdacht"
        private const val ID_LAUFEND = 1
        private const val ID_ALARM = 2
        private const val ID_VERDACHT = 3

        private const val FENSTER_SEKUNDEN = 5          // so viele Sekunden werden jeweils ausgewertet
        private const val ABTASTUNG_US = 40_000         // 25 Messungen pro Sekunde (spart Akku, reicht bis 12 Hz)

        /** Vom Bildschirm aus: Überwachung starten / stoppen / "Mir geht's gut". */
        fun senden(context: Context, aktion: String) {
            val intent = Intent(context, UeberwachungsDienst::class.java).setAction(aktion)
            if (aktion == AKTION_START || aktion == AKTION_PRUEFEN) context.startForegroundService(intent)
            else context.startService(intent)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var einstellungen: Einstellungen
    private lateinit var notruf: Notruf
    private lateinit var sensorManager: SensorManager
    private var sensor: Sensor? = null

    // Sturzerkennung: lineare Beschleunigung (Aufprall, Ruhe) + Schwerkraft (Lage), 50 Messungen/s
    private var sturzSensor: Sensor? = null
    private var lageSensor: Sensor? = null
    private var sturzSensorAn = false
    private lateinit var sturz: SturzErkennung
    private val sturzHorcher = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (Waechter.kalibrierungLaeuft) { sturz.zuruecksetzen(); return }
            if (Waechter.zustand != Zustand.OK && Waechter.zustand != Zustand.VERDACHT) { sturz.zuruecksetzen(); return }
            val v = event.values
            if (event.sensor.type == Sensor.TYPE_GRAVITY) sturz.schwerkraft(event.timestamp, v[0], v[1], v[2])
            else sturz.messung(event.timestamp, v[0], v[1], v[2])
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }
    private var wachHalten: PowerManager.WakeLock? = null
    private lateinit var puls: PulsMessung
    private var taktZaehler = 0
    private var warNichtErreichbar = false

    private val fenster = ArrayDeque<Messung>()

    /** Zeitstempel der letzten Messung – zur Diagnose, ob die Uhr Werte zurückhält. */
    private var letzteMessungNs = 0L
    private fun verspaetungText(): String {
        if (letzteMessungNs == 0L) return ""
        val s = (android.os.SystemClock.elapsedRealtimeNanos() - letzteMessungNs) / 1e9
        return if (s > 1.5) " · " + T("⚠ {0} s verspätet", "%.0f".format(s)) else ""
    }

    /** Messwerte Sekunde für Sekunde während eines Verdachts (für das Protokoll): [Zeit, Stärke, Hz] */
    private val verlauf = mutableListOf<Triple<Long, Float, Float>>()

    /** Läuft jede Sekunde. */
    private val sekundenTakt = object : Runnable {
        override fun run() {
            takt()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instanz = this
        Absturz.einrichten(this)
        einstellungen = Einstellungen.holen(this)
        notruf = Notruf(this, einstellungen) { code, text ->
            Waechter.protokoll.add(text)
            Protokoll.schreiben(this, text, artVonCode(code), code = code)
            Log.i("EpiEye", "Notruf: [$code] $text")
            if (Waechter.zustand == Zustand.HILFE) alarmBenachrichtigung(T("Hilfe wird gerufen"), text)
        }
        notruf.beiNiemandErreicht = { alarmTonStarten() }
        sturz = SturzErkennung(
            einstellungen,
            verworfen = { text -> handler.post { Protokoll.schreiben(this, text, Art.SYSTEM) } }
        ) { werte -> handler.post { sturzErkannt(werte) } }
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        puls = PulsMessung(this, sensorManager, einstellungen,      // erst nach dem SensorManager anlegen!
            istRuhig = { Waechter.zustand == Zustand.OK && Waechter.fensterMittel < einstellungen.schwelleStaerke / 2f },
            letzterSchrittNs = { schritte.lastOrNull() ?: 0L },
            beiPulsAlarm = { bpm, ruhe, sek -> handler.post { pulsAlarm(bpm, ruhe, sek) } })
        // Bevorzugt die "Wake-up"-Variante: Sie liefert auch bei ausgeschaltetem Bildschirm zuverlässig
        // Werte und weckt den Prozessor bei Bedarf selbst. Sonst die normale Variante.
        sensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION, true)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        // Derselbe Sensortyp wie die Anfallserkennung – liefert auch bei dunklem Display sofort
        // (der rohe Beschleunigungssensor wurde von der Uhr bis zu 51 s zurückgehalten)
        sturzSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION, true)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        lageSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY, true)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        kanaeleAnlegen()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            AKTION_STOPP -> {
                stoppen()
                return START_NOT_STICKY
            }
            AKTION_GUT -> mirGehtsGut()
            AKTION_ERINNERN -> anlegenErinnern()
            AKTION_PRUEFEN -> {
                val warAus = !Waechter.laeuft
                starten()
                waechterPlanen()        // nächste Prüfung in 15 min
                if (warAus) Protokoll.schreiben(this, T("⚠ Überwachung lief nicht – automatisch neu gestartet"), Art.SYSTEM)
            }
            // START – oder null, wenn Android den Dienst nach dem Beenden neu startet
            else -> starten()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        instanz = null
        aufraeumen()
        notruf.freigeben()
        super.onDestroy()
    }

    // ---------- Starten / Stoppen ----------

    @SuppressLint("WakelockTimeout")
    private fun starten() {
        vordergrundStarten()
        if (Waechter.laeuft) return     // läuft schon

        einstellungen.ueberwachungAn = true

        fenster.clear()
        Waechter.zustand = Zustand.OK
        tragenStarten()           // getragen? lädt? → ggf. pausieren
        akkuAbgleichen()          // Wake-Lock + Sensoren nach den Energiespar-Einstellungen
        handler.removeCallbacks(sekundenTakt)
        handler.post(sekundenTakt)
        waechterPlanen()
        if (!puls.erlaubt()) Protokoll.schreiben(this, T("Hinweis: Puls-Messung nicht erlaubt (Berechtigung fehlt)"), Art.SYSTEM)

        Waechter.verdachtSekunden = 0
        Protokoll.schreiben(this, T("Überwachung gestartet"), Art.UEBERWACHUNG)
        akkuProtokollieren()
        hinweiseProtokollieren()
        Log.i("EpiEye", "Überwachung gestartet")
    }

    private fun stoppen() {
        einstellungen.ueberwachungAn = false
        getSystemService(android.app.AlarmManager::class.java)?.cancel(waechterIntent())
        if (Waechter.zustand == Zustand.ALARM) notruf.abbrechen()
        aufraeumen()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        Protokoll.schreiben(this, T("Überwachung gestoppt"), Art.UEBERWACHUNG)
        Log.i("EpiEye", "Überwachung gestoppt")
    }

    private fun aufraeumen() {
        tragenStoppen()
        alarmTonStoppen()
        if (::puls.isInitialized) puls.abbrechen()
        sensorManager.unregisterListener(this)
        sensorManager.unregisterListener(sturzHorcher)
        messungAus()
        Aufzeichnung.schreiben(this)
        handler.removeCallbacksAndMessages(null)
        wachHalten?.let { if (it.isHeld) it.release() }
        wachHalten = null
        fenster.clear()
        benachrichtigungen().cancel(ID_ALARM)
        benachrichtigungen().cancel(ID_VERDACHT)
        Waechter.zustand = Zustand.AUS
    }

    // ---------- Messen ----------

    override fun onSensorChanged(event: SensorEvent) {
        if (schlafModusAn) return       // im Modus „Schlafen + Wecken“ kommen die Werte vom Puffer-Sensor
        letzteMessungNs = event.timestamp
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        fenster.addLast(Messung(event.timestamp, x, y, z, sqrt(x * x + y * y + z * z)))

        // Messungen, die älter als das Fenster sind, entfernen
        val grenze = event.timestamp - FENSTER_SEKUNDEN * 1_000_000_000L
        while (fenster.isNotEmpty() && fenster.first().zeitNs < grenze) fenster.removeFirst()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // ---------- Energiesparen ----------

    private var letzteErreichbarkeitMs = 0L

    /**
     * Muss die Uhr gerade wach bleiben? Einstellung – oder immer bei Verdacht, Alarm und Kalibrierung,
     * und im Modus „Schlafen + Wecken“ solange Bewegung da ist oder eine Sturz-Prüfung läuft.
     */
    private fun wachNoetig(): Boolean =
        einstellungen.akkuWachHalten || Waechter.kalibrierungLaeuft ||
            Waechter.zustand == Zustand.VERDACHT || Waechter.zustand == Zustand.ALARM || Waechter.zustand == Zustand.HILFE ||
            Waechter.zustand == Zustand.FRAGE || stilleBisNs != 0L ||
            (einstellungen.pauseAbgenommen && !getragen && Waechter.pausiert.isEmpty()) || hautLaeuft ||
            (schlafModusAn && (sturz.beschaeftigt ||
                android.os.SystemClock.elapsedRealtime() - letzteAktivitaetMs < AKTIV_NACHLAUF_MS))

    /**
     * Wake-Lock und Sensor-Anmeldung an die Energiespar-Einstellungen anpassen (läuft jede Sekunde, solange die Uhr wach ist).
     * Ohne Wake-Lock darf der Prozessor schlafen; der Sensor sammelt dann bis zu „abholen“ Sekunden und liefert gebündelt.
     */
    @SuppressLint("WakelockTimeout")
    private fun akkuAbgleichen() {
        if (!Waechter.laeuft) return
        pauseAbgleichen()
        messungAbgleichen()
        val wach = wachNoetig()
        if (wach && wachHalten == null) {
            wachHalten = (getSystemService(POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EpiEye:Ueberwachung")
                .apply { acquire() }
        } else if (!wach && wachHalten != null) {
            wachHalten?.let { if (it.isHeld) it.release() }
            wachHalten = null
        }
    }

    /** Einmal beim Start: Energiespar-Einstellungen und Sensor-Eigenschaften ins Protokoll (zur Auswertung des Akku-Tests). */
    private fun akkuProtokollieren() {
        fun wake(s: Sensor?) = when { s == null -> T("fehlt"); s.isWakeUpSensor -> T("ja"); else -> T("nein") }
        val e = einstellungen
        Protokoll.schreiben(
            this,
            T("Energiesparen: Uhr wach halten {0} · abholen alle {1} s · Erreichbarkeit alle {2} min · Sturz {3}/s",
                if (e.akkuWachHalten) T("an") else T("aus"), e.akkuAbholenSekunden, e.akkuErreichbarMinuten, e.akkuSturzRate) +
                " · " + T("Wake-up-Sensor: Bewegung {0}, Lage {1}", wake(sensor), wake(lageSensor)),
            Art.SYSTEM
        )
        sensorenProtokollieren()
    }

    /**
     * Diagnose für das Akku-Problem: Welche Sensoren der Uhr können den Prozessor wecken („Wake-up“)?
     * Ein Wake-up-Sensor für Bewegung würde erlauben, die Uhr schlafen zu lassen und nur bei Bedarf zu wecken.
     * Wird nur geschrieben, wenn sich die Liste geändert hat (also einmal pro Uhr).
     */
    private fun sensorenProtokollieren() {
        val alle = sensorManager.getSensorList(Sensor.TYPE_ALL)
        fun kurz(s: Sensor) = s.name + " [" + s.stringType.substringAfterLast('.') +
            (if (s.fifoMaxEventCount > 0) ", FIFO " + s.fifoMaxEventCount else "") + "]"
        val wach = alle.filter { it.isWakeUpSensor }.map { kurz(it) }
        val andere = alle.filter { !it.isWakeUpSensor }.map { kurz(it) }
        val text = T("Sensoren mit Wake-up ({0} von {1}): {2}", wach.size, alle.size, wach.joinToString("; ").ifEmpty { "–" }) +
            " · " + T("ohne Wake-up: {0}", andere.joinToString("; "))
        val p = Speicher.prefs(this, "diagnose")
        if (p.getString("sensoren", "") == text) return
        p.edit().putString("sensoren", text).apply()
        Protokoll.schreiben(this, text, Art.SYSTEM)
    }

    // ---------- Messen: ein Weg für beide Modi ----------
    //
    // Gemessen wird immer mit dem echten Beschleunigungssensor + Gyroskop (Hardware-Puffer für ~10 000 Werte);
    // Schwerkraft und Bewegung trennt [LageRechner] – genauso wie in der Kalibrierung. So messen „wach halten“,
    // „Schlafen + Wecken“ und Kalibrierung gleich (vorher: fertiger Sensor „Linear Acceleration“ im Wach-Modus,
    // selbst gerechneter Tiefpass im Schlaf-Modus → beim Gehen/Tanzen unterschiedliche Werte, Fehlalarme).
    //
    // Modus „Schlafen + Wecken“ (Uhr ständig wach halten = aus): Der Prozessor darf schlafen; geweckt wird er von Wake-up-Sensoren (Lage der Uhr,
    // Handgelenk kippen) und spätestens vom Zeit-Wecker. Dann wird der Puffer abgeholt und Sekunde für Sekunde nach den
    // Zeitstempeln ausgewertet – rückwirkend, so als wäre die Uhr die ganze Zeit wach gewesen. Ist Bewegung dabei,
    // bleibt die Uhr wach, bis wieder Ruhe ist.

    /** Wecker (Wake-up-Sensoren + Zeit-Wecker) aktiv = Modus „Schlafen + Wecken“. */
    private var schlafModusAn = false
    /** Beschleunigungssensor + Gyroskop angemeldet, mit dieser Sammel-Dauer (s) und Rate (/s). */
    private var messungAn = false
    private var messLatenzS = 0
    private var messRate = 0
    private var rohSensor: Sensor? = null
    private var drehSensor: Sensor? = null
    /** Schrittzähler (Schritt erkannt) – Filter gegen Fehlalarme beim Gehen. Zeitstempel der letzten Schritte (ns). */
    private var schrittSensor: Sensor? = null
    private val schritte = ArrayDeque<Long>()
    private var schritteHinweisMs = 0L
    private var lage: LageRechner? = null
    private val weckSensoren = mutableListOf<Sensor>()
    private var kurzWach: PowerManager.WakeLock? = null
    private var letzteAktivitaetMs = 0L
    private var naechsteSekundeNs = 0L
    private val AKTIV_NACHLAUF_MS = 30_000L        // nach Bewegung so lange wach bleiben
    private val ROH_SAMMELN_S = 60                 // Puffer bis 60 s – geweckt wird vorher (Zeit-Wecker)

    private val rohHorcher = object : SensorEventListener2 {
        override fun onSensorChanged(e: SensorEvent) {
            if (e.sensor.type == Sensor.TYPE_STEP_DETECTOR) { schritt(e.timestamp); return }
            val l = lage ?: return
            if (e.sensor.type == Sensor.TYPE_GYROSCOPE) l.drehung(e.timestamp, e.values[0], e.values[1], e.values[2])
            else l.beschleunigung(e.timestamp, e.values[0], e.values[1], e.values[2])
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        override fun onFlushCompleted(s: Sensor?) {}
    }

    private val weckHorcher = object : SensorEventListener2 {
        override fun onSensorChanged(e: SensorEvent) { geweckt() }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        override fun onFlushCompleted(s: Sensor?) {}
    }

    /**
     * Sensoren und Modus an die Einstellungen anpassen (läuft jede Sekunde, solange die Uhr wach ist).
     * Wach: Sammel-Dauer = „abholen“ (abgeholt wird per flush). Schlafen + Wecken: Sammel-Dauer 60 s + Wecker.
     */
    private fun messungAbgleichen() {
        if (!Waechter.laeuft || Waechter.pausiert.isNotEmpty()) { messungAus(); return }
        val schlafen = !einstellungen.akkuWachHalten
        val latenz = if (schlafen) ROH_SAMMELN_S else einstellungen.akkuAbholenSekunden.coerceIn(1, 10)
        val rate = if (einstellungen.sturzAn) (if (einstellungen.akkuSturzRate <= 25) 25 else 50) else 25
        // Erlaubnis für Schritte erst später erteilt → Sensoren neu anmelden
        val schritteNeu = messungAn && schrittSensor == null &&
            sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) != null &&
            checkSelfPermission(android.Manifest.permission.ACTIVITY_RECOGNITION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!messungAn || latenz != messLatenzS || rate != messRate || schritteNeu) {
            val roh = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
            rohSensor = roh
            drehSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
            // Schritte: lieber die Variante ohne Wecken (Bündeln wie die anderen Werte), braucht die Erlaubnis „Körperliche Aktivität“
            schrittSensor = if (checkSelfPermission(android.Manifest.permission.ACTIVITY_RECOGNITION) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED)
                sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR, false)
                    ?: sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
            else null
            if (messungAn) sensorManager.flush(rohHorcher)      // Gesammeltes noch abholen
            sensorManager.unregisterListener(rohHorcher)
            if (!messungAn) {
                fenster.clear(); sturz.zuruecksetzen(); naechsteSekundeNs = 0L
                lage = LageRechner(drehSensor != null) { ts, lx, ly, lz, gx, gy, gz -> messwert(ts, lx, ly, lz, gx, gy, gz) }
            }
            sensorManager.registerListener(rohHorcher, roh, 1_000_000 / rate, latenz * 1_000_000)
            drehSensor?.let { sensorManager.registerListener(rohHorcher, it, 1_000_000 / rate, latenz * 1_000_000) }
            schrittSensor?.let { sensorManager.registerListener(rohHorcher, it, SensorManager.SENSOR_DELAY_NORMAL, latenz * 1_000_000) }
            if (!messungAn) {
                Protokoll.schreiben(this, T("Messung: Beschleunigung + {0} ({1}/s)",
                    drehSensor?.name ?: T("ohne Gyroskop"), rate) +
                    " · " + (if (schrittSensor != null) T("Schritte: ja") else T("Schritte: nein (Erlaubnis „Körperliche Aktivität“ fehlt?)")),
                    Art.SYSTEM)
            }
            messungAn = true; messLatenzS = latenz; messRate = rate
        }

        // Puls dauerhaft (Ruhepuls, Puls-Alarm): gebündelt wie die Bewegung
        val pulsSoll = einstellungen.pulsDauerhaft && puls.vorhanden() && puls.erlaubt()
        if (pulsSoll != pulsDauerhaftAn || (pulsSoll && latenz != pulsLatenzS)) {
            puls.dauerhaftSetzen(pulsSoll, latenz)
            if (pulsSoll && !pulsDauerhaftAn) {
                Protokoll.schreiben(this, T("❤ Puls dauerhaft an: Sensor-Puffer {0} Werte", puls.puffer()) +
                    (if (puls.puffer() == 0 && schlafen) " · " + T("⚠ ohne Puffer fehlen Werte, während die Uhr schläft") else ""),
                    Art.SYSTEM)
            }
            pulsDauerhaftAn = pulsSoll; pulsLatenzS = latenz
        }
        if (einstellungen.pulsDauerhaft && !pulsSoll && !pulsHinweisFehlt) {
            pulsHinweisFehlt = true
            Protokoll.schreiben(this, T("⚠ Puls dauerhaft eingestellt, aber kein Pulssensor oder keine Erlaubnis"), Art.SYSTEM)
        }

        if (schlafen && !schlafModusAn) {
            val gesucht = setOf("device_orientation", "wrist_tilt_gesture")
            weckSensoren.clear()
            weckSensoren += sensorManager.getSensorList(Sensor.TYPE_ALL)
                .filter { it.isWakeUpSensor && it.stringType.substringAfterLast('.') in gesucht }
                .distinctBy { it.stringType }
            weckSensoren.forEach { sensorManager.registerListener(weckHorcher, it, SensorManager.SENSOR_DELAY_NORMAL) }
            schlafModusAn = true
            letzteAktivitaetMs = android.os.SystemClock.elapsedRealtime()
            zeitWeckerPlanen()
            Protokoll.schreiben(
                this,
                T("Schlafen + Wecken an: Wecker {0} · Zeit-Wecker alle {1} s · Puffer-Sensor {2} ({3}/s)",
                    weckSensoren.joinToString(", ") { it.stringType.substringAfterLast('.') }.ifEmpty { "–" },
                    einstellungen.akkuWeckerSekunden, rohSensor?.name ?: "–", rate),
                Art.SYSTEM
            )
        } else if (!schlafen && schlafModusAn) {
            weckerAus()
            Protokoll.schreiben(this, T("Schlafen + Wecken aus – Uhr bleibt ständig wach"), Art.SYSTEM)
        }
    }

    private fun weckerAus() {
        if (!schlafModusAn) return
        sensorManager.unregisterListener(weckHorcher)
        getSystemService(android.app.AlarmManager::class.java)?.cancel(weckIntent())
        kurzWach?.let { if (it.isHeld) it.release() }
        schlafModusAn = false
    }

    private var pulsDauerhaftAn = false
    private var pulsLatenzS = 0
    private var pulsHinweisFehlt = false

    private fun messungAus() {
        if (pulsDauerhaftAn) { puls.dauerhaftSetzen(false, 0); pulsDauerhaftAn = false }
        weckerAus()
        if (messungAn) sensorManager.unregisterListener(rohHorcher)
        messungAn = false; messLatenzS = 0; messRate = 0
        lage = null
        fenster.clear(); sturz.zuruecksetzen()
    }

    /** Uhrzeit (ms) der zuletzt ausgewerteten Messsekunde – für „Sekunde für Sekunde“ im Verlauf. */
    private var sekundeWandMs = 0L

    // „Sturz, danach Anfall“
    private var nachSturzAktiv = false
    private var nachSturzHinweisNs = 0L
    private var zuckenSekunden = 0
    private var zuckenGemeldet = false

    /** Ist gerade das Zeitfenster nach einem Aufprall (empfindlichere Anfallserkennung)? */
    private fun nachSturz(jetztNs: Long): Boolean {
        val a = sturz.letzterAufprallNs
        return einstellungen.nachSturzEmpfindlich && einstellungen.sturzAn && a != 0L &&
            jetztNs - a in 0..einstellungen.nachSturzSekunden * 1_000_000_000L
    }

    /** Lage der Uhr (Schwerkraft-Richtung ×100), Mittel der letzten 3 s – null, wenn noch nichts gemessen. */
    fun aktuelleLage(): IntArray? {
        val l = letzteSekunden.toList().takeLast(3)
        if (l.isEmpty()) return null
        return intArrayOf(l.map { it.lx }.average().toInt(), l.map { it.ly }.average().toInt(), l.map { it.lz }.average().toInt())
    }

    /** Eigenes Anfall-Profil, dessen Lage gerade passt (oder null). */
    private var aktivesProfil: Profil? = null
    private var profilHinweisId = 0L

    /** Stärke-Grenze für Anfälle – nach einem Aufprall bzw. in einer Profil-Lage niedriger (die niedrigste zählt). */
    private fun anfallProzent(jetztNs: Long): Int {
        var prozent = 100
        if (nachSturz(jetztNs)) prozent = minOf(prozent, einstellungen.nachSturzProzent)
        aktivesProfil?.let { prozent = minOf(prozent, it.prozent) }
        return prozent
    }

    /** Läuft ein Sturz-Alarm und es zuckt rhythmisch (3 s am Stück) → im Verlauf festhalten: möglicher Anfall. */
    private fun zuckenWaehrendSturz() {
        if (zuckenGemeldet || fenster.size < 2) return
        val dauer = (fenster.last().zeitNs - fenster.first().zeitNs) / 1e9f
        if (dauer < 2f) return
        val mittel = fenster.map { it.staerke }.average().toFloat()
        val hz = rhythmusHz(hauptAchse(fenster.map { it.x }, fenster.map { it.y }, fenster.map { it.z }), dauer)
        val zuckt = mittel >= einstellungen.schwelleStaerke * einstellungen.nachSturzProzent / 100f &&
            hz in einstellungen.rhythmusMinHz..einstellungen.rhythmusMaxHz
        zuckenSekunden = if (zuckt) zuckenSekunden + 1 else 0
        if (zuckenSekunden >= 3) {
            zuckenGemeldet = true
            Protokoll.schreiben(this, T("Während des Sturz-Alarms: rhythmisches Zucken (Stärke {0} · {1} Hz) – möglicher Anfall",
                "%.1f".format(mittel), "%.1f".format(hz)), Art.ALARM)
        }
    }

    /** Die letzten Sekunden der Aufzeichnung (für Vergleich und Benennen). */
    private val letzteSekunden = ArrayDeque<Aufzeichnung.Sekunde>()
    private var lernenHinweisGruppe = false

    /** Merkmale der letzten [MERKMAL_SEKUNDEN] Sekunden. */
    private fun aktuelleMerkmale(): Merkmale? = Merkmale.aus(letzteSekunden.toList().takeLast(MERKMAL_SEKUNDEN))

    // Aufzeichnung je Sekunde: Summe/Max der Stärke und letzte Lage seit der letzten vollen Sekunde
    private var sekSumme = 0f
    private var sekMax = 0f
    private var sekAnzahl = 0
    private val sekG = FloatArray(3)

    /** Eine Sekunde in die laufende Aufzeichnung (für Benennen, Nachtragen und Lernen). */
    private fun sekundeAufzeichnen(endeNs: Long) {
        val n = sekAnzahl
        val mittel = if (n > 0) sekSumme / n else 0f
        val max = sekMax
        sekSumme = 0f; sekMax = 0f; sekAnzahl = 0
        if (n == 0) return
        val betrag = sqrt(sekG[0] * sekG[0] + sekG[1] * sekG[1] + sekG[2] * sekG[2]).coerceAtLeast(0.1f)
        val wandMs = System.currentTimeMillis() - (android.os.SystemClock.elapsedRealtimeNanos() - endeNs) / 1_000_000L
        val zustand = when {
            Waechter.kalibrierungLaeuft -> 'K'
            Waechter.zustand == Zustand.VERDACHT -> 'V'
            Waechter.zustand == Zustand.ALARM -> 'A'
            Waechter.zustand == Zustand.HILFE -> 'H'
            else -> 'O'
        }
        val s = Aufzeichnung.Sekunde(
            wandMs, mittel, max, Waechter.fensterMittel, Waechter.fensterHz, schritteVor(endeNs),
            (sekG[0] / betrag * 100).roundToInt(), (sekG[1] / betrag * 100).roundToInt(), (sekG[2] / betrag * 100).roundToInt(),
            Waechter.puls, zustand
        )
        Aufzeichnung.anhaengen(this, s)
        letzteSekunden.addLast(s)
        while (letzteSekunden.size > 60) letzteSekunden.removeFirst()
    }

    /** Ein Schritt (Zeitstempel nach Messzeit) – nur die letzten Sekunden werden gebraucht. */
    private fun schritt(ts: Long) {
        schritte.addLast(ts)
        while (schritte.size > 64) schritte.removeFirst()
    }

    /** Schritte in den [SCHRITT_FENSTER_S] Sekunden vor [bisNs] (Messzeit). */
    private fun schritteVor(bisNs: Long): Int {
        val von = bisNs - SCHRITT_FENSTER_S * 1_000_000_000L
        return schritte.count { it in von..bisNs }
    }

    /** Ein Messwert (Bewegung ohne Schwerkraft + Schwerkraft): an Anfalls- und Sturzerkennung geben, Sekunden takten. */
    private fun messwert(ts: Long, lx: Float, ly: Float, lz: Float, gx: Float, gy: Float, gz: Float) {
        if (!messungAn) return
        letzteMessungNs = ts

        // Anfall: gleiches Fenster wie sonst
        fenster.addLast(Messung(ts, lx, ly, lz, sqrt(lx * lx + ly * ly + lz * lz)))
        val grenze = ts - FENSTER_SEKUNDEN * 1_000_000_000L
        while (fenster.isNotEmpty() && fenster.first().zeitNs < grenze) fenster.removeFirst()

        // Sturz: lineare Beschleunigung + Lage (Schwerkraft)
        if (einstellungen.sturzAn && !Waechter.kalibrierungLaeuft &&
            (Waechter.zustand == Zustand.OK || Waechter.zustand == Zustand.VERDACHT)) {
            sturz.schwerkraft(ts, gx, gy, gz)
            sturz.messung(ts, lx, ly, lz)
        } else {
            sturz.zuruecksetzen()
        }

        // Sekundentakt nach Messzeit (nicht nach Uhrzeit) – so wird ein abgeholter Puffer rückwirkend ausgewertet
        if (naechsteSekundeNs == 0L || ts - naechsteSekundeNs > 10_000_000_000L) naechsteSekundeNs = ts + 1_000_000_000L
        sekSumme += sqrt(lx * lx + ly * ly + lz * lz).let { if (it > sekMax) sekMax = it; it }
        sekAnzahl++
        sekG[0] = gx; sekG[1] = gy; sekG[2] = gz
        while (ts >= naechsteSekundeNs) {
            messSekunde(naechsteSekundeNs)
            naechsteSekundeNs += 1_000_000_000L
        }
    }

    /** Eine Sekunde (nach Messzeit) ist vorbei → Anfallserkennung wie im Wach-Modus. */
    private fun messSekunde(endeNs: Long) {
        // Uhrzeit dieser Messsekunde (bei rückwirkender Auswertung liegt sie in der Vergangenheit)
        sekundeWandMs = System.currentTimeMillis() - (android.os.SystemClock.elapsedRealtimeNanos() - endeNs) / 1_000_000L
        if ((Waechter.zustand == Zustand.ALARM || Waechter.zustand == Zustand.HILFE) && Waechter.grund == "STURZ") zuckenWaehrendSturz()
        try {
            sekundeAufzeichnen(endeNs)
        } catch (e: Exception) {
            Log.e("EpiEye", "Aufzeichnung", e)
        }
        if (Waechter.kalibrierungLaeuft && (Waechter.zustand == Zustand.OK || Waechter.zustand == Zustand.VERDACHT)) {
            Waechter.verdachtSekunden = 0
            return
        }
        puls.takt(Waechter.pausiert.isNotEmpty())
        if (Waechter.zustand == Zustand.OK || Waechter.zustand == Zustand.VERDACHT) {
            fensterPruefen()
            // Bewegung ab halber Grenze (oder laufender Verdacht) → wach bleiben, damit nichts verzögert wird
            if (Waechter.fensterMittel >= einstellungen.schwelleStaerke * 0.5f || Waechter.zustand == Zustand.VERDACHT) {
                letzteAktivitaetMs = android.os.SystemClock.elapsedRealtime()
            }
        }
    }

    /** Wake-up-Sensor oder Zeit-Wecker: kurz wach bleiben und den Puffer abholen. */
    fun geweckt() {
        if (!schlafModusAn) return
        if (kurzWach == null) {
            kurzWach = (getSystemService(POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EpiEye:Wecken")
                .apply { setReferenceCounted(false) }
        }
        kurzWach?.acquire(3_000L)
        rohSensor?.let { sensorManager.flush(rohHorcher) }
        puls.abholen()
        puls.takt(Waechter.pausiert.isNotEmpty())
        // nach dem Abholen entscheiden, ob die Uhr wach bleiben muss (Bewegung, Sturz-Prüfung, Verdacht)
        handler.postDelayed({ akkuAbgleichen() }, 1_500)
    }

    private fun weckIntent() = PendingIntent.getBroadcast(
        this, 79, Intent(this, WeckEmpfaenger::class.java).setAction(AKTION_WECKEN),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** Zeit-Wecker: spätestens nach „Zeit-Wecker alle“ Sekunden aufwachen, auch im Tiefschlaf. */
    fun zeitWeckerPlanen() {
        if (!schlafModusAn) return
        try {
            getSystemService(android.app.AlarmManager::class.java)?.setExactAndAllowWhileIdle(
                android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP,
                android.os.SystemClock.elapsedRealtime() + einstellungen.akkuWeckerSekunden.coerceIn(10, 60) * 1000L,
                weckIntent()
            )
        } catch (e: SecurityException) {
            Protokoll.schreiben(this, T("⚠ Zeit-Wecker nicht erlaubt – Schlafen + Wecken unsicher"), Art.SYSTEM)
        }
    }

    /** Sturz erkannt → derselbe Countdown und Notruf wie bei einem Anfall. */
    private fun sturzErkannt(werte: JSONObject) {
        if (Waechter.zustand != Zustand.OK && Waechter.zustand != Zustand.VERDACHT) return
        benachrichtigungen().cancel(ID_VERDACHT)
        if (Waechter.zustand == Zustand.OK) Protokoll.gruppeStarten()
        val winkel = werte.optDouble("winkel")
        val verzoegerung = werte.optDouble("verzoegerung")
        Protokoll.schreiben(
            this,
            T("Sturz erkannt: Aufprall {0} g (Grenze {1} g)", "%.1f".format(werte.optDouble("aufprall")),
                "%.1f".format(werte.optDouble("grenzeG"))) +
                (if (winkel >= 0) " · " + T("Lage {0}° verändert", "%.0f".format(winkel)) else "") +
                " · " + T("{0} s ruhig", werte.optInt("ruhe")) +
                (if (verzoegerung > 1.5) " · " + T("⚠ {0} s verspätet ausgewertet", "%.0f".format(verzoegerung)) else ""),
            Art.VERDACHT
        )
        alarmStarten(werte)
    }

    private fun takt() {
        akkuAbgleichen()
        val jetzt = android.os.SystemClock.elapsedRealtime()
        if (letzteErreichbarkeitMs == 0L || jetzt - letzteErreichbarkeitMs >= einstellungen.akkuErreichbarMinuten * 60_000L) {
            letzteErreichbarkeitMs = jetzt
            erreichbarkeitPruefen()
        }
        // Gesammelte Messwerte abholen; ausgewertet wird nach Messzeit in messwert()/messSekunde() (nicht hier).
        // Bei Verdacht/Alarm jede Sekunde; „wach halten“: alle „abholen“ Sekunden; Schlafen + Wecken: jede Sekunde,
        // solange die Uhr wach bleiben muss (sonst holen die Wecker ab)
        val eilig = Waechter.zustand == Zustand.VERDACHT || Waechter.zustand == Zustand.ALARM || Waechter.zustand == Zustand.FRAGE ||
            stilleBisNs != 0L
        val abholen = when {
            eilig -> true
            schlafModusAn -> wachNoetig()
            else -> taktZaehler++ % einstellungen.akkuAbholenSekunden.coerceIn(1, 10) == 0
        }
        if (abholen && messungAn) sensorManager.flush(rohHorcher)
        lage?.nachholen()
        if (Waechter.zustand == Zustand.ALARM) countdownTakt()
        if (Waechter.zustand == Zustand.FRAGE) frageTakt()
        hautTakt()
    }

    /** Aktive Erkenner: „Allgemein“ (tonisch-klonisch) immer, dazu die gewählten Anfallsarten mit eigenem Erkenner. */
    private fun aktiveErkenner(): List<String> =
        listOf(Anfallsarten.ALLGEMEIN) + Anfallsarten.MIT_ERKENNER.filter { it in einstellungen.anfallsarten }

    /** Verdachts-Sekunden am Stück je Erkenner. */
    private val erkennerSekunden = HashMap<String, Int>()
    /** Erkenner, die im laufenden Verdacht schon „Puls bestätigt“ gemeldet haben (nur einmal ins Protokoll). */
    private val pulsHinweis = HashSet<String>()

    /** Name eines Erkenners für Protokoll und Anzeige. */
    private fun erkennerName(id: String): String =
        if (id == Anfallsarten.ALLGEMEIN) T("Allgemein") else T(Anfallsarten.art(id)?.name ?: id)

    /** Wertet die letzten Sekunden aus – für jeden aktiven Erkenner mit seinen eigenen Werten. */
    private fun fensterPruefen() {
        if (fenster.size < 2 || fenster.last().zeitNs - fenster.first().zeitNs < 2_000_000_000L) {
            Waechter.verdachtSekunden = 0
            erkennerSekunden.clear()
            Waechter.zustand = Zustand.OK
            return
        }

        val dauer = (fenster.last().zeitNs - fenster.first().zeitNs) / 1e9f
        Waechter.fensterMittel = fenster.map { it.staerke }.average().toFloat()
        Waechter.fensterHz = rhythmusHz(
            hauptAchse(fenster.map { it.x }, fenster.map { it.y }, fenster.map { it.z }),
            dauer
        )
        val mittel = Waechter.fensterMittel
        val hz = Waechter.fensterHz

        // Nach einem Aufprall (Sturz) oder in einer Anfall-Lage gilt eine niedrigere Grenze (Prozent für alle Erkenner)
        val jetztNs = fenster.last().zeitNs
        nachSturzAktiv = nachSturz(jetztNs)
        aktivesProfil = Aktivitaeten.passendesProfil(aktuelleLage())
        val prozent = anfallProzent(jetztNs)
        val allg = einstellungen.erkenner(Anfallsarten.ALLGEMEIN)
        val grenzeAllg = allg.staerke * prozent / 100f
        aktivesProfil?.let { p ->
            if (mittel >= grenzeAllg && mittel < allg.staerke && hz in allg.hzMin..allg.hzMax && profilHinweisId != p.id) {
                profilHinweisId = p.id
                Protokoll.schreiben(this, T("In der Lage „{0}“: Zucken mit niedrigerer Grenze {1} geprüft (Stärke {2} · {3} Hz)",
                    p.name, "%.1f".format(grenzeAllg), "%.1f".format(mittel), "%.1f".format(hz)), Art.VERDACHT)
            }
        }
        if (aktivesProfil == null) profilHinweisId = 0L
        if (nachSturzAktiv && mittel >= grenzeAllg && mittel < allg.staerke && hz in allg.hzMin..allg.hzMax &&
            nachSturzHinweisNs != sturz.letzterAufprallNs) {
            nachSturzHinweisNs = sturz.letzterAufprallNs
            Protokoll.schreiben(this,
                T("Nach Aufprall {0} g: Zucken mit niedrigerer Grenze {1} geprüft (Stärke {2} · {3} Hz)",
                    "%.1f".format(sturz.letzterAufprallG), "%.1f".format(grenzeAllg), "%.1f".format(mittel), "%.1f".format(hz)),
                Art.VERDACHT)
        }

        // Jeder Erkenner prüft mit seinen Werten. Schritt-Filter je Erkenner: Uhr zählt Schritte und der Rhythmus ist
        // langsam (Gehen) → für diesen Erkenner kein Verdacht. Schnelles Zucken (über SCHRITT_HZ_MAX) zählt nie als Gehen.
        // Zuck-Regel (v88, nur „Allgemein“): schwächer als die Grenze, aber harte Einzelstöße mit Pausen und langsamer
        // Rhythmus – so sehen echte Anfälle aus. Alltag (Gehen, Tanzen, Zähneputzen) ist gleichmäßiger (Spitzigkeit < 3).
        val letzte5 = letzteSekunden.toList().takeLast(5)
        val spitz = if (letzte5.isEmpty()) 0f
            else letzte5.sumOf { it.max.toDouble() }.toFloat() / letzte5.sumOf { it.mittel.toDouble() }.toFloat().coerceAtLeast(0.1f)
        val zuckRegel = einstellungen.zuckenAn && mittel >= einstellungen.zuckStaerke * prozent / 100f &&
            hz in einstellungen.zuckHzMin..einstellungen.zuckHzMax && spitz >= einstellungen.zuckSpitz
        Waechter.schritte = schritteVor(jetztNs)
        val gehen = Waechter.schritte >= SCHRITTE_MIN && hz <= SCHRITT_HZ_MAX
        val nacht = einstellungen.istNacht()
        var schrittGefiltert = false
        val aktiv = aktiveErkenner()
        erkennerSekunden.keys.retainAll(aktiv.toSet())
        for (id in aktiv) {
            val w = einstellungen.erkenner(id)
            var v = mittel >= w.staerke * prozent / 100f && hz in w.hzMin..w.hzMax
            if (!v && id == Anfallsarten.ALLGEMEIN && zuckRegel) v = true
            if (v && w.schritte && gehen && (w.schritteNachts || !nacht)) { v = false; schrittGefiltert = true }
            erkennerSekunden[id] = if (v) (erkennerSekunden[id] ?: 0) + 1 else 0
        }
        val verdacht = erkennerSekunden.values.any { it > 0 }
        if (schrittGefiltert && !verdacht) {
            val jetzt = System.currentTimeMillis()
            if (jetzt - schritteHinweisMs > 5 * 60_000L) {
                schritteHinweisMs = jetzt
                Protokoll.schreiben(this,
                    T("Bewegung wie ein Anfall (Stärke {0} · {1} Hz), aber {2} Schritte in {3} s → Gehen, kein Verdacht",
                        "%.1f".format(mittel), "%.1f".format(hz), Waechter.schritte, SCHRITT_FENSTER_S),
                    Art.SYSTEM)
            }
        }

        // Führender Erkenner = der mit den meisten Sekunden (bei Gleichstand „Allgemein“)
        val fuehrend = aktiv.maxByOrNull { erkennerSekunden[it] ?: 0 } ?: Anfallsarten.ALLGEMEIN
        val vorher = Waechter.zustand
        Waechter.verdachtSekunden = erkennerSekunden[fuehrend] ?: 0
        Waechter.verdachtZiel = einstellungen.erkenner(fuehrend).alarmNach
        Waechter.zustand = if (verdacht) Zustand.VERDACHT else Zustand.OK
        if (!verdacht) tischPruefen(mittel) else tischSekunden = 0
        if (verdacht) Waechter.erkenner = if (aktiv.size > 1) erkennerName(fuehrend) else ""

        // Verdacht beginnt → neue Gruppe im Protokoll, Bildschirm automatisch öffnen
        if (vorher == Zustand.OK && Waechter.zustand == Zustand.VERDACHT) {
            verlauf.clear()
            lernenHinweisGruppe = false
            pulsHinweis.clear()
            verlangsamtGemeldet = false
            stilleBisNs = 0L
            Protokoll.gruppeStarten()
            puls.starten()
            val welche = aktiv.filter { (erkennerSekunden[it] ?: 0) > 0 }
            // Plötzlicher Beginn? (Ø-Stärke der 10 s vor dem Fenster weit unter der Grenze) – nur zur Information
            val davor = letzteSekunden.toList().dropLast(5).takeLast(10).map { it.fensterMittel }
            beginnPloetzlich = if (davor.size >= 5) davor.average() < grenzeAllg * PLOETZLICH_ANTEIL else null
            Protokoll.schreiben(
                this, T("Verdacht: Stärke {0} · {1} Hz", "%.1f".format(mittel), "%.1f".format(hz)) +
                    (if (zuckRegel) " · " + T("harte Stöße (Spitzigkeit {0})", "%.1f".format(spitz)) else "") +
                    (if (aktiv.size > 1) " · " + welche.joinToString(", ") { erkennerName(it) } else "") +
                    when (beginnPloetzlich) { true -> " · " + T("plötzlicher Beginn"); false -> " · " + T("langsamer Aufbau"); null -> "" } +
                    (if (bildschirmAn()) "" else " " + T("(Bildschirm war aus)")) + verspaetungText(),
                Art.VERDACHT
            )
            verdachtAnzeigen()
        }
        if (Waechter.zustand == Zustand.VERDACHT) {
            verlauf.add(Triple(sekundeWandMs, mittel, hz))
        }
        // Verdacht vorbei, ohne Alarm → mit Messwerten abschließen
        if (vorher == Zustand.VERDACHT && Waechter.zustand == Zustand.OK) {
            benachrichtigungen().cancel(ID_VERDACHT)
            Protokoll.schreiben(this, T("Verdacht beendet nach {0} s – kein Alarm", verlauf.size), Art.VERDACHT, messwerte())
            puls.beenden(T("Verdacht"))
            Waechter.erkenner = ""
            // Lange genug für einen Alarm, aber vom Lernen zurückgehalten → kommt danach Stille (wie nach einem Anfall)?
            val minAlarm = aktiv.minOf { einstellungen.erkenner(it).alarmNach }
            if (einstellungen.stilleDanach && verlauf.size >= minAlarm) {
                stilleBisNs = jetztNs + STILLE_BEOBACHTEN_S * 1_000_000_000L
                stilleSek = 0
                stilleVerdachtS = verlauf.size
                Protokoll.schreiben(this, T("Achte {0} s darauf, ob danach Stille folgt", STILLE_BEOBACHTEN_S), Art.VERDACHT)
            }
            Protokoll.gruppeBeenden()
        }
        if (Waechter.zustand == Zustand.OK && stilleBisNs != 0L) stillePruefen(jetztNs, mittel)

        // Alarm, sobald ein Erkenner seine „Alarm nach“-Sekunden erreicht und nicht vom Lernen zurückgehalten wird.
        // Lernen: ähnelt die Bewegung klar einer benannten Alltags-Aktivität → (noch) kein Alarm. Sicherheit:
        // sehr stark (ab 2 × Grenze), lange (ab „Immer Alarm nach“), Puls erhöht (wenn „Puls bestätigt“) → immer Alarm.
        var zurueckgehalten: Aktivitaeten.Bewertung? = null
        for (id in aktiv) {
            val sek = erkennerSekunden[id] ?: 0
            val w = einstellungen.erkenner(id)
            if (sek < w.alarmNach) continue
            val pulsBestaetigt = w.puls && puls.erhoeht()
            val langsamer = verlangsamt()
            if (langsamer && w.lernen && !verlangsamtGemeldet) {
                verlangsamtGemeldet = true
                Protokoll.schreiben(this, T("Rhythmus wird langsamer ({0} → {1} Hz) – wie bei einem Anfall, Lernen hält nicht zurück",
                    "%.1f".format(langsamVon), "%.1f".format(langsamBis)), Art.VERDACHT)
            }
            if (pulsBestaetigt && w.lernen && id !in pulsHinweis) {
                pulsHinweis += id
                Protokoll.schreiben(this, T("❤ Puls {0} bpm erhöht (Ruhepuls {1}) – bestätigt den Verdacht, Lernen hält nicht zurück",
                    Waechter.puls, if (puls.ruhePuls > 0) "${puls.ruhePuls}" else "?"), Art.VERDACHT)
            }
            val bewertung = if (w.lernen && !pulsBestaetigt && !langsamer && !nachSturzAktiv && aktivesProfil == null &&
                mittel < w.staerke * NIE_UNTERDRUECKEN_FAKTOR && sek < einstellungen.immerAlarmNachSekunden)
                aktuelleMerkmale()?.let { m ->
                    // Unregelmäßige Stöße wie beim Anfall → Lernen hält nie zurück (lieber Alarm als schweigen)
                    if (!m.unregel.isNaN() && m.unregel * 100f >= einstellungen.lernUnregel) {
                        if ("u$id" !in pulsHinweis) {
                            pulsHinweis += "u$id"
                            Protokoll.schreiben(this, T("Unregelmäßige Bewegung ({0}) wie bei einem Anfall – Lernen hält nicht zurück",
                                "%.2f".format(m.unregel)), Art.VERDACHT)
                        }
                        null
                    } else Aktivitaeten.bewerten(this, m, einstellungen.lernenMinBeispiele)
                } else null
            if (bewertung == null) {
                alarmErkenner = id
                alarmStarten()
                return
            }
            zurueckgehalten = bewertung
        }
        if (zurueckgehalten != null && !lernenHinweisGruppe) {
            lernenHinweisGruppe = true
            Protokoll.schreiben(this,
                T("Ähnelt „{0}“ ({1} von {2} ähnlichsten Beispielen) – noch kein Alarm; hält es {3} s an, dann doch",
                    T(zurueckgehalten.name), zurueckgehalten.treffer, zurueckgehalten.von, einstellungen.immerAlarmNachSekunden),
                Art.VERDACHT)
        }
    }

    // ---------- Bewegungs-Merkmale: Verlangsamung, Beginn, Stille danach ----------

    private var verlangsamtGemeldet = false
    private var beginnPloetzlich: Boolean? = null
    private var langsamVon = 0f
    private var langsamBis = 0f

    /**
     * Wird der Rhythmus im laufenden Verdacht langsamer? Echte klonische Zuckungen werden langsamer (die Pausen länger),
     * Tanzen und Klatschen bleiben im Takt. Ausgleichsgerade über die letzten (bis zu 30) Sekunden, mindestens 8.
     */
    private fun verlangsamt(): Boolean {
        val hz = verlauf.takeLast(30).map { it.third }.filter { it > 0f }
        if (hz.size < 8) return false
        val n = hz.size
        val xm = (n - 1) / 2f
        val ym = hz.average().toFloat()
        var zaehler = 0f; var nenner = 0f
        for (i in 0 until n) { zaehler += (i - xm) * (hz[i] - ym); nenner += (i - xm) * (i - xm) }
        val steigung = if (nenner > 0f) zaehler / nenner else 0f
        val drittel = maxOf(2, n / 3)
        langsamVon = hz.take(drittel).average().toFloat()
        langsamBis = hz.takeLast(drittel).average().toFloat()
        return steigung <= VERLANGSAMUNG_HZ_PRO_S && langsamVon - langsamBis >= VERLANGSAMUNG_HZ
    }

    /** Stille-Beobachtung nach einem zurückgehaltenen Verdacht: bis dahin (Messzeit ns), 0 = aus. */
    private var stilleBisNs = 0L
    private var stilleSek = 0
    private var stilleVerdachtS = 0

    /** Nach dem zurückgehaltenen Verdacht: bleibt der Arm „Stille danach“ Sekunden still → Ansprech-Test. */
    private fun stillePruefen(jetztNs: Long, mittel: Float) {
        if (jetztNs > stilleBisNs) { stilleBisNs = 0L; return }
        when {
            mittel >= WIEDER_BEWEGT -> { stilleBisNs = 0L; return }      // bewegt sich wieder normal → war wohl Alltag
            mittel < STILLE_GRENZE -> stilleSek++
            else -> stilleSek = 0
        }
        if (stilleSek >= einstellungen.stilleSekunden) {
            stilleBisNs = 0L
            Protokoll.gruppeStarten()
            val text = T("{0} s Zucken, danach {1} s Stille", stilleVerdachtS, stilleSek)
            Protokoll.schreiben(this, T("Stille nach dem Verdacht: {0}", text), Art.VERDACHT)
            ansprechTest(text) { alarmStarten(anlass = text) }
        }
    }

    // ---------- Ansprech-Test „Alles ok?“ ----------

    private var frageRest = 0
    private var frageDanach: (() -> Unit)? = null

    /**
     * Vor Alarmen ohne eindeutige Bewegung (Puls-Alarm, Stille danach): erst sanft vibrieren und „Alles ok?“ fragen.
     * Wer reagieren kann, tippt – sonst wird nach „Ansprech-Test“ Sekunden stärker vibriert und der Countdown startet.
     */
    private fun ansprechTest(anlass: String, danach: () -> Unit) {
        if (!einstellungen.ansprechTest) { danach(); return }
        frageDanach = danach
        frageRest = einstellungen.ansprechSekunden.coerceIn(5, 60)
        Waechter.countdown = frageRest
        Waechter.grund = "ANFALL"
        Waechter.zustand = Zustand.FRAGE
        Protokoll.schreiben(this, T("Ansprech-Test „Alles ok?“: {0} s zum Antippen ({1})", frageRest, anlass), Art.VERDACHT)
        val n = Notification.Builder(this, KANAL_VERDACHT)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(T("Alles ok?"))
            .setContentText(T("Bitte antippen"))
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(appOeffnen())
            .setFullScreenIntent(appOeffnen(), true)
            .addAction(Notification.Action.Builder(null, T("Alles ok"),
                PendingIntent.getService(this, 3, Intent(this, UeberwachungsDienst::class.java).setAction(AKTION_GUT),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
            .setAutoCancel(true)
            .build()
        benachrichtigungen().notify(ID_VERDACHT, n)
        bildschirmOeffnen()
        sanftVibrieren()
    }

    private fun frageTakt() {
        frageRest--
        Waechter.countdown = frageRest
        // erste Hälfte sanft alle 3 s, zweite Hälfte kräftig alle 2 s
        if (frageRest > einstellungen.ansprechSekunden / 2) { if (frageRest % 3 == 0) sanftVibrieren() }
        else if (frageRest % 2 == 0) vibrieren()
        if (frageRest <= 0) {
            benachrichtigungen().cancel(ID_VERDACHT)
            Protokoll.schreiben(this, T("Ansprech-Test: keine Antwort → Countdown"), Art.VERDACHT)
            val f = frageDanach
            frageDanach = null
            Waechter.zustand = Zustand.OK
            f?.invoke()
        }
    }

    @Suppress("DEPRECATION")
    private fun sanftVibrieren() {
        val vibrator = getSystemService(VIBRATOR_SERVICE) as? Vibrator ?: return
        vibrator.vibrate(VibrationEffect.createOneShot(250, 80))
    }

    /** Erkenner, der den laufenden Bewegungs-Alarm ausgelöst hat (für Messwerte und Alarmtext). */
    private var alarmErkenner = Anfallsarten.ALLGEMEIN

    /**
     * Puls-Alarm (fokal mit Bewusstseinsstörung): Puls plötzlich deutlich über dem Ruhepuls, kaum Bewegung,
     * keine Schritte davor. Der Countdown ist der Ansprech-Test – wer reagiert, drückt „Mir geht's gut“.
     */
    private fun pulsAlarm(bpm: Int, ruhe: Int, sekunden: Int) {
        if (Waechter.zustand != Zustand.OK || Waechter.kalibrierungLaeuft) return
        Protokoll.gruppeStarten()
        Protokoll.schreiben(this,
            T("❤ Puls-Verdacht: {0} bpm (Ruhepuls {1}) seit {2} s, kaum Bewegung, keine Schritte", bpm, ruhe, sekunden),
            Art.VERDACHT)
        Waechter.erkenner = T(Anfallsarten.art(Anfallsarten.PULS_ART)?.name ?: "")
        val text = "❤ " + T("Puls {0} bpm, Ruhepuls {1}", bpm, ruhe)
        ansprechTest(text) { alarmStarten(anlass = text) }
    }

    /** Alle Messwerte des aktuellen Verdachts als JSON (für die Detailansicht im Verlauf). */
    private fun messwerte(): String {
        val start = verlauf.firstOrNull()?.first ?: System.currentTimeMillis()
        return JSONObject()
            .put("staerke", Waechter.fensterMittel.toDouble())
            .put("hz", Waechter.fensterHz.toDouble())
            .put("sekunden", verlauf.size)
            .put("maxStaerke", (verlauf.maxOfOrNull { it.second } ?: 0f).toDouble())
            .put("schwelle", einstellungen.erkenner(alarmErkenner).staerke.toDouble())
            .put("hzMin", einstellungen.erkenner(alarmErkenner).hzMin.toDouble())
            .put("hzMax", einstellungen.erkenner(alarmErkenner).hzMax.toDouble())
            .put("alarmNach", einstellungen.erkenner(alarmErkenner).alarmNach)
            .put("erkenner", alarmErkenner)
            .put("puls", Waechter.puls)
            .put("ruhePuls", Waechter.ruhePuls)
            .put("verlangsamt", verlangsamtGemeldet)
            .put("beginn", when (beginnPloetzlich) { true -> "ploetzlich"; false -> "aufbau"; null -> "" })
            .put("countdown", einstellungen.countdownSekunden)
            .put("verlauf", JSONArray().apply {
                for ((t, s, hz) in verlauf) put(JSONArray().put((t - start) / 1000).put(s.toDouble()).put(hz.toDouble()))
            })
            .toString()
    }

    // ---------- Alarm ----------

    /**
     * @param sturzWerte gesetzt = Alarm wegen Sturz, sonst wegen Anfall (Schütteln).
     * @param anlass gesetzt = Alarm ohne eindeutige Bewegung (Puls-Alarm, Stille danach) – steht im Alarmtext.
     */
    private fun alarmStarten(sturzWerte: JSONObject? = null, anlass: String? = null) {
        Log.w("EpiEye", "ALARM: Ø %.1f | %.1f Hz | %d s | Sturz: %s".format(
            Waechter.fensterMittel, Waechter.fensterHz, Waechter.verdachtSekunden, sturzWerte != null))
        Waechter.grund = if (sturzWerte != null) "STURZ" else "ANFALL"
        Waechter.alarmMerkmale = aktuelleMerkmale()
        zuckenSekunden = 0
        zuckenGemeldet = false
        puls.starten()
        Waechter.protokoll.clear()
        Protokoll.schreiben(
            this,
            if (sturzWerte != null)
                T("STURZ – Countdown {0} s (Aufprall {1} g)", einstellungen.countdownSekunden,
                    "%.1f".format(sturzWerte.optDouble("aufprall")))
            else if (anlass != null)
                T("ALARM – Countdown {0} s ({1})", einstellungen.countdownSekunden, anlass)
            else
                T("ALARM – Countdown {0} s (Stärke {1} · {2} Hz)", einstellungen.countdownSekunden,
                    "%.1f".format(Waechter.fensterMittel), "%.1f".format(Waechter.fensterHz)) +
                    (if (nachSturzAktiv) " · " + T("nach Aufprall {0} g", "%.1f".format(sturz.letzterAufprallG)) else "") +
                    (aktivesProfil?.let { " · " + T("Lage „{0}“", it.name) } ?: "") +
                    (if (Waechter.erkenner.isNotEmpty()) " · " + Waechter.erkenner else "") +
                    (if (Waechter.puls > 0) " · ❤ ${Waechter.puls}" else ""),
            Art.ALARM,
            sturzWerte?.toString() ?: messwerte(),
            code = if (sturzWerte != null) Code.STURZ else ""
        )
        Waechter.countdown = einstellungen.countdownSekunden
        Waechter.zustand = Zustand.ALARM
        benachrichtigungen().cancel(ID_VERDACHT)

        // Standort schon jetzt anfordern, damit er beim Auslösen da ist
        notruf.standortAnfordern()
        alarmBenachrichtigung(
            if (sturzWerte != null) T("STURZ ERKANNT?") else T("ANFALL ERKANNT?"),
            T("Hilfe wird in {0} s gerufen", Waechter.countdown)
        )
        bildschirmOeffnen()
        vibrieren()
        Klang.spielen(this, einstellungen.countdownKlang, 900)
    }

    private fun countdownTakt() {
        Waechter.countdown--
        if (Waechter.countdown % 2 == 0) { vibrieren(); Klang.spielen(this, einstellungen.countdownKlang, 900) }

        if (Waechter.countdown <= 0) {
            Waechter.zustand = Zustand.HILFE
            Protokoll.schreiben(this, T("Notruf ausgelöst"), Art.NOTRUF, code = Code.NOTRUF)
            alarmBenachrichtigung(T("Hilfe wird gerufen"), T("SMS und Anrufe an deine Notfallkontakte"))
            notruf.ausloesen()
        }
    }

    /** "Mir geht's gut" – im Countdown (nichts wird verschickt) oder danach (Entwarnung). */
    private fun mirGehtsGut() {
        if (Waechter.zustand == Zustand.FRAGE) {
            Protokoll.schreiben(this, T("„Alles ok“ angetippt – kein Alarm"), Art.ENTWARNUNG, code = Code.ABGEBROCHEN)
            frageDanach = null
            benachrichtigungen().cancel(ID_VERDACHT)
            Waechter.erkenner = ""
            Waechter.zustand = Zustand.OK
            Protokoll.gruppeBeenden()
            return
        }
        when (Waechter.zustand) {
            Zustand.HILFE -> {
                Protokoll.schreiben(this, T("„Mir geht's gut“ – Entwarnung"), Art.ENTWARNUNG, code = Code.ENTWARNUNG)
                notruf.entwarnung()
            }
            Zustand.ALARM -> {
                Protokoll.schreiben(this, T("„Mir geht's gut“ – Alarm im Countdown abgebrochen"), Art.ENTWARNUNG, code = Code.ABGEBROCHEN)
                notruf.abbrechen()
                // Fehlalarm → erst einmal „unbenannt“ merken; auf der Uhr (oder später am Handy) „Was war es?“
                Waechter.alarmMerkmale?.let { m ->
                    Waechter.benennenId = Aktivitaeten.hinzufuegen(this, Aktivitaeten.UNBENANNT, AktArt.ALLTAG, 'F', m)
                }
            }
            else -> return
        }
        puls.beenden(if (Waechter.grund == "STURZ") T("Sturz-Alarm") else T("Alarm"))
        alarmTonStoppen()
        benachrichtigungen().cancel(ID_ALARM)
        fenster.clear()
        Waechter.verdachtSekunden = 0
        Waechter.erkenner = ""
        alarmErkenner = Anfallsarten.ALLGEMEIN
        Waechter.zustand = Zustand.OK
        // Gruppe noch 10 Minuten offen lassen: verspätete SMS-Zustellungen gehören noch dazu
        Protokoll.gruppeBeenden(10 * 60 * 1000L)
        Log.i("EpiEye", "Mir geht's gut – Überwachung läuft weiter")
    }

    // ---------- Alarmton, wenn niemand erreicht wurde ----------

    private var tonGeber: ToneGenerator? = null
    private var lautstaerkeVorher = -1

    /** Alle 1,5 s: Signalton + Vibration – bis „Mir geht's gut“ gedrückt wird. */
    private val tonTakt = object : Runnable {
        override fun run() {
            tonGeber?.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 1200)
            vibrieren()
            handler.postDelayed(this, 1500)
        }
    }

    /**
     * Keine SMS ging raus und niemand hat abgenommen → Hilfe vor Ort holen:
     * lauter Ton (Alarm-Lautstärke auf Maximum) + Vibration, Bildschirm mit „Mir geht's gut“.
     * Der Ton braucht keine Klangdatei und funktioniert deshalb auch vor der ersten PIN-Eingabe.
     */
    private fun alarmTonStarten() {
        if (!einstellungen.alarmTon || tonGeber != null) return
        val audio = getSystemService(AudioManager::class.java)
        try {
            lautstaerkeVorher = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        } catch (e: Exception) {
            Log.w("EpiEye", "Alarm-Lautstärke konnte nicht gesetzt werden", e)
        }
        tonGeber = try {
            ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME)
        } catch (e: Exception) {
            Protokoll.schreiben(this, T("Alarmton nicht verfügbar – nur Vibration"), Art.SYSTEM)
            null
        }
        alarmBenachrichtigung(T("Niemand erreicht"), T("Alarmton – „Mir geht's gut“ beendet ihn"))
        bildschirmOeffnen()
        handler.removeCallbacks(tonTakt)
        handler.post(tonTakt)
    }

    private fun alarmTonStoppen() {
        handler.removeCallbacks(tonTakt)
        tonGeber?.release()
        tonGeber = null
        if (lautstaerkeVorher >= 0) {
            try {
                getSystemService(AudioManager::class.java)
                    .setStreamVolume(AudioManager.STREAM_ALARM, lautstaerkeVorher, 0)
            } catch (_: Exception) {
            }
            lautstaerkeVorher = -1
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrieren() {
        val vibrator = getSystemService(VIBRATOR_SERVICE) as? Vibrator ?: return
        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 200, 600), -1))
    }

    private fun bildschirmAn(): Boolean = (getSystemService(POWER_SERVICE) as PowerManager).isInteractive

    /**
     * Schaltet den Bildschirm ein – auch wenn er aus ist oder nur das Zifferblatt zeigt.
     * Die Vollbild-Benachrichtigung allein reicht auf der Uhr bei ausgeschaltetem Display nicht immer.
     */
    @Suppress("DEPRECATION")
    private fun bildschirmWecken() {
        try {
            (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "EpiEye:Bildschirm"
            ).acquire(10_000L)      // 10 s hell, danach übernimmt die App (Bildschirm bleibt bei Verdacht/Alarm an)
        } catch (e: Exception) {
            Log.w("EpiEye", "Bildschirm konnte nicht geweckt werden", e)
        }
    }

    /** Schreibt beim Start Hinweise ins Protokoll, falls etwas das automatische Öffnen verhindern könnte. */
    private fun hinweiseProtokollieren() {
        if (Build.VERSION.SDK_INT >= 34 && !benachrichtigungen().canUseFullScreenIntent()) {
            Protokoll.schreiben(this, T("Hinweis: Erlaubnis „Vollbild-Benachrichtigungen“ fehlt – Bildschirm öffnet sich evtl. nicht"), Art.SYSTEM)
        }
        if (!(getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)) {
            Protokoll.schreiben(this, T("Hinweis: Tiefschlaf-Ausnahme fehlt – bei stillem Arm (Sturz) kann der Alarm bis ~1 min später kommen"), Art.SYSTEM)
        }
        if ((getSystemService(POWER_SERVICE) as PowerManager).isPowerSaveMode) {
            Protokoll.schreiben(this, T("Hinweis: Energiesparmodus der Uhr ist an – Überwachung und Notruf können eingeschränkt sein"), Art.SYSTEM)
        }
        if (!benachrichtigungen().areNotificationsEnabled()) {
            Protokoll.schreiben(this, T("Hinweis: Benachrichtigungen für EpiEye sind ausgeschaltet"), Art.SYSTEM)
        }
    }

    /** Versucht, den Alarm-Bildschirm direkt zu öffnen (klappt nicht immer aus dem Hintergrund). */
    private fun bildschirmOeffnen() {
        bildschirmWecken()
        try {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        } catch (e: Exception) {
            Log.w("EpiEye", "Bildschirm konnte nicht direkt geöffnet werden", e)
            Protokoll.schreiben(this, T("Diagnose: Bildschirm öffnen fehlgeschlagen – {0}: {1}", e.javaClass.simpleName, e.message), Art.SYSTEM)
        }
    }

    // ---------- Benachrichtigungen ----------

    private fun benachrichtigungen() = getSystemService(NotificationManager::class.java)

    private fun kanaeleAnlegen() {
        benachrichtigungen().createNotificationChannel(
            NotificationChannel(KANAL_LAUFEND, T("Überwachung"), NotificationManager.IMPORTANCE_LOW)
        )
        benachrichtigungen().createNotificationChannel(
            NotificationChannel(KANAL_ALARM, T("Anfall-Alarm"), NotificationManager.IMPORTANCE_HIGH)
        )
        // Verdacht: Bildschirm öffnen, aber ohne Ton (die Uhr vibriert erst beim Alarm)
        benachrichtigungen().createNotificationChannel(
            NotificationChannel(KANAL_VERDACHT, T("Verdacht"), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
            }
        )
    }

    /** Verdacht beginnt → EpiEye-Bildschirm automatisch öffnen. */
    private fun verdachtAnzeigen() {
        val n = Notification.Builder(this, KANAL_VERDACHT)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(T("Verdacht auf Anfall"))
            .setContentText(T("EpiEye prüft …"))
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(appOeffnen())
            .setFullScreenIntent(appOeffnen(), true)
            .setAutoCancel(true)
            .build()
        benachrichtigungen().notify(ID_VERDACHT, n)
        bildschirmOeffnen()
    }

    private fun appOeffnen(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    // ---------- Wächter: läuft die Überwachung noch? ----------

    private fun waechterIntent(): android.app.PendingIntent = android.app.PendingIntent.getBroadcast(
        this, 77, Intent(this, NeustartEmpfaenger::class.java).setAction(AKTION_PRUEFEN),
        android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** Alle 15 Minuten nachsehen (auch wenn Android den Dienst beendet hat) – erneuert sich selbst. */
    private fun waechterPlanen() {
        val am = getSystemService(android.app.AlarmManager::class.java) ?: return
        val zeit = System.currentTimeMillis() + WAECHTER_MINUTEN * 60_000L
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
                am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, zeit, waechterIntent())
            else am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, zeit, waechterIntent())
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, zeit, waechterIntent())
        }
    }

    // ---------- Erreichbarkeit: Handy oder Mobilfunk? ----------

    /** Ist ein Notruf überhaupt möglich? Weder Handy noch eigenes Netz → Warnung (Uhr, Benachrichtigung, Protokoll). */
    @SuppressLint("MissingPermission")
    private fun erreichbarkeitPruefen() {
        val netz = try {
            getSystemService(android.telephony.TelephonyManager::class.java)?.serviceState?.state ==
                android.telephony.ServiceState.STATE_IN_SERVICE
        } catch (_: Exception) { false }
        if (netz) { erreichbarkeitSetzen(true); return }
        try {
            com.google.android.gms.wearable.Wearable.getCapabilityClient(this)
                .getCapability(Pfade.FAEHIGKEIT_HANDY, com.google.android.gms.wearable.CapabilityClient.FILTER_REACHABLE)
                .addOnSuccessListener { erreichbarkeitSetzen(it.nodes.isNotEmpty()) }
                .addOnFailureListener { erreichbarkeitSetzen(false) }
        } catch (_: Exception) {
            erreichbarkeitSetzen(false)
        }
    }

    private fun erreichbarkeitSetzen(ok: Boolean) {
        if (!Waechter.laeuft) return
        Waechter.netzWarnung = if (ok) "" else T("Weder Handy noch Mobilfunk – Notruf nur als Alarmton")
        if (ok == !warNichtErreichbar) return       // keine Änderung
        warNichtErreichbar = !ok
        Protokoll.schreiben(
            this,
            if (ok) T("✓ Notruf wieder möglich (Handy oder Mobilfunk erreichbar)")
            else T("⚠ Weder Handy noch Mobilfunk erreichbar – ein Notruf käme nur als Alarmton auf der Uhr"),
            Art.SYSTEM
        )
        if (Waechter.zustand == Zustand.OK || Waechter.zustand == Zustand.VERDACHT) vordergrundStarten()
    }

    // ---------- Getragen? Lädt? → Überwachung pausieren ----------

    /** Sensor „nicht am Körper“ (Wear OS); null = nicht vorhanden → nur Laden wird erkannt. */
    private var tragenSensor: Sensor? = null
    /** Wird die Uhr getragen? Ohne Sensor oder vor dem ersten Wert: ja (lieber überwachen). */
    private var getragen = true
    private var abgenommenSeitMs = 0L
    private var laedt = false
    private var tragenLaeuft = false

    private val tragenHorcher = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val an = e.values[0] >= 0.5f      // 1 = am Körper, 0 = abgenommen
            handler.post { getragenGeaendert(an) }
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    private val ladeEmpfaenger = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { handler.post { ladenPruefen(); akkuAbgleichen() } }
    }

    private fun tragenStarten() {
        if (tragenLaeuft) return
        tragenLaeuft = true
        tragenSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT, true)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT)
        tragenSensor?.let { sensorManager.registerListener(tragenHorcher, it, SensorManager.SENSOR_DELAY_NORMAL) }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(ladeEmpfaenger, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(ladeEmpfaenger, filter)
        ladenPruefen()
        Protokoll.schreiben(this,
            T("Tragen-Erkennung: {0} · Laden: ja", tragenSensor?.let { T("Sensor „{0}“", it.name) } ?: T("kein Sensor – nur Laden")),
            Art.SYSTEM)
    }

    private fun tragenStoppen() {
        if (!tragenLaeuft) return
        tragenLaeuft = false
        sensorManager.unregisterListener(tragenHorcher)
        if (hautLaeuft) { sensorManager.unregisterListener(hautHorcher); hautLaeuft = false }
        keinPuls = false
        bewegungsWeckerAbgleichen()
        try { unregisterReceiver(ladeEmpfaenger) } catch (_: Exception) {}
        erinnernAbbrechen()
        getragen = true; abgenommenSeitMs = 0L; laedt = false
        Waechter.pausiert = ""
        einstellungen.pausiertCode = ""
    }

    private fun getragenGeaendert(an: Boolean) {
        if (an == getragen) return
        getragen = an
        // Schon pausiert (z. B. „kein Puls“) und jetzt „abgenommen“ → ohne Wartezeit pausiert bleiben
        abgenommenSeitMs = if (an) 0L
            else android.os.SystemClock.elapsedRealtime() - (if (Waechter.pausiert.isNotEmpty()) ABGENOMMEN_PAUSE_MS else 0L)
        // „Getragen“ während einer Pause: Der Sensor meldet das auch, wenn die Uhr flach auf dem Tisch liegt (die Fläche
        // spiegelt sein Licht). Deshalb erst weiter überwachen, wenn der Pulssensor wirklich Haut findet.
        if (an && Waechter.pausiert.isNotEmpty() && !laedt && einstellungen.pauseAbgenommen) {
            keinPuls = true
            hautPruefen(T("Tragen-Sensor meldet „getragen“"))
        }
        if (!an) keinPuls = false
        akkuAbgleichen()
    }

    // ---------- Hautkontakt per Puls prüfen ----------

    /** Tragen-Sensor sagt „getragen“, aber der Pulssensor fand keine Haut → als nicht getragen behandeln. */
    private var keinPuls = false
    private var hautLaeuft = false
    private var hautBisMs = 0L
    private var hautAnlass = ""
    private var letzteHautPruefungMs = 0L
    /** Messsekunden am Stück, in denen die Uhr still lag wie auf dem Tisch. */
    private var tischSekunden = 0
    private var bewegungsWeckerAn = false

    private val hautHorcher = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val bpm = e.values[0].toInt()
            if (bpm in 30..250 && e.accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_LOW) handler.post { hautErgebnis(true, bpm) }
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    /** Bewegt sich die pausierte Uhr (hochgenommen, gedreht)? → erneut prüfen, ob sie jetzt getragen wird. */
    private val bewegungsWecker = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            handler.post { if (keinPuls && !hautLaeuft) hautPruefen(T("Uhr bewegt")) }
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    /** Pulssensor bis zu [HAUT_PRUEFEN_S] s einschalten: ein gültiger Wert = Haut = getragen. */
    private fun hautPruefen(anlass: String) {
        if (hautLaeuft) return
        val hr = sensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        if (hr == null || !puls.erlaubt()) { hautErgebnis(true, 0); return }     // nicht prüfbar → lieber überwachen
        hautLaeuft = true
        hautAnlass = anlass
        hautBisMs = android.os.SystemClock.elapsedRealtime() + HAUT_PRUEFEN_S * 1000L
        letzteHautPruefungMs = android.os.SystemClock.elapsedRealtime()
        try { sensorManager.registerListener(hautHorcher, hr, SensorManager.SENSOR_DELAY_NORMAL) } catch (_: SecurityException) {}
        akkuAbgleichen()      // wach bleiben, bis das Ergebnis da ist
    }

    /** Fehlversuche bei der Stille-Prüfung während der Überwachung – erst beim zweiten wird pausiert. */
    private var hautFehlversuche = 0

    private fun hautErgebnis(haut: Boolean, bpm: Int) {
        if (hautLaeuft) { sensorManager.unregisterListener(hautHorcher); hautLaeuft = false }
        // Während der Überwachung (Uhr lag nur still): ein fehlender Puls kann am Sensor liegen (locker, verschwitzt)
        // → erst nach dem zweiten Fehlversuch hintereinander pausieren; der zweite kommt nach 30 s weiterer Stille.
        if (!haut && Waechter.pausiert.isEmpty() && !keinPuls && hautFehlversuche == 0) {
            hautFehlversuche = 1
            tischSekunden = TISCH_SEKUNDEN - 30
            Protokoll.schreiben(this, T("Kein Puls in {0} s – prüfe gleich noch einmal ({1})", HAUT_PRUEFEN_S, hautAnlass), Art.SYSTEM)
            akkuAbgleichen()
            return
        }
        hautFehlversuche = 0
        val vorher = keinPuls
        keinPuls = !haut
        if (haut) tischSekunden = 0
        if (!haut || vorher) Protokoll.schreiben(this,
            if (haut) T("Hautkontakt: Puls {0} bpm – Uhr wird getragen ({1})", bpm, hautAnlass)
            else T("Kein Puls in {0} s – Uhr liegt wohl auf dem Tisch ({1})", HAUT_PRUEFEN_S, hautAnlass),
            Art.SYSTEM)
        bewegungsWeckerAbgleichen()
        akkuAbgleichen()
    }

    /** Läuft eine Prüfung zu lange ohne gültigen Wert → kein Hautkontakt. Jede Sekunde aus takt(). */
    private fun hautTakt() {
        if (hautLaeuft && android.os.SystemClock.elapsedRealtime() >= hautBisMs) hautErgebnis(false, 0)
    }

    /** Pausiert wegen „kein Puls“: Bewegungs-Wecker an, damit Hochnehmen/Anlegen eine neue Prüfung auslöst. */
    private fun bewegungsWeckerAbgleichen() {
        val soll = keinPuls && tragenLaeuft
        if (soll == bewegungsWeckerAn) return
        if (soll) {
            sensorManager.getSensorList(Sensor.TYPE_ALL)
                .filter { it.isWakeUpSensor && it.stringType.substringAfterLast('.') in setOf("device_orientation", "wrist_tilt_gesture") }
                .distinctBy { it.stringType }
                .forEach { sensorManager.registerListener(bewegungsWecker, it, SensorManager.SENSOR_DELAY_NORMAL) }
        } else sensorManager.unregisterListener(bewegungsWecker)
        bewegungsWeckerAn = soll
    }

    /**
     * Je Messsekunde: Liegt die Uhr [TISCH_SEKUNDEN] s so still wie auf einem Tisch, obwohl der Tragen-Sensor
     * „getragen“ sagt (flach hingelegt), wird per Puls geprüft – höchstens alle [HAUT_ABSTAND_MIN] Minuten.
     */
    private fun tischPruefen(mittel: Float) {
        if (!einstellungen.pauseAbgenommen || laedt || hautLaeuft || keinPuls) return
        tischSekunden = if (mittel < TISCH_STILL) tischSekunden + 1 else { hautFehlversuche = 0; 0 }
        val jetzt = android.os.SystemClock.elapsedRealtime()
        if (tischSekunden >= TISCH_SEKUNDEN && (hautFehlversuche > 0 || jetzt - letzteHautPruefungMs >= HAUT_ABSTAND_MIN * 60_000L)) {
            tischSekunden = 0
            hautPruefen(T("{0} s völlig still", TISCH_SEKUNDEN))
        }
    }

    /** Hängt die Uhr am Ladegerät? (Ladestand-Nachricht; auch bei vollem Akku noch „angesteckt“) */
    private fun ladenPruefen() {
        val st = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        laedt = (st?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }

    /**
     * Pause an/aus: beim Laden sofort, abgenommen nach 30 s. Nie während Verdacht, Ansprech-Test oder Alarm –
     * erst wenn wieder alles ruhig ist. Pause = keine Messung, kein Puls (grüne Lichter aus), kein Wecker.
     */
    private fun pauseAbgleichen() {
        val e = einstellungen
        val jetzt = android.os.SystemClock.elapsedRealtime()
        val soll = when {
            Waechter.zustand != Zustand.OK || Waechter.kalibrierungLaeuft -> ""
            laedt && e.pauseLaden -> T("Uhr lädt")
            !getragen && e.pauseAbgenommen && jetzt - abgenommenSeitMs >= ABGENOMMEN_PAUSE_MS -> T("Uhr nicht getragen")
            keinPuls && e.pauseAbgenommen -> T("Uhr nicht getragen (kein Puls)")
            else -> ""
        }
        einstellungen.pausiertCode = when (soll) {
            "" -> ""
            T("Uhr lädt") -> "laden"
            T("Uhr nicht getragen (kein Puls)") -> "keinpuls"
            else -> "abgenommen"
        }
        if (soll == Waechter.pausiert) return
        // Läuft gerade etwas, eine bestehende Pause nicht wegen des Zustands beenden (kann nicht vorkommen: pausiert = keine Messung)
        Waechter.pausiert = soll
        if (soll.isNotEmpty()) {
            Protokoll.schreiben(this, T("⏸ Überwachung pausiert: {0}", soll), Art.UEBERWACHUNG)
            if (!laedt && e.erinnernMinuten > 0) erinnernPlanen(e.erinnernMinuten) else erinnernAbbrechen()
        } else {
            Protokoll.schreiben(this,
                T("▶ Überwachung fortgesetzt: {0}", if (laedt) T("Uhr lädt nicht mehr") else T("Uhr wird wieder getragen")),
                Art.UEBERWACHUNG)
            erinnernAbbrechen()
            if (erinnertAmHandy) { erinnertAmHandy = false; handyMelden(Pfade.TRAGEN, "getragen") }
        }
        vordergrundStarten()
    }

    private fun erinnernIntent(): PendingIntent = PendingIntent.getService(
        this, 81, Intent(this, UeberwachungsDienst::class.java).setAction(AKTION_ERINNERN),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun erinnernPlanen(minuten: Int) {
        val am = getSystemService(android.app.AlarmManager::class.java) ?: return
        val wann = android.os.SystemClock.elapsedRealtime() + minuten * 60_000L
        try {
            am.setExactAndAllowWhileIdle(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, wann, erinnernIntent())
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, wann, erinnernIntent())
        }
    }

    private fun erinnernAbbrechen() {
        getSystemService(android.app.AlarmManager::class.java)?.cancel(erinnernIntent())
    }

    /** Wurde am Handy schon erinnert? Dann beim Wieder-Anlegen die Erinnerung dort entfernen. */
    private var erinnertAmHandy = false

    /**
     * Uhr seit „Erinnern nach“ Minuten abgenommen (nicht am Ladegerät) → Erinnerung **am Handy**
     * (auf der abgelegten Uhr sähe sie niemand).
     */
    private fun anlegenErinnern() {
        if (Waechter.pausiert.isEmpty() || laedt) return
        Protokoll.schreiben(this, T("Erinnerung am Handy: Uhr seit {0} min nicht getragen", einstellungen.erinnernMinuten), Art.SYSTEM)
        erinnertAmHandy = true
        handyMelden(Pfade.TRAGEN, "erinnern|${einstellungen.erinnernMinuten}")
    }

    /** Kurze Nachricht an alle verbundenen Handys (ohne Antwort). */
    private fun handyMelden(pfad: String, text: String) {
        try {
            Wearable.getNodeClient(applicationContext).connectedNodes.addOnSuccessListener { knoten ->
                for (k in knoten) Wearable.getMessageClient(applicationContext).sendMessage(k.id, pfad, text.toByteArray(Charsets.UTF_8))
            }
        } catch (ex: Exception) {
            Log.w("EpiEye", "Handy nicht erreichbar ($pfad)", ex)
        }
    }

    /** Dauer-Benachrichtigung – Pflicht für Vordergrund-Dienste. */
    private fun vordergrundStarten() {
        val n = Notification.Builder(this, KANAL_LAUFEND)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(if (Waechter.pausiert.isNotEmpty()) T("EpiEye pausiert") else T("EpiEye überwacht"))
            .setContentText(if (Waechter.pausiert.isNotEmpty())
                T("{0} – geht weiter, sobald du sie wieder trägst", Waechter.pausiert)
            else Waechter.netzWarnung.ifBlank { T("Anfallserkennung aktiv") }.let {
                if (Waechter.netzWarnung.isNotBlank()) "⚠ $it" else it
            })
            .setContentIntent(appOeffnen())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID_LAUFEND, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
        } else {
            startForeground(ID_LAUFEND, n)
        }
    }

    /** Alarm-Benachrichtigung: öffnet den Alarm-Bildschirm, mit Knopf "Mir geht's gut". */
    private fun alarmBenachrichtigung(titel: String, text: String) {
        val gut = PendingIntent.getService(
            this, 1,
            Intent(this, UeberwachungsDienst::class.java).setAction(AKTION_GUT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(this, KANAL_ALARM)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(titel)
            .setContentText(text)
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(appOeffnen())
            .setFullScreenIntent(appOeffnen(), true)
            .addAction(Notification.Action.Builder(null, T("Mir geht's gut"), gut).build())
            .setOngoing(true)
            .build()
        benachrichtigungen().notify(ID_ALARM, n)
    }
}

/** Zeit-Wecker für „Schlafen + Wecken“: Dienst wecken (Puffer abholen) und den nächsten Wecker planen. */
class WeckEmpfaenger : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != UeberwachungsDienst.AKTION_WECKEN) return
        val dienst = UeberwachungsDienst.instanz
        if (dienst != null) {
            dienst.geweckt()
            dienst.zeitWeckerPlanen()
        } else if (Einstellungen.holen(context).ueberwachungAn) {
            // Dienst wurde beendet → neu starten (plant den Wecker selbst)
            try { UeberwachungsDienst.senden(context, UeberwachungsDienst.AKTION_PRUEFEN) } catch (_: Exception) {}
        }
    }
}
