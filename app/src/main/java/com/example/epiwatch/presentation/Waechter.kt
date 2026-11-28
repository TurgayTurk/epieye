package com.example.epiwatch.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class Zustand {
    AUS,        // Überwachung läuft nicht
    OK,         // Überwachung läuft, alles ruhig
    VERDACHT,   // verdächtige Bewegung, zählt hoch
    FRAGE,      // Ansprech-Test „Alles ok?“ – sanft, noch kein Countdown
    ALARM,      // Countdown läuft – noch abbrechbar
    HILFE       // Notruf wurde ausgelöst
}

/**
 * Gemeinsamer Zustand zwischen Überwachungsdienst (Hintergrund) und Bildschirm.
 * Der Dienst schreibt, der Bildschirm zeigt an.
 */
object Waechter {
    var zustand by mutableStateOf(Zustand.AUS)
    var fensterMittel by mutableFloatStateOf(0f)
    var fensterHz by mutableFloatStateOf(0f)
    var verdachtSekunden by mutableIntStateOf(0)
    /** „Alarm nach“ des führenden Erkenners (für die Anzeige „3 / 5 s“). */
    var verdachtZiel by mutableIntStateOf(5)
    /** Schritte in den letzten Sekunden (Schritt-Filter). */
    var schritte by mutableIntStateOf(0)
    var countdown by mutableIntStateOf(0)

    /** Aktueller Puls (bpm) während Verdacht/Alarm, 0 = keine Messung. */
    var puls by mutableIntStateOf(0)

    /** Überwachung pausiert, weil die Uhr nicht getragen wird oder lädt – Grund, leer = läuft. */
    var pausiert by mutableStateOf("")

    /** Test ohne Puls bis zu dieser Uhrzeit (ms): Puls bestätigt nichts, Lern-Merkmale ohne Puls, kein Puls-Alarm. */
    @Volatile var pulsTestBis = 0L
    fun pulsTest(): Boolean = System.currentTimeMillis() < pulsTestBis

    /** Ruhepuls (Kurzmessungen in Ruhe oder „Puls dauerhaft messen“), 0 = unbekannt. */
    var ruhePuls by mutableIntStateOf(0)

    /** Welcher Erkenner den Verdacht/Alarm meldet (leer = nur „Allgemein“ aktiv), z. B. „Hyperkinetisch“. */
    var erkenner by mutableStateOf("")

    /** Höchster Puls der laufenden Messung (für die Notfall-SMS), 0 = keine Messung. */
    @Volatile var pulsMax = 0

    /** Warnung zur Erreichbarkeit (leer = alles gut), z. B. „Weder Handy noch Mobilfunk“. */
    var netzWarnung by mutableStateOf("")

    /** Was den Alarm ausgelöst hat: "ANFALL" (Schütteln) oder "STURZ". */
    var grund by mutableStateOf("ANFALL")

    /** Bis zu diesem Zeitpunkt (ms) läuft eine Kalibrierung → keine Erkennung, damit sie nicht auslöst. */
    @Volatile
    var kalibrierungBis = 0L
    val kalibrierungLaeuft: Boolean get() = System.currentTimeMillis() < kalibrierungBis

    /** Merkmale der Bewegung, die den letzten Alarm ausgelöst hat (zum Benennen). */
    @Volatile var alarmMerkmale: Merkmale? = null
    /** Abgebrochener Alarm wartet auf „Was war es?“ – Kennung des (zunächst unbenannten) Beispiels, 0 = nichts offen. */
    var benennenId by androidx.compose.runtime.mutableLongStateOf(0L)

    /** Meldungen des laufenden Notrufs (SMS gesendet, Anruf an …). */
    val protokoll = mutableStateListOf<String>()

    val laeuft: Boolean get() = zustand != Zustand.AUS
    val imAlarm: Boolean get() = zustand == Zustand.ALARM || zustand == Zustand.HILFE
}
