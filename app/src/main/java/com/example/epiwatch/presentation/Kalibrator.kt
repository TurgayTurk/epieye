package com.example.epiwatch.presentation

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Vorbereitung vor dem ersten Durchlauf eines Kalibrier-Schritts (Sekunden, mit Ticks). */
const val KALIB_VORLAUF = 3

/** Welche Kalibrierung: Anfall (Stärke + Rhythmus) oder Sturz (stärkster Stoß in g). */
enum class KalibArt { ANFALL, STURZ, AKTIVITAET }

/** Anleitungs-Bild für eine Aktivität aus der Bibliothek. */
fun bildFuer(name: String): Bild = when (name) {
    "Zähneputzen" -> Bild.ZAEHNE
    "Klatschen" -> Bild.KLATSCHEN
    "Anfall" -> Bild.ZITTERN
    else -> Bild.GEHEN
}

/**
 * Ein Kalibrier-Schritt mit animiertem Bild.
 * @param soll nur Sturz: true = soll auslösen (Sturz), false = darf nicht auslösen (Alltagsstoß)
 */
data class KalibrierSchritt(val name: String, val anleitung: String, val bild: Bild, val soll: Boolean = false)

/** Ein gemessener Durchlauf. Anfall: Ø-Stärke, Spitze, Rhythmus. Sturz: [max] = stärkster Stoß in g. */
data class Durchlauf(val mittel: Float, val max: Float, val hz: Float)

/** Ablauf innerhalb einer Kalibrierung. */
enum class KalibStufe { ANLEITUNG, VORLAUF, AUFNAHME, PAUSE, SCHRITT_FERTIG, ERGEBNIS }


/** Name des Schritts „Anfall nachstellen“; „Zittern“ = alter Name (gespeicherte Ergebnisse vor v62). */
const val ANFALL_SCHRITT = "Anfall nachstellen"
fun istAnfallSchritt(name: String) = name == ANFALL_SCHRITT || name == N("Zittern")

/** Anleitung aus mehreren Zeilen (je Zeile ein Übersetzungs-Schlüssel) übersetzen. */
fun anleitungText(a: String): String = a.split("\n").filter { it.isNotBlank() }.joinToString("\n") { T(it) }

/**
 * „Anfall nachstellen“ passend zu den gewählten Anfallsarten: in der Haltung, in der die Anfälle meist kommen,
 * die Bewegungen so nachstellen, wie andere sie gesehen haben – lieber zu schwach als zu stark
 * (simuliertes kräftiges Zittern ist stärker als echte Anfälle und treibt den Grenz-Vorschlag hoch).
 */
fun nachstellenSchritt(arten: Set<String>, haltung: String = ""): KalibrierSchritt {
    val bewegt = arten.intersect(setOf("tk", "fm", "hk"))
    val still = bewegt.isEmpty() && Anfallsarten.PULS_ART in arten
    val zeilen = mutableListOf(N("Setz oder leg dich so hin, wie deine Anfälle meist kommen, und stell die Bewegungen nach, wie andere sie bei dir gesehen haben – lieber zu schwach als zu stark."))
    if ("tk" in arten || (bewegt.isEmpty() && !still)) zeilen += N("Tonisch-klonisch: kurz steif werden, dann rhythmisch zucken – das Zucken wird langsamer.")
    if ("fm" in arten) zeilen += N("Fokal motorisch: nur den betroffenen Arm schwach zucken lassen.")
    if ("hk" in arten) zeilen += N("Hyperkinetisch: im Liegen strampeln und um dich schlagen.")
    if (Anfallsarten.PULS_ART in arten) zeilen += N("Fokal mit Bewusstseinsstörung: still sitzen, starren, mit den Fingern nesteln.")
    if (still) zeilen += N("Deine Anfälle zeigen kaum Bewegung – diese Kalibrierung hilft wenig. Wichtiger ist „Puls dauerhaft messen“; du kannst sie auch weglassen.")
    // Haltung: „L“ liegend / „S“ sitzend (vom Benutzer gewählt), sonst nach Anfallsarten
    val bild = when (haltung) {
        "L" -> Bild.LIEGEN
        "S" -> Bild.SITZEN
        else -> if ("tk" in arten || "hk" in arten || (bewegt.isEmpty() && !still)) Bild.LIEGEN else Bild.SITZEN
    }
    return KalibrierSchritt(N("Anfall nachstellen"), zeilen.joinToString("\n"), bild)
}

/**
 * Anfall-Kalibrierung = nur „Anfall nachstellen“ (seit v84). Alltagsbewegungen (Gehen, Zähneputzen, Tanzen …)
 * kommen aus Standardwerten, aus benannten Fehlalarmen und aus „Alltag aufnehmen“ (Aktivität nachstellen).
 */
fun anfallSchritte(arten: Set<String>, haltung: String = "") = listOf(nachstellenSchritt(arten, haltung))

/** Alltag ohne gespeicherte Beispiele: Gehen ≈ 3,8 (Messung des Autors) – Bezug für die Grenz-Prüfung. */
const val ALLTAG_STANDARD = 3.8f

val STURZ_SCHRITTE = listOf(
    KalibrierSchritt(N("Klatschen"), N("Kräftig in die Hände klatschen"), Bild.KLATSCHEN),
    KalibrierSchritt(N("Auf den Tisch hauen"), N("Mit der Uhr-Hand abwechselnd mit der Faust und der flachen Hand kräftig auf den Tisch hauen"), Bild.TISCH),
    KalibrierSchritt(
        N("Sturz"),
        N("Nur auf weicher Unterlage! Auf dem Bett stehen, seitlich oder nach hinten auf die Matratze fallen lassen und liegen bleiben, bis es piept."),
        Bild.STURZ, soll = true
    ),
)

/** Schwächer als das zählt ein „Sturz“-Durchlauf nicht (kein deutlicher Aufprall). */
const val STURZ_MIN_G = 1.5f

fun mittelwert(w: List<Float>): Float = if (w.isEmpty()) 0f else w.average().toFloat()

/** Streuung (Standardabweichung) – wie stark die Durchläufe voneinander abweichen. */
fun streuung(w: List<Float>): Float {
    if (w.size < 2) return 0f
    val m = mittelwert(w)
    return sqrt(w.sumOf { ((it - m) * (it - m)).toDouble() }.toFloat() / (w.size - 1))
}

/**
 * Ablauf der Kalibrierung (Anfall oder Sturz) – unabhängig vom Bildschirm.
 *
 * Gesteuert wird entweder von der Uhr (MainActivity) oder vom Handy (Nachricht [Pfade.KALIB], siehe HandyEmpfaenger).
 * Gemessen wird immer an der Uhr. Jeder Zustandswechsel geht als [Pfade.KALIB_STATUS] (JSON) ans Handy,
 * damit dort derselbe Ablauf mit Bild, Countdown und Ergebnis angezeigt werden kann.
 */
object Kalibrator {
    // ---------- Zustand (Bildschirm der Uhr liest ihn direkt) ----------
    var offen by mutableStateOf(false)
        private set
    var art by mutableStateOf(KalibArt.ANFALL)
        private set
    var stufe by mutableStateOf(KalibStufe.ANLEITUNG)
        private set
    var schrittNummer by mutableIntStateOf(0)
        private set
    var durchlaufNummer by mutableIntStateOf(0)
        private set
    var sekunden by mutableIntStateOf(0)
        private set
    /** Aktuelle Stärke (Anfall) während der Aufnahme. */
    var staerke by mutableFloatStateOf(0f)
        private set
    /** Stärkster Stoß in g (Sturz) während der Aufnahme. */
    var maxG by mutableFloatStateOf(0f)
        private set
    /** Vom Handy gestartet? Dann bricht das Ausschalten des Uhr-Bildschirms nicht ab. */
    var vonHandy by mutableStateOf(false)
        private set
    /** Fehlermeldung (z. B. Überwachung läuft nicht), leer = alles gut. */
    var fehler by mutableStateOf("")
        private set
    /** Gemessene Durchläufe je fertigem Schritt (Index = Schritt). */
    val laeufe = mutableStateListOf<List<Durchlauf>>()
    /** Durchläufe des Schritts, der gerade läuft. */
    val laeufeJetzt = mutableStateListOf<Durchlauf>()

    /** Ist der Bildschirm der Uhr-App gerade sichtbar? (Sensoren laufen sonst nur mit laufender Überwachung) */
    @Volatile var bildschirmSichtbar = false

    /** Bis dann schaut die Handy-App zu (hat zuletzt einen Befehl/„status“ geschickt) → Zustand mitschicken. */
    @Volatile private var handyZuschauerBis = 0L

    /** Bei [KalibArt.AKTIVITAET]: welche Aktivität aufgenommen wird. */
    var aktivName by mutableStateOf("")
        private set

    /**
     * Schritte der Anfall-Kalibrierung für diesen Durchgang: „Kurz“ lässt Alltags-Schritte (Gehen, Zähneputzen) weg,
     * für die die Aktivitäten-Bibliothek schon genug Beispiele hat – Ruhig und Zittern bleiben immer.
     */
    private var anfallAuswahl: List<KalibrierSchritt> = anfallSchritte(emptySet())
    /** Alle Anfall-Schritte für die gewählten Anfallsarten (vor dem Weglassen bei „Kurz“). */
    private var anfallAlle: List<KalibrierSchritt> = anfallAuswahl

    /** Kalibrier-Schritt → Name in der Aktivitäten-Bibliothek. */
    private val BIB_NAME = mapOf("Gehen" to Aktivitaeten.STANDARD[0], "Zähneputzen" to Aktivitaeten.STANDARD[3])

    private fun anfallAuswahlBestimmen() {
        val e = Einstellungen.holen(app)
        Aktivitaeten.laden(app)
        anfallAlle = anfallSchritte(e.anfallsarten, Speicher.prefs(app, "kalib").getString("haltung", "") ?: "")
        anfallAuswahl = anfallAlle
    }

    /** Alltag für die Grenz-Prüfung: höchster Ø von Gehen/Zähneputzen aus der Bibliothek, sonst [ALLTAG_STANDARD]. */
    fun alltagAusBibliothek(): Float {
        if (art != KalibArt.ANFALL) return 0f
        return BIB_NAME.values.mapNotNull { n ->
            val w = Aktivitaeten.beispiele.filter { it.name == n && it.art == AktArt.ALLTAG }.map { it.m.mittel }.filter { !it.isNaN() }
            if (w.isEmpty()) null else w.average().toFloat()
        }.maxOrNull() ?: ALLTAG_STANDARD
    }

    /** Weggelassene Schritte (Namen), z. B. für den Hinweis „aus der Bibliothek“. */
    fun weggelassen(): List<String> = emptyList()

    val schritte: List<KalibrierSchritt> get() = when (art) {
        KalibArt.ANFALL -> anfallAuswahl
        KalibArt.STURZ -> STURZ_SCHRITTE
        KalibArt.AKTIVITAET -> listOf(KalibrierSchritt(aktivName, N("Die Aktivität so machen wie im Alltag"), bildFuer(aktivName)))
    }
    val schritt: KalibrierSchritt get() = schritte[schrittNummer.coerceIn(0, schritte.size - 1)]
    val laeuft: Boolean get() = job?.isActive == true

    private lateinit var app: Context
    private val scope = MainScope()
    private var job: Job? = null
    private var wach: PowerManager.WakeLock? = null

    // Messwerte des laufenden Durchlaufs
    private var sensorAn = false
    private val werteX = ArrayList<Float>()
    private val werteY = ArrayList<Float>()
    private val werteZ = ArrayList<Float>()
    private val werteStaerke = ArrayList<Float>()

    /**
     * Rohdaten des laufenden Durchlaufs (Zeit ms; Bewegung x,y,z m/s²; Schwerkraft-Richtung x,y,z) – werden nach jedem
     * Durchlauf als CSV gespeichert (`kalib_roh/` im geräteverschlüsselten Speicher, die neuesten 30 Dateien), damit
     * z. B. ein nach Video nachgestellter Anfall später genau ausgewertet werden kann (Standardwerte, Tests).
     * Holen per ADB: `adb exec-out run-as io.github.turgayturk.epieye tar c -C /data/user_de/0/io.github.turgayturk.epieye/files kalib_roh > kalib_roh.tar`
     */
    private val roh = StringBuilder()
    private var rohStartTs = 0L

    // Schwerkraft je Messwert (gleich lang wie werteX …) und Schritte – für alle Lern-Merkmale (Lage, Rhythmus-Verlauf)
    private val schwerX = ArrayList<Float>()
    private val schwerY = ArrayList<Float>()
    private val schwerZ = ArrayList<Float>()
    private var schritteLauf = 0
    private var mitSchritten = false
    /** Lern-Merkmale je Durchlauf – parallel zu [laeufeJetzt] / [laeufe]. */
    private val merkmaleJetzt = ArrayList<Merkmale>()
    private val merkmaleLaeufe = ArrayList<List<Merkmale>>()

    /** Trennt Schwerkraft und Bewegung – dieselbe Rechnung wie die Überwachung (siehe [LageRechner]). */
    private var lage: LageRechner? = null

    private fun bewegung(lx: Float, ly: Float, lz: Float) {
        val st = sqrt(lx * lx + ly * ly + lz * lz)
        werteX.add(lx); werteY.add(ly); werteZ.add(lz); werteStaerke.add(st)
        staerke = st
        val g = st / SturzErkennung.G
        if (g > maxG) maxG = g
    }

    private val horcher = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type == Sensor.TYPE_STEP_DETECTOR) { schritteLauf++; return }
            val l = lage ?: return
            val v = event.values
            if (event.sensor.type == Sensor.TYPE_GYROSCOPE) l.drehung(event.timestamp, v[0], v[1], v[2])
            else l.beschleunigung(event.timestamp, v[0], v[1], v[2])
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    // ---------- Steuerung ----------

    /** Neue Kalibrierung öffnen (Anleitung des ersten Schritts). */
    fun oeffnen(context: Context, neueArt: KalibArt, handy: Boolean) {
        app = context.applicationContext
        abbrechen()
        art = neueArt
        if (neueArt == KalibArt.ANFALL) anfallAuswahlBestimmen()
        vonHandy = handy
        laeufe.clear()
        laeufeJetzt.clear()
        merkmaleLaeufe.clear(); merkmaleJetzt.clear()
        schrittNummer = 0
        stufe = KalibStufe.ANLEITUNG
        fehler = ""
        offen = true
        statusSenden()
    }

    /** Haltung beim Anfall-Nachstellen umschalten (liegend ↔ sitzend) – wird gemerkt. */
    fun haltungWechseln() {
        if (!offen || art != KalibArt.ANFALL || stufe != KalibStufe.ANLEITUNG) return
        val neu = if (schritt.bild == Bild.LIEGEN) "S" else "L"
        Speicher.prefs(app, "kalib").edit().putString("haltung", neu).apply()
        anfallAuswahlBestimmen()
        statusSenden()
    }

    /** Eine Aktivität aus der Bibliothek aufnehmen (gleicher Ablauf, ein Schritt, Ergebnis = Beispiele). */
    fun aufnehmen(context: Context, name: String, handy: Boolean) {
        if (name.isBlank()) return
        aktivName = name
        oeffnen(context, KalibArt.AKTIVITAET, handy)
    }

    /** Aufgenommene Durchläufe als Beispiele speichern. */
    private fun aktivitaetSpeichern() {
        val l = laeufe.lastOrNull() ?: return
        val a = when (aktivName) { Aktivitaeten.ANFALL_NAME -> AktArt.ANFALL; Aktivitaeten.STURZ_NAME -> AktArt.STURZ; else -> AktArt.ALLTAG }
        val m = merkmaleLaeufe.lastOrNull()
        l.forEachIndexed { i, d -> Aktivitaeten.hinzufuegen(app, aktivName, a, 'K', m?.getOrNull(i) ?: Merkmale.ausDurchlauf(d)) }
        Protokoll.schreiben(app, T("Aufgenommen: {0} – {1} Beispiele ({2})", T(aktivName), l.size,
            l.joinToString(" / ") { "Ø %.1f · %.1f Hz".format(it.mittel, it.hz) }), Art.SYSTEM)
    }

    /** Durchläufe des aktuellen Schritts starten. */
    fun starten() {
        if (istAnfallSchritt(schritt.name)) { gSumme.fill(0f); gAnzahl = 0 }
        if (!offen || laeuft || stufe != KalibStufe.ANLEITUNG) return
        // Ohne sichtbaren Bildschirm liefert Android die Sensorwerte nur mit laufender Überwachung (Vordergrund-Dienst)
        if (!bildschirmSichtbar && UeberwachungsDienst.instanz == null) {
            fehler = T("Überwachung läuft nicht – bitte einschalten oder EpiEye auf der Uhr öffnen")
            statusSenden()
            return
        }
        fehler = ""
        job = scope.launch {
            try {
                ablauf()
            } catch (_: CancellationException) {
            } finally {
                messungStoppen()
                Waechter.kalibrierungBis = 0L
                wach?.let { if (it.isHeld) it.release() }
                statusSenden()
            }
        }
    }

    /** Laufenden Schritt abbrechen – zurück zur Anleitung desselben Schritts. */
    fun abbrechen() {
        job?.cancel()
        job = null
        messungStoppen()
        Waechter.kalibrierungBis = 0L
        if (stufe in listOf(KalibStufe.VORLAUF, KalibStufe.AUFNAHME, KalibStufe.PAUSE)) {
            laeufeJetzt.clear(); merkmaleJetzt.clear()
            stufe = KalibStufe.ANLEITUNG
        }
        if (offen) statusSenden()
    }

    /** Schritt ist gut → merken und zum nächsten Schritt bzw. zum Ergebnis. */
    fun uebernehmen() {
        if (stufe != KalibStufe.SCHRITT_FERTIG) return
        laeufe.add(laeufeJetzt.toList())
        laeufeJetzt.clear()
        merkmaleLaeufe.add(merkmaleJetzt.toList()); merkmaleJetzt.clear()
        if (schrittNummer < schritte.size - 1) {
            schrittNummer++
            stufe = KalibStufe.ANLEITUNG
        } else {
            stufe = KalibStufe.ERGEBNIS
            if (art == KalibArt.ANFALL) anfallSpeichern()
            if (art == KalibArt.AKTIVITAET) aktivitaetSpeichern()
        }
        statusSenden()
    }

    fun wiederholen() {
        if (stufe != KalibStufe.SCHRITT_FERTIG) return
        laeufeJetzt.clear(); merkmaleJetzt.clear()
        stufe = KalibStufe.ANLEITUNG
        statusSenden()
    }

    /** Kalibrierung schließen (Fertig / Zurück). */
    fun schliessen() {
        abbrechen()
        offen = false
        fehler = ""
        statusSenden()
        vonHandy = false
    }

    /** Sturz-Kalibrierung auswerten: stärkster Alltagsstoß und schwächster gültiger Sturz. */
    fun sturzAuswertung(): Pair<Float, Float> {
        var alltag = 0f
        var fall = 0f
        STURZ_SCHRITTE.forEachIndexed { i, s ->
            val l = laeufe.getOrNull(i) ?: return@forEachIndexed
            if (s.soll) {
                val gueltig = l.map { it.max }.filter { it >= STURZ_MIN_G }
                if (gueltig.isNotEmpty()) fall = gueltig.min()
            } else {
                alltag = maxOf(alltag, l.maxOfOrNull { it.max } ?: 0f)
            }
        }
        return alltag to fall
    }

    /** Ergebnis der Sturz-Kalibrierung übernehmen und schließen. */
    fun sturzUebernehmen() {
        if (art != KalibArt.STURZ || stufe != KalibStufe.ERGEBNIS) return
        val (alltag, fall) = sturzAuswertung()
        if (fall < STURZ_MIN_G) return
        val e = Einstellungen.holen(app)
        e.sturzAlltagG = alltag
        e.sturzFallG = fall
        e.sturzStufe = 1
        val faelle = laeufe.getOrNull(STURZ_SCHRITTE.indexOfFirst { it.soll }).orEmpty()
        Protokoll.schreiben(
            app,
            T("Kalibrierung Sturz: Alltag bis {0} g · Stürze {1} g → Grenze {2} g",
                "%.1f".format(alltag), faelle.joinToString(" / ") { "%.1f".format(it.max) }, "%.1f".format(e.sturzSchwelleG())),
            Art.SYSTEM
        )
        schliessen()
    }

    /** Befehl vom Handy: "oeffnen|ANFALL", "start", "abbrechen", "weiter", "wiederholen", "sturz_uebernehmen", "schliessen", "status". */
    fun befehl(context: Context, text: String) {
        app = context.applicationContext
        handyZuschauerBis = System.currentTimeMillis() + 10 * 60_000L
        val teile = text.split("|")
        when (teile[0]) {
            "oeffnen" -> oeffnen(context, if (teile.getOrNull(1) == "STURZ") KalibArt.STURZ else KalibArt.ANFALL, handy = true)
            "aufnehmen" -> aufnehmen(context, teile.drop(1).joinToString("|"), handy = true)
            "start" -> starten()
            "haltung" -> haltungWechseln()
            "abbrechen" -> abbrechen()
            "weiter" -> uebernehmen()
            "wiederholen" -> wiederholen()
            "sturz_uebernehmen" -> sturzUebernehmen()
            "schliessen" -> schliessen()
            "status" -> statusSenden()
        }
    }

    // ---------- Ablauf eines Schritts ----------

    /**
     * Ein Schritt: Vorlauf (3 s Ticks) → N × [Piepton · Aufnahme · Doppelton · Pause].
     * Jeder Durchlauf wird einzeln ausgewertet. Die Überwachung pausiert solange.
     */
    private suspend fun ablauf() {
        val e = Einstellungen.holen(app)
        val n = e.kalibDurchlaeufe
        val dauer = e.kalibDauerSekunden
        val pause = e.kalibPauseSekunden
        val gesamtMs = (KALIB_VORLAUF + n * (dauer + pause) + 30) * 1000L
        laeufeJetzt.clear(); merkmaleJetzt.clear()
        Waechter.kalibrierungBis = System.currentTimeMillis() + gesamtMs
        // Prozessor wach halten, auch wenn der Bildschirm der Uhr aus ist (Steuerung vom Handy)
        if (wach == null) {
            wach = (app.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EpiEye:Kalibrierung").apply { setReferenceCounted(false) }
        }
        wach?.acquire(gesamtMs)

        stufe = KalibStufe.VORLAUF
        for (s in KALIB_VORLAUF downTo 1) {
            sekunden = s
            statusSenden()
            Klang.kalibTick()
            delay(1000)
        }
        for (i in 0 until n) {
            durchlaufNummer = i
            messungStarten()
            stufe = KalibStufe.AUFNAHME
            Klang.kalibStart()
            vibrieren(VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE))
            for (s in dauer downTo 1) {
                sekunden = s
                statusSenden()
                delay(1000)
            }
            messungStoppen()
            val d = durchlaufAuswerten(dauer)
            laeufeJetzt.add(d)
            merkmaleJetzt.add(laufMerkmale(dauer, d))
            rohSpeichern(i, dauer, d)
            Log.i("EpiEye", "Kalibrierung %s #%d: Ø %.2f | Max %.2f | %.1f Hz".format(schritt.name, i + 1, d.mittel, d.max, d.hz))
            Klang.kalibEnde()
            vibrieren(VibrationEffect.createWaveform(longArrayOf(0, 150, 120, 150), -1))
            if (i < n - 1) {
                stufe = KalibStufe.PAUSE
                for (s in pause downTo 1) {
                    sekunden = s
                    statusSenden()
                    if (s <= 3) Klang.kalibTick()
                    delay(1000)
                }
            }
        }
        stufe = KalibStufe.SCHRITT_FERTIG
    }

    private fun messungStarten() {
        werteX.clear(); werteY.clear(); werteZ.clear(); werteStaerke.clear()
        roh.setLength(0); rohStartTs = 0L
        schwerX.clear(); schwerY.clear(); schwerZ.clear(); schritteLauf = 0
        maxG = 0f
        staerke = 0f
        val sm = app.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        // Gleiche Sensoren, Rate und Rechnung wie die Überwachung: Beschleunigung + Gyroskop → LageRechner
        val s = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val e = Einstellungen.holen(app)
        val rate = if (e.sturzAn) (if (e.akkuSturzRate <= 25) 25 else 50) else 25
        if (s != null && !sensorAn) {
            lage = LageRechner(gyro != null) { ts, lx, ly, lz, gx, gy, gz ->
                bewegung(lx, ly, lz)
                schwerX.add(gx); schwerY.add(gy); schwerZ.add(gz)
                if (rohStartTs == 0L) rohStartTs = ts
                roh.append((ts - rohStartTs) / 1_000_000L).append(';')
                    .append(r2(lx)).append(';').append(r2(ly)).append(';').append(r2(lz)).append(';')
                    .append(r2(gx)).append(';').append(r2(gy)).append(';').append(r2(gz)).append('\n')
                // Beim Nachstellen: Lage der Uhr (Schwerkraft-Richtung) mitteln → Anfall-Profil
                if (art == KalibArt.ANFALL && istAnfallSchritt(schritt.name)) { gSumme[0] += gx; gSumme[1] += gy; gSumme[2] += gz; gAnzahl++ }
            }
            sm.registerListener(horcher, s, 1_000_000 / rate, 0)
            gyro?.let { sm.registerListener(horcher, it, 1_000_000 / rate, 0) }
            // Schritte zählen (Gehen/Tanzen vs. Anfall) – wie die Überwachung
            val schritt = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
            mitSchritten = schritt != null && sm.registerListener(horcher, schritt, SensorManager.SENSOR_DELAY_NORMAL)
            sensorAn = true
        }
    }

    /** Summe der Schwerkraft-Richtung beim Nachstellen (für das Anfall-Profil aus der Kalibrierung). */
    private val gSumme = FloatArray(3)
    private var gAnzahl = 0

    private fun messungStoppen() {
        if (sensorAn) (app.getSystemService(Context.SENSOR_SERVICE) as SensorManager).unregisterListener(horcher)
        lage?.nachholen()
        lage = null
        sensorAn = false
    }

    private fun durchlaufAuswerten(dauer: Int): Durchlauf {
        if (werteStaerke.isEmpty()) return Durchlauf(0f, 0f, 0f)
        return if (art == KalibArt.STURZ) {
            Durchlauf(werteStaerke.average().toFloat() / SturzErkennung.G, maxG, 0f)
        } else {
            Durchlauf(
                mittel = werteStaerke.average().toFloat(),
                max = werteStaerke.max(),
                hz = rhythmusHz(hauptAchse(werteX, werteY, werteZ), dauer.toFloat())
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrieren(effekt: VibrationEffect) {
        (app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.vibrate(effekt)
    }

    private fun r1(w: Float): Double = (w * 10f).roundToInt() / 10.0
    private fun r2(w: Float): String = ((w * 100f).roundToInt() / 100.0).toString()

    /**
     * Alle Lern-Merkmale eines Durchlaufs – so gerechnet wie bei der Überwachung (je Sekunde Rhythmus der letzten 5 s
     * und Lage der Uhr), damit Aufnahmen und echte Ereignisse vergleichbar sind. Ohne Puls (bei Nachstellung sinnlos).
     */
    private fun laufMerkmale(dauer: Int, d: Durchlauf): Merkmale {
        val n = werteStaerke.size
        if (art == KalibArt.STURZ || n < 20 || dauer <= 0 || schwerX.size != n) return Merkmale.ausDurchlauf(d)
        val proSek = n / dauer.toFloat()
        val hz = ArrayList<Float>()
        val lx = ArrayList<Float>(); val ly = ArrayList<Float>(); val lz = ArrayList<Float>()
        var summeMax = 0f; var summeMittel = 0f
        val maxJeSek = ArrayList<Float>()
        for (s in 1..dauer) {
            val ende = (s * proSek).toInt().coerceAtMost(n)
            val anfang = ((s - 1) * proSek).toInt().coerceIn(0, ende)
            if (ende - anfang < 2) continue
            val teil = werteStaerke.subList(anfang, ende)
            summeMax += teil.max(); summeMittel += teil.average().toFloat(); maxJeSek.add(teil.max())
            if (s >= 3) {
                val von = ((s - 5) * proSek).toInt().coerceAtLeast(0)
                hz.add(rhythmusHz(hauptAchse(werteX.subList(von, ende), werteY.subList(von, ende), werteZ.subList(von, ende)),
                    (ende - von) / proSek))
            }
            val gx = schwerX.subList(anfang, ende).average().toFloat()
            val gy = schwerY.subList(anfang, ende).average().toFloat()
            val gz = schwerZ.subList(anfang, ende).average().toFloat()
            val b = sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(0.1f)
            lx.add(gx / b * 100); ly.add(gy / b * 100); lz.add(gz / b * 100)
        }
        if (hz.isEmpty() || lx.isEmpty()) return Merkmale.ausDurchlauf(d)
        fun streu(w: List<Float>): Float {
            val m = w.average().toFloat()
            return sqrt(w.sumOf { ((it - m) * (it - m)).toDouble() }.toFloat() / w.size)
        }
        return Merkmale(
            mittel = d.mittel,
            max = d.max,
            hz = hz.average().toFloat(),
            hzStreu = streu(hz),
            schritte = if (mitSchritten) schritteLauf / dauer.toFloat() else Float.NaN,
            lageStreu = sqrt(streu(lx).let { it * it } + streu(ly).let { it * it } + streu(lz).let { it * it }),
            lageZ = lz.average().toFloat(),
            spitz = summeMax / summeMittel.coerceAtLeast(0.1f),
            lageX = lx.average().toFloat(),
            lageY = ly.average().toFloat(),
            unregel = Merkmale.unregelmaessig(maxJeSek),
        )
    }

    /** Rohdaten eines Durchlaufs als CSV speichern; ältere Dateien über 30 werden gelöscht. */
    private fun rohSpeichern(durchlauf: Int, dauer: Int, d: Durchlauf) {
        if (roh.isEmpty()) return
        try {
            val ordner = java.io.File(app.createDeviceProtectedStorageContext().filesDir, "kalib_roh").apply { mkdirs() }
            val zeit = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
            val name = (if (art == KalibArt.AKTIVITAET) aktivName else schritt.name)
                .replace(Regex("[^A-Za-z0-9ÄÖÜäöüß]+"), "_")
            val kopf = "# EpiEye Kalibrierung ${art.name} · $name · Durchlauf ${durchlauf + 1} · $dauer s · " +
                "Ø %.2f · max %.2f · %.2f Hz\n".format(java.util.Locale.US, d.mittel, d.max, d.hz) +
                "ms;lx;ly;lz;gx;gy;gz\n"
            java.io.File(ordner, "${zeit}_${name}_${durchlauf + 1}.csv").writeText(kopf + roh.toString())
            ordner.listFiles()?.sortedByDescending { it.name }?.drop(30)?.forEach { it.delete() }
            Log.i("EpiEye", "Rohdaten gespeichert: $name #${durchlauf + 1} (${roh.length / 1024} kB)")
        } catch (e: Exception) {
            Log.e("EpiEye", "Rohdaten speichern", e)
        }
    }

    /** Ergebnis der Anfall-Kalibrierung dauerhaft speichern (wird auch ans Handy geschickt) + Eintrag im Verlauf. */
    private fun anfallSpeichern() {
        val e = Einstellungen.holen(app)
        val liste = JSONArray()
        val text = StringBuilder()
        schritte.forEachIndexed { i, s ->
            val l = laeufe.getOrNull(i) ?: return@forEachIndexed
            val m = l.map { it.mittel }
            val hz = l.map { it.hz }
            liste.put(
                JSONObject()
                    .put("name", s.name)
                    .put("mittel", r1(mittelwert(m)))
                    .put("streuung", r1(streuung(m)))
                    .put("max", r1(l.maxOf { it.max }))
                    .put("hz", r1(mittelwert(hz)))
                    .put("hzStreuung", r1(streuung(hz)))
                    .put("laeufe", JSONArray().apply {
                        for (d in l) put(JSONArray().put(r1(d.mittel)).put(r1(d.max)).put(r1(d.hz)))
                    })
            )
            if (text.isNotEmpty()) text.append(" · ")
            text.append("%s Ø %.1f ±%.1f, %.1f Hz".format(T(s.name), mittelwert(m), streuung(m), mittelwert(hz)))
        }
        e.kalibAnfallZeit = System.currentTimeMillis()
        e.kalibAnfallJson = liste.toString()
        // Durchläufe als Beispiele in die Aktivitäten-Bibliothek (Gehen, Zähneputzen = Alltag; Zittern = Anfall-Simulation)
        val zuordnung = mapOf(
            "Gehen" to (Aktivitaeten.STANDARD[0] to AktArt.ALLTAG),
            "Zähneputzen" to (Aktivitaeten.STANDARD[3] to AktArt.ALLTAG),
            "Zittern" to (Aktivitaeten.ANFALL_NAME to AktArt.ANFALL),
            ANFALL_SCHRITT to (Aktivitaeten.ANFALL_NAME to AktArt.ANFALL),
        )
        schritte.forEachIndexed { i, s ->
            val (name, a) = zuordnung[s.name] ?: return@forEachIndexed
            val l = laeufe.getOrNull(i) ?: return@forEachIndexed
            val m = merkmaleLaeufe.getOrNull(i)
            Aktivitaeten.kalibrierungErsetzen(app, name, a, l.mapIndexed { j, d -> m?.getOrNull(j) ?: Merkmale.ausDurchlauf(d) })
        }
        Protokoll.schreiben(app, T("Kalibrierung Anfall ({0} Durchläufe): {1}", e.kalibDurchlaeufe, text), Art.SYSTEM)
        // Haltung beim Nachstellen → Anfall-Profil (in dieser Lage niedrigere Grenze, änderbar am Handy)
        if (gAnzahl > 0) {
            val b = sqrt(gSumme[0] * gSumme[0] + gSumme[1] * gSumme[1] + gSumme[2] * gSumme[2]).coerceAtLeast(0.1f)
            val l = IntArray(3) { (gSumme[it] / b * 100).roundToInt() }
            Aktivitaeten.kalibProfilSetzen(app, l)
        }
    }

    // ---------- Status ans Handy ----------

    private fun durchlaufJson(d: Durchlauf) = JSONArray().put(r1(d.mittel)).put(r1(d.max)).put(r1(d.hz))

    /** Aktueller Zustand als JSON (für das Handy). */
    fun statusJson(): String {
        val o = JSONObject()
            .put("offen", offen)
            .put("art", art.name)
            .put("name", aktivName)
            .put("schritte", JSONArray().apply { for (s in schritte) put(s.name) })
            .put("anleitungen", JSONArray().apply { for (s in schritte) put(s.anleitung) })
            .put("bilder", JSONArray().apply { for (s in schritte) put(s.bild.name) })
            .put("alltagBib", r1(alltagAusBibliothek()))
            .put("stufe", stufe.name)
            .put("schritt", schrittNummer)
            .put("durchlauf", durchlaufNummer)
            .put("sekunden", sekunden)
            .put("staerke", r1(staerke))
            .put("maxG", r1(maxG))
            .put("fehler", fehler)
            .put("jetzt", JSONArray().apply { for (d in laeufeJetzt) put(durchlaufJson(d)) })
            .put("laeufe", JSONArray().apply {
                for (l in laeufe) put(JSONArray().apply { for (d in l) put(durchlaufJson(d)) })
            })
        if (::app.isInitialized) {
            val e = Einstellungen.holen(app)
            o.put("n", e.kalibDurchlaeufe).put("dauer", e.kalibDauerSekunden).put("pause", e.kalibPauseSekunden)
            if (art == KalibArt.STURZ && stufe == KalibStufe.ERGEBNIS) {
                val (a, f) = sturzAuswertung()
                o.put("alltag", r1(a)).put("fall", r1(f)).put("grenze", r1(if (f >= STURZ_MIN_G) e.sturzSchwelleG(1, f) else 0f))
            }
        }
        return o.toString()
    }

    /** Zustand ans Handy schicken (nur wenn das Handy steuert oder die Handy-App gerade zuschaut). */
    fun statusSenden() {
        if (!::app.isInitialized) return
        if (!vonHandy && System.currentTimeMillis() > handyZuschauerBis) return
        val daten = statusJson().toByteArray(Charsets.UTF_8)
        try {
            Wearable.getNodeClient(app).connectedNodes.addOnSuccessListener { knoten ->
                for (k in knoten) Wearable.getMessageClient(app).sendMessage(k.id, Pfade.KALIB_STATUS, daten)
            }
        } catch (ex: Exception) {
            Log.w("EpiEye", "Kalibrier-Status nicht gesendet", ex)
        }
    }
}
