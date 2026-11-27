package com.example.epiwatch.presentation

import android.content.Context
import android.util.Log

/**
 * Hält Abstürze fest, damit wir sie im Protokoll sehen – auch wenn kein PC angeschlossen ist.
 * Beim Absturz wird sofort (commit) gespeichert; beim nächsten Start landet der Text im Protokoll.
 */
object Absturz {
    private var eingerichtet = false

    fun einrichten(context: Context) {
        val app = context.applicationContext
        nachtragen(app)
        if (eingerichtet) return
        eingerichtet = true
        val vorher = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, fehler ->
            try {
                val text = (if (Speicher.entsperrt(app)) T("Absturz") else T("Absturz (Uhr gesperrt)")) + ": " +
                    fehler.javaClass.simpleName + ": " + (fehler.message ?: "") +
                    fehler.stackTrace.take(4).joinToString("") { " ← ${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                Speicher.prefs(app, "absturz").edit()
                    .putString("text", text).putLong("zeit", System.currentTimeMillis()).commit()
            } catch (e: Exception) {
                Log.e("EpiEye", "Absturz konnte nicht gespeichert werden", e)
            }
            vorher?.uncaughtException(thread, fehler)
        }
    }

    /** Gespeicherten Absturz ins Protokoll übernehmen. */
    private fun nachtragen(app: Context) {
        val p = Speicher.prefs(app, "absturz")
        val text = p.getString("text", null) ?: return
        p.edit().clear().apply()
        Protokoll.schreiben(app, text, Art.SYSTEM)
    }
}
