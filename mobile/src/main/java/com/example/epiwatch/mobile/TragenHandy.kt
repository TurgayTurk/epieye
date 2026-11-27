package com.example.epiwatch.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * „Uhr wieder anlegen?“ am Handy: Die Uhr liegt seit „Erinnern nach“ Minuten abgenommen (nicht am Ladegerät),
 * EpiEye pausiert so lange. Auf der abgelegten Uhr sähe die Erinnerung niemand – deshalb hier.
 * Wird die Uhr wieder getragen, schickt sie „getragen“ und die Erinnerung verschwindet.
 */
object TragenHandy {
    private const val KANAL = "tragen"
    private const val ID = 7301

    /** Nachricht der Uhr: "erinnern|Minuten" oder "getragen". */
    fun melden(c: Context, text: String) {
        I18n.laden(c)
        val nm = c.getSystemService(NotificationManager::class.java)
        if (text == "getragen") { nm.cancel(ID); return }
        val minuten = text.substringAfter("|", "").toIntOrNull() ?: 0
        nm.createNotificationChannel(
            NotificationChannel(KANAL, T("Uhr nicht getragen"), NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) }
        )
        val oeffnen = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val inhalt = T("EpiEye pausiert seit {0} min, weil die Uhr nicht getragen wird – ohne Uhr keine Anfallserkennung.", minuten)
        val n = Notification.Builder(c, KANAL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("⌚ " + T("Uhr wieder anlegen?"))
            .setContentText(inhalt)
            .setStyle(Notification.BigTextStyle().bigText(inhalt))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(oeffnen)
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(ID, n)
        } catch (e: SecurityException) {
            Log.w("EpiEye", "Benachrichtigungen am Handy nicht erlaubt", e)
        }
    }
}
