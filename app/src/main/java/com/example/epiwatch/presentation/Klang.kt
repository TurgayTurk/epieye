package com.example.epiwatch.presentation

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Töne für Erinnerungen und Alarm – zusätzlich zur Vibration.
 *
 * Die Töne 1–4 erzeugt die Uhr selbst (keine Klangdatei nötig → klappt immer, auch vor der ersten PIN).
 * „Weckton (Uhr)“ ist der eingestellte Wecker-Klang der Uhr.
 * Gespielt wird auf dem Wecker-Kanal: Lautstärke = Wecker-Lautstärke der Uhr.
 */
object Klang {
    val NAMEN_DE = listOf(N("Aus"), N("Piepton"), N("Doppelton"), N("Glocke"), N("Sirene"), N("Weckton (Uhr)"))
    val NAMEN: List<String> get() = NAMEN_DE.map { T(it) }

    private val haupt = Handler(Looper.getMainLooper())

    /** Einmal kurz spielen (z. B. bei jeder Erinnerung oder jedem Countdown-Schritt). */
    fun spielen(c: Context, auswahl: Int, dauerMs: Int = 1200) {
        when (auswahl) {
            1 -> ton(ToneGenerator.TONE_PROP_BEEP, dauerMs)
            2 -> ton(ToneGenerator.TONE_PROP_BEEP2, dauerMs)
            3 -> ton(ToneGenerator.TONE_CDMA_PIP, dauerMs)
            4 -> ton(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, dauerMs)
            5 -> weckton(c, dauerMs)
            else -> {}
        }
    }

    // ---------- Signale für die Kalibrierung (ohne aufs Display schauen zu müssen) ----------

    /** Durchlauf beginnt: ein langer Piepton. */
    fun kalibStart() = ton(ToneGenerator.TONE_PROP_BEEP, 350)

    /** Durchlauf zu Ende: zwei Pieptöne. */
    fun kalibEnde() = ton(ToneGenerator.TONE_PROP_BEEP2, 600)

    /** Leiser, kurzer Tick (letzte Sekunden vor dem Start). */
    fun kalibTick() = ton(ToneGenerator.TONE_DTMF_1, 80)

    private fun ton(art: Int, dauerMs: Int) {
        try {
            val t = ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME)
            t.startTone(art, dauerMs)
            haupt.postDelayed({ t.release() }, dauerMs + 200L)
        } catch (e: Exception) {
            Log.w("EpiEye", "Ton nicht möglich", e)
        }
    }

    private fun weckton(c: Context, dauerMs: Int) {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val r = RingtoneManager.getRingtone(c.applicationContext, uri)
            if (r == null) { ton(ToneGenerator.TONE_CDMA_PIP, dauerMs); return }
            r.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            r.play()
            haupt.postDelayed({ r.stop() }, dauerMs.toLong().coerceAtLeast(1500L))
        } catch (e: Exception) {
            // z. B. vor der ersten PIN nicht lesbar → selbst erzeugter Ton
            ton(ToneGenerator.TONE_CDMA_PIP, dauerMs)
        }
    }

    /** Ist die Wecker-Lautstärke auf 0? Dann hört man nichts – Hinweis anzeigen. */
    fun stumm(c: Context): Boolean =
        c.getSystemService(AudioManager::class.java)?.getStreamVolume(AudioManager.STREAM_ALARM) == 0
}
