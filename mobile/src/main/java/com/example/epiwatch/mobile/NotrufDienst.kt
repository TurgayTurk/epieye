package com.example.epiwatch.mobile

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat

/**
 * Vordergrund-Dienst: sorgt dafür, dass Android die App nicht beendet,
 * während SMS und Anrufe nacheinander abgearbeitet werden.
 * Zeigt dabei eine Benachrichtigung "EpiEye-Notruf läuft".
 */
class NotrufDienst : Service() {

    companion object {
        private const val KANAL = "notruf"

        fun starten(context: Context, aktion: String, json: String, uhrKnoten: String) {
            val intent = Intent(context, NotrufDienst::class.java)
                .setAction(aktion)
                .putExtra("json", json)
                .putExtra("uhr", uhrKnoten)
            try {
                context.startForegroundService(intent)
            } catch (e: Exception) {
                // Android erlaubt den Dienst gerade nicht (z. B. Akku-Optimierung an)
                // → Notruf trotzdem direkt ausführen
                Log.w("EpiEye", "Vordergrund-Dienst nicht erlaubt – führe direkt aus", e)
                NotrufAblauf.ausfuehren(context, aktion, json, uhrKnoten)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        I18n.laden(this)
        try {
            vordergrundStarten()
        } catch (e: Exception) {
            Log.w("EpiEye", "Benachrichtigung konnte nicht angezeigt werden", e)
        }
        NotrufAblauf.ausfuehren(
            this,
            intent?.action,
            intent?.getStringExtra("json"),
            intent?.getStringExtra("uhr")
        ) { stopSelf() }
        return START_NOT_STICKY
    }

    private fun vordergrundStarten() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(KANAL, T("Notruf"), NotificationManager.IMPORTANCE_HIGH)
        )
        val benachrichtigung = NotificationCompat.Builder(this, KANAL)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(T("EpiEye-Notruf läuft"))
            .setContentText(T("SMS und Anrufe an deine Notfallkontakte"))
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, benachrichtigung, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, benachrichtigung)
        }
    }
}
