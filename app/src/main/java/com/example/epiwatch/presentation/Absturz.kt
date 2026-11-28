package com.example.epiwatch.presentation

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Startet vor allem anderen (auch vor der ersten PIN-Eingabe) – damit der Absturz-Fänger jeden Fehler sieht. */
class EpiApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Absturz.fangen(this)
    }
}

/**
 * Hält Abstürze und unerwartete Beendigungen im Verlauf fest – ohne PC und ohne `adb logcat`.
 *
 * - [fangen] (in [EpiApp]): Java/Kotlin-Fehler → vollständiger Bericht (Ursachen-Kette, eigene Code-Zeilen) wird sofort
 *   gespeichert (commit), weil der Prozess danach stirbt.
 * - [einrichten] (MainActivity, Überwachungsdienst): Bericht vom letzten Mal in den Verlauf übernehmen und bei Android
 *   nachfragen, ob die App seit dem letzten Start anders beendet wurde (eingefroren/ANR, vom System beendet, Absturz im
 *   System-Code) – das sieht ein normaler Absturz-Fänger nie.
 */
object Absturz {
    private const val TAG = "EpiEye"
    private var gefangen = false
    private var nachgetragen = false

    fun fangen(context: Context) {
        if (gefangen) return
        gefangen = true
        val app = context.applicationContext
        val vorher = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, fehler ->
            try {
                val gesperrt = !Speicher.entsperrt(app)
                Speicher.prefs(app, "absturz").edit()
                    .putString("bericht", "[${thread.name}] " + bericht(fehler))
                    .putBoolean("gesperrt", gesperrt)
                    .putLong("zeit", System.currentTimeMillis())
                    .putLong("letzter", System.currentTimeMillis())
                    .commit()
            } catch (e: Throwable) {
                Log.e(TAG, "Absturz konnte nicht gespeichert werden", e)
            }
            vorher?.uncaughtException(thread, fehler)
        }
    }

    fun einrichten(context: Context) {
        val app = context.applicationContext
        fangen(app)
        if (nachgetragen) return
        nachgetragen = true
        try { nachtragen(app) } catch (e: Throwable) { Log.e(TAG, "Absturz nachtragen", e) }
        try { beendigungen(app) } catch (e: Throwable) { Log.e(TAG, "Beendigungen lesen", e) }
    }

    /** Fehler als Text: Art, Meldung, Ursachen; je Stufe die obersten Zeilen und alle Zeilen aus EpiEye. */
    fun bericht(f: Throwable): String {
        val sb = StringBuilder()
        var e: Throwable? = f
        var stufe = 0
        while (e != null && stufe < 4) {
            if (stufe > 0) sb.append("\nCaused by: ")
            sb.append(e.javaClass.name.substringAfterLast('.')).append(": ").append(e.message ?: "")
            e.stackTrace.withIndex()
                .filter { it.index < 2 || it.value.className.startsWith("com.example.epiwatch") }
                .take(8)
                .forEach { (_, s) ->
                    sb.append("\n  at ").append(s.className.substringAfterLast('.')).append('.').append(s.methodName)
                        .append(" (").append(s.fileName ?: "?").append(':').append(s.lineNumber).append(')')
                }
            val naechste = e.cause
            e = if (naechste === e) null else naechste
            stufe++
        }
        return sb.toString().take(2500)
    }

    private fun uhrzeit(ms: Long) = SimpleDateFormat("dd.MM. HH:mm:ss", Locale.GERMANY).format(Date(ms))

    /** Gespeicherten Absturz-Bericht in den Verlauf übernehmen. */
    private fun nachtragen(app: Context) {
        val p = Speicher.prefs(app, "absturz")
        val bericht = p.getString("bericht", null) ?: return
        val titel = if (p.getBoolean("gesperrt", false)) T("Absturz (Uhr gesperrt)") else T("Absturz")
        val zeit = p.getLong("zeit", 0L)
        p.edit().remove("bericht").remove("gesperrt").remove("zeit").apply()
        Protokoll.schreiben(app, "⚠ $titel · ${uhrzeit(zeit)}\n$bericht", Art.SYSTEM)
    }

    /** Unerwartete Beendigungen seit dem letzten Start (Android 11+). */
    private fun beendigungen(app: Context) {
        val p = Speicher.prefs(app, "absturz")
        val am = app.getSystemService(ActivityManager::class.java) ?: return
        val liste = am.getHistoricalProcessExitReasons(null, 0, 16)
        val neueste = liste.maxOfOrNull { it.timestamp } ?: 0L
        val seit = p.getLong("beendet_bis", -1L)
        p.edit().putLong("beendet_bis", maxOf(neueste, seit)).apply()
        if (seit < 0) return          // erster Start mit dieser Funktion: alte Einträge nicht melden
        val letzterAbsturz = p.getLong("letzter", 0L)
        for (i in liste.filter { it.timestamp > seit }.sortedBy { it.timestamp }) {
            val text = beschreiben(i, letzterAbsturz) ?: continue
            Protokoll.schreiben(app, "⚠ " + text, Art.SYSTEM)
        }
    }

    private fun beschreiben(i: ApplicationExitInfo, letzterAbsturz: Long): String? {
        val wichtig = i.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE   // Überwachung/Alarm lief
        val grund = when (i.reason) {
            ApplicationExitInfo.REASON_ANR -> T("App eingefroren (ANR)")
            ApplicationExitInfo.REASON_CRASH ->
                if (kotlin.math.abs(i.timestamp - letzterAbsturz) < 15_000) return null   // schon als Bericht da
                else T("Absturz ohne Bericht")
            ApplicationExitInfo.REASON_CRASH_NATIVE -> T("Absturz im System-Code (native)")
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> T("Start fehlgeschlagen")
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> T("Vom System beendet: zu hoher Akku-/Prozessorverbrauch")
            ApplicationExitInfo.REASON_LOW_MEMORY -> if (wichtig) T("Vom System beendet: Speicher knapp") else return null
            ApplicationExitInfo.REASON_SIGNALED, ApplicationExitInfo.REASON_OTHER,
            ApplicationExitInfo.REASON_DEPENDENCY_DIED -> if (wichtig) T("Vom System beendet") else return null
            ApplicationExitInfo.REASON_PERMISSION_CHANGE -> T("Beendet, weil eine Berechtigung geändert wurde")
            else -> return null      // selbst beendet, vom Benutzer, Update, Neustart …
        }
        val sb = StringBuilder(T("App wurde beendet: {0}", grund)).append(" · ").append(uhrzeit(i.timestamp))
        i.description?.takeIf { it.isNotBlank() }?.let { sb.append("\n").append(it.take(300)) }
        if (i.reason == ApplicationExitInfo.REASON_ANR) anrSpur(i)?.let { sb.append("\n").append(it) }
        return sb.toString()
    }

    /** Bei ANR: die obersten Zeilen des Haupt-Threads (wo die App hing). */
    private fun anrSpur(i: ApplicationExitInfo): String? = try {
        i.traceInputStream?.bufferedReader()?.use { r ->
            val zeilen = r.readLines()
            val start = zeilen.indexOfFirst { it.startsWith("\"main\"") }
            if (start < 0) null
            else zeilen.drop(start + 1).takeWhile { it.isNotBlank() }
                .filter { it.trimStart().startsWith("at ") }
                .take(10).joinToString("\n") { "  " + it.trim() }.take(1500)
        }
    } catch (_: Throwable) { null }
}
