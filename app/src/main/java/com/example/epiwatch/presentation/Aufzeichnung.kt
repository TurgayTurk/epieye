package com.example.epiwatch.presentation

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Laufende Aufzeichnung: ein kompakter Messwert je Sekunde, für [Einstellungen.aufzeichnungStunden] Stunden.
 *
 * Grundlage für:
 *  - Fehlalarme benennen (Messwerte vor dem Alarm werden als Beispiel für eine Aktivität gespeichert)
 *  - verpasste Anfälle/Stürze nachtragen (Zeitraum am Handy wählen, Werte von der Uhr holen)
 *  - Lernen aus Beispielen
 *
 * Eine Datei je Stunde (`aufzeichnung/JJJJMMTT-HH.csv` im geräteverschlüsselten Speicher, auch vor der ersten PIN
 * nutzbar). Geschrieben wird gesammelt (spart Akku), ältere Stunden werden gelöscht.
 */
object Aufzeichnung {

    /** Eine Sekunde Messwerte. Lage = Richtung der Schwerkraft (Einheitsvektor ×100), Puls 0 = nicht gemessen. */
    data class Sekunde(
        val zeitMs: Long,
        val mittel: Float,      // Ø Stärke dieser Sekunde (m/s², ohne Schwerkraft)
        val max: Float,         // stärkster Wert dieser Sekunde
        val fensterMittel: Float, // Ø Stärke der letzten 5 s (wie die Erkennung)
        val hz: Float,          // Rhythmus der letzten 5 s
        val schritte: Int,      // Schritte in den letzten 4 s
        val lx: Int, val ly: Int, val lz: Int,
        val puls: Int,
        val zustand: Char,      // O ruhig, V Verdacht, A Alarm/Countdown, H Hilfe, K Kalibrierung
    ) {
        fun zeile(): String = "$zeitMs;${r1(mittel)};${r1(max)};${r1(fensterMittel)};${r1(hz)};$schritte;$lx;$ly;$lz;$puls;$zustand"

        companion object {
            private fun r1(w: Float) = ((w * 10f).roundToInt() / 10f).toString()

            fun ausZeile(z: String): Sekunde? = try {
                val t = z.split(";")
                Sekunde(t[0].toLong(), t[1].toFloat(), t[2].toFloat(), t[3].toFloat(), t[4].toFloat(), t[5].toInt(),
                    t[6].toInt(), t[7].toInt(), t[8].toInt(), t[9].toInt(), t[10].firstOrNull() ?: 'O')
            } catch (_: Exception) {
                null
            }
        }
    }

    private const val SAMMELN = 60                 // so viele Sekunden im Speicher, dann in die Datei
    private val puffer = ArrayList<Sekunde>()
    private val stunde = SimpleDateFormat("yyyyMMdd-HH", Locale.US)
    private var letzteAufraeumStunde = ""

    private fun ordner(c: Context): File =
        File(c.applicationContext.createDeviceProtectedStorageContext().filesDir, "aufzeichnung").apply { mkdirs() }

    /** Eine Sekunde anhängen (vom Überwachungsdienst, nach Messzeit). */
    @Synchronized
    fun anhaengen(c: Context, s: Sekunde) {
        puffer.add(s)
        if (puffer.size >= SAMMELN) schreiben(c)
    }

    /** Gesammeltes in die Dateien schreiben (auch beim Beenden der Überwachung und vor dem Lesen). */
    @Synchronized
    fun schreiben(c: Context) {
        if (puffer.isEmpty()) return
        try {
            val dir = ordner(c)
            puffer.groupBy { stunde.format(Date(it.zeitMs)) }.forEach { (h, liste) ->
                File(dir, "$h.csv").appendText(liste.joinToString("\n", postfix = "\n") { it.zeile() })
            }
            val jetzt = stunde.format(Date())
            if (jetzt != letzteAufraeumStunde) {
                letzteAufraeumStunde = jetzt
                aufraeumen(c)
            }
        } catch (e: Exception) {
            Log.e("EpiEye", "Aufzeichnung nicht geschrieben", e)
        }
        puffer.clear()
    }

    /** Stunden löschen, die älter sind als die Einstellung. */
    private fun aufraeumen(c: Context) {
        val stunden = Einstellungen.holen(c).aufzeichnungStunden.coerceIn(6, 168)
        val grenze = stunde.format(Date(System.currentTimeMillis() - stunden * 3_600_000L))
        ordner(c).listFiles()?.forEach { f ->
            if (f.name.endsWith(".csv") && f.name.removeSuffix(".csv") < grenze) f.delete()
        }
    }

    /** Messwerte im Zeitraum [vonMs, bisMs] (Uhrzeit). */
    @Synchronized
    fun lesen(c: Context, vonMs: Long, bisMs: Long): List<Sekunde> {
        schreiben(c)
        val dir = ordner(c)
        val ergebnis = ArrayList<Sekunde>()
        var t = vonMs - vonMs % 3_600_000L - 3_600_000L     // auch die Stunde davor (Zeitzonen-Grenzen)
        val gelesen = HashSet<String>()
        while (t <= bisMs + 3_600_000L) {
            val name = stunde.format(Date(t))
            if (gelesen.add(name)) {
                val f = File(dir, "$name.csv")
                if (f.exists()) f.forEachLine { z -> Sekunde.ausZeile(z)?.let { if (it.zeitMs in vonMs..bisMs) ergebnis.add(it) } }
            }
            t += 3_600_000L
        }
        return ergebnis.sortedBy { it.zeitMs }
    }

    /** Alles löschen (z. B. „Verlauf löschen“ am Handy). */
    @Synchronized
    fun loeschen(c: Context) {
        puffer.clear()
        ordner(c).listFiles()?.forEach { it.delete() }
    }

    /** Ältester gespeicherter Zeitpunkt (ms) – 0 = nichts gespeichert. */
    fun aeltesteStunde(c: Context): Long {
        val n = ordner(c).listFiles()?.map { it.name.removeSuffix(".csv") }?.minOrNull() ?: return 0L
        return try { stunde.parse(n)?.time ?: 0L } catch (_: Exception) { 0L }
    }
}
