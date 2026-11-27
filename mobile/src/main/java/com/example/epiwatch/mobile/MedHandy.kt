package com.example.epiwatch.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.wearable.Wearable
import org.json.JSONObject

/**
 * Medikamenten-Erinnerung am Handy – ein Spiegel der Erinnerung auf der Uhr.
 * Die Uhr plant und entscheidet; das Handy zeigt nur an und schickt „Genommen“ / „Später“ zurück.
 */
object MedHandy {
    private const val KANAL = "medikamente"
    const val AKTION = "com.example.epiwatch.mobile.MED_AKTION"
    const val EXTRA_WAS = "was"          // "genommen" / "spaeter"
    const val EXTRA_ID = "id"
    const val EXTRA_GEPLANT = "geplant"
    const val EXTRA_KNOTEN = "knoten"

    const val EXTRA_TAB = "tab"

    private fun notifId(id: Long, geplant: Long) = ((id xor geplant) and 0x7FFFFFF).toInt() + 5000

    /** Offene Erinnerungen am Handy (für die Anzeige im Tab 💊). Wird hochgezählt, damit die Anzeige neu liest. */
    var stand by mutableIntStateOf(0)
    private fun offenPrefs(c: Context) = c.getSharedPreferences("med_offen", Context.MODE_PRIVATE)

    data class Offen(val id: Long, val geplant: Long, val name: String, val text: String, val knoten: String)

    fun offene(c: Context): List<Offen> = offenPrefs(c).all.values.mapNotNull { v ->
        try {
            val o = JSONObject(v as String)
            Offen(o.optLong("id"), o.optLong("geplant"), o.optString("name"), o.optString("text"), o.optString("knoten"))
        } catch (_: Exception) { null }
    }.sortedBy { it.geplant }

    private fun offenEntfernen(c: Context, id: Long, geplant: Long) {
        offenPrefs(c).edit().remove("$id|$geplant").apply()
        stand++
    }

    /** „Genommen“ / „Später“ – aus der Benachrichtigung oder aus der App – an die Uhr schicken. */
    fun aktion(c: Context, was: String, id: Long, geplant: Long, knoten: String?) {
        abbrechen(c, id, geplant)
        val daten = "$was|$id|$geplant".toByteArray(Charsets.UTF_8)
        val app = c.applicationContext
        val nachrichten = Wearable.getMessageClient(app)
        if (!knoten.isNullOrBlank()) {
            nachrichten.sendMessage(knoten, Pfade.MED_AKTION, daten)
        } else {
            Wearable.getNodeClient(app).connectedNodes.addOnSuccessListener { liste ->
                for (k in liste) nachrichten.sendMessage(k.id, Pfade.MED_AKTION, daten)
            }
        }
    }

    fun zeigen(c: Context, json: String, uhrKnoten: String) {
        val o = try { JSONObject(json) } catch (_: Exception) { return }
        I18n.laden(c)
        val id = o.optLong("id")
        val geplant = o.optLong("geplant")
        offenPrefs(c).edit().putString("$id|$geplant", o.put("knoten", uhrKnoten).toString()).apply()
        stand++
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(KANAL, T("Medikamente"), NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
            }
        )
        fun knopf(was: String, code: Int) = PendingIntent.getBroadcast(
            c, notifId(id, geplant) + code,
            Intent(c, MedAktionEmpfaenger::class.java).setAction(AKTION)
                .putExtra(EXTRA_WAS, was).putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_GEPLANT, geplant).putExtra(EXTRA_KNOTEN, uhrKnoten),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        // Antippen öffnet die App im Tab 💊 – dort stehen „Genommen ✓“ / „Später“ als große Knöpfe
        val oeffnen = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java).putExtra(EXTRA_TAB, 4)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(c, KANAL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("💊 " + o.optString("name"))
            .setContentText(o.optString("text"))
            .setStyle(Notification.BigTextStyle().bigText(o.optString("text") + "\n" + T("Antippen zum Bestätigen")))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(oeffnen)
            .addAction(Notification.Action.Builder(null, T("Genommen ✓"), knopf("genommen", 1)).build())
            .addAction(Notification.Action.Builder(null, T("Später"), knopf("spaeter", 2)).build())
            .build()
        try {
            nm.notify(notifId(id, geplant), n)
        } catch (e: SecurityException) {
            Log.w("EpiEye", "Benachrichtigungen am Handy nicht erlaubt", e)
        }
    }

    /** Auf der Uhr erledigt (genommen, später, verpasst) → hier entfernen. Text: "id|geplant". */
    fun entfernen(c: Context, text: String) {
        val teile = text.split("|")
        val id = teile.getOrNull(0)?.toLongOrNull() ?: return
        val geplant = teile.getOrNull(1)?.toLongOrNull() ?: return
        abbrechen(c, id, geplant)
    }

    fun abbrechen(c: Context, id: Long, geplant: Long) {
        c.getSystemService(NotificationManager::class.java).cancel(notifId(id, geplant))
        offenEntfernen(c, id, geplant)
    }
}

/** „Genommen ✓“ / „Später“ am Handy gedrückt → an die Uhr schicken (die Uhr führt das Protokoll). */
class MedAktionEmpfaenger : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val was = intent.getStringExtra(MedHandy.EXTRA_WAS) ?: return
        val id = intent.getLongExtra(MedHandy.EXTRA_ID, 0)
        val geplant = intent.getLongExtra(MedHandy.EXTRA_GEPLANT, 0)
        MedHandy.aktion(context, was, id, geplant, intent.getStringExtra(MedHandy.EXTRA_KNOTEN))
    }
}
