package com.example.epiwatch.mobile

import android.util.Log
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

/**
 * Wird vom System gestartet, sobald die Uhr eine Nachricht schickt –
 * auch wenn die Handy-App gerade nicht geöffnet ist.
 */
class UhrEmpfaenger : WearableListenerService() {

    /** Die Uhr schickt die Messdaten (ZIP) über einen Kanal. */
    override fun onChannelOpened(kanal: ChannelClient.Channel) {
        if (kanal.path == Pfade.EXPORT_DATEI) Export.empfangen(this, kanal)
    }

    override fun onMessageReceived(nachricht: MessageEvent) {
        val json = String(nachricht.data, Charsets.UTF_8)
        Log.i("EpiEye", "Nachricht von der Uhr: ${nachricht.path}")

        when (nachricht.path) {
            Pfade.NOTRUF ->
                NotrufDienst.starten(this, NotrufAblauf.AKTION_NOTRUF, json, nachricht.sourceNodeId)
            Pfade.ENTWARNUNG ->
                NotrufDienst.starten(this, NotrufAblauf.AKTION_ENTWARNUNG, json, nachricht.sourceNodeId)
            Pfade.MED_ERINNERUNG -> MedHandy.zeigen(this, json, nachricht.sourceNodeId)
            Pfade.MED_ERLEDIGT -> MedHandy.entfernen(this, json)
            Pfade.TRAGEN -> TragenHandy.melden(this, json)
            Pfade.EXPORT_FEHLER -> Export.fehlerVonUhr(json)
            Pfade.MED_SMS -> try {
                val o = org.json.JSONObject(json)
                NotrufAblauf.einzelSms(this, o.getString("nummer"), o.getString("text"), o.optString("name"))
            } catch (e: Exception) {
                Log.e("EpiEye", "SMS „verpasst“ fehlerhaft", e)
            }
        }
    }
}
