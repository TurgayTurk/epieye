package com.example.epiwatch.presentation

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

/**
 * Empfängt auf der Uhr, was die Handy-App schickt:
 *  - geänderte Einstellungen
 *  - Überwachung an/aus
 *  - "bitte alles schicken" (wenn die Handy-App geöffnet wird)
 * Wird vom System gestartet, auch wenn die Uhr-App geschlossen ist.
 */
class HandyEmpfaenger : WearableListenerService() {

    private val hauptThread = Handler(Looper.getMainLooper())

    override fun onDataChanged(ereignisse: DataEventBuffer) {
        for (e in ereignisse) {
            if (e.type != DataEvent.TYPE_CHANGED) continue
            if (e.dataItem.uri.path != Pfade.EINSTELLUNGEN_VOM_HANDY) continue

            val json = DataMapItem.fromDataItem(e.dataItem).dataMap.getString("json") ?: continue
            val app = applicationContext
            // Einstellungen werden auch vom Bildschirm angezeigt → auf dem Haupt-Thread ändern
            hauptThread.post {
                try {
                    Einstellungen.holen(app).uebernehmen(json)
                    Log.i("EpiEye", "Einstellungen vom Handy übernommen")
                } catch (ex: Exception) {
                    Log.e("EpiEye", "Einstellungen vom Handy fehlerhaft", ex)
                }
            }
        }
    }

    override fun onMessageReceived(nachricht: MessageEvent) {
        val app = applicationContext
        Einstellungen.holen(app)   // App-Sprache für Texte
        when (nachricht.path) {
            Pfade.SYNC -> hauptThread.post { Sync.allesSenden(app); Aktivitaeten.senden(app) }

            // Am Handy „Verlauf löschen“ bestätigt → hier löschen (schickt den leeren Verlauf zurück)
            Pfade.PROTOKOLL_LEEREN -> hauptThread.post { Protokoll.leeren(app) }

            // Messdaten exportieren (ZIP ans Handy)
            Pfade.EXPORT -> Export.senden(app, nachricht.sourceNodeId)

            // Sicherung vom Handy einspielen (nach Neuinstallation / neues Gerät)
            Pfade.WIEDERHERSTELLEN -> {
                val text = try {
                    java.util.zip.GZIPInputStream(nachricht.data.inputStream()).bufferedReader().use { it.readText() }
                } catch (e: Exception) { Log.e("EpiEye", "Sicherung nicht lesbar", e); null }
                hauptThread.post {
                    try {
                        val o = org.json.JSONObject(text ?: throw IllegalStateException("leer"))
                        Einstellungen.holen(app).wiederherstellen(o.getJSONObject("einstellungen"))
                        o.optJSONObject("aktivitaeten")?.let { if (it.length() > 0) Aktivitaeten.wiederherstellen(app, it) }
                        Protokoll.schreiben(app, T("Sicherung vom Handy eingespielt (Kontakte, Medikamente, Einstellungen, Kalibrierung, Lern-Beispiele)"), Art.SYSTEM)
                        Sync.allesSenden(app); Aktivitaeten.senden(app)
                    } catch (e: Exception) {
                        Log.e("EpiEye", "Wiederherstellen fehlgeschlagen", e)
                        Protokoll.schreiben(app, T("Sicherung einspielen fehlgeschlagen: {0}", e.message ?: e.javaClass.simpleName), Art.SYSTEM)
                    }
                }
            }

            // Aktivitäten-Bibliothek
            Pfade.AKTIV -> {
                val befehl = String(nachricht.data, Charsets.UTF_8)
                hauptThread.post { Aktivitaeten.befehl(app, befehl) }
            }

            // Kalibrieren vom Handy aus
            Pfade.KALIB -> {
                val befehl = String(nachricht.data, Charsets.UTF_8)
                hauptThread.post { Kalibrator.befehl(app, befehl) }
            }

            // Am Handy „Genommen“ / „Später“ gedrückt
            Pfade.MED_AKTION -> {
                val teile = String(nachricht.data, Charsets.UTF_8).split("|")
                val id = teile.getOrNull(1)?.toLongOrNull() ?: return
                val geplant = teile.getOrNull(2)?.toLongOrNull() ?: return
                hauptThread.post {
                    when (teile[0]) {
                        "genommen" -> MedPlaner.genommen(app, id, geplant)
                        "spaeter" -> MedPlaner.spaeter(app, id, geplant)
                    }
                }
            }

            Pfade.UEBERWACHUNG -> {
                val an = String(nachricht.data, Charsets.UTF_8) == "an"
                hauptThread.post {
                    try {
                        UeberwachungsDienst.senden(
                            app,
                            if (an) UeberwachungsDienst.AKTION_START else UeberwachungsDienst.AKTION_STOPP
                        )
                    } catch (ex: Exception) {
                        // Android erlaubt das Starten aus dem Hintergrund nicht immer
                        Log.w("EpiEye", "Überwachung vom Handy nicht startbar", ex)
                        Protokoll.schreiben(app, T("Start vom Handy nicht möglich – bitte auf der Uhr starten"), Art.SYSTEM)
                    }
                    Sync.einstellungenSenden(app)
                }
            }
        }
    }
}
