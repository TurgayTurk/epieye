package com.example.epiwatch.presentation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Startet die Überwachung nach einem Neustart der Uhr (oder nach einem App-Update)
 * automatisch wieder – aber nur, wenn sie vorher eingeschaltet war.
 *
 * LOCKED_BOOT_COMPLETED kommt direkt nach dem Hochfahren, noch VOR der PIN-Eingabe („Direct Boot“).
 * BOOT_COMPLETED kommt erst nach der PIN-Eingabe – dann läuft die Überwachung meist schon.
 */
class NeustartEmpfaenger : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Einstellungen.holen(context)   // setzt die App-Sprache für die Texte unten
        val text = when (intent.action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> T("Uhr neu gestartet – Überwachung läuft schon vor der PIN-Eingabe")
            Intent.ACTION_BOOT_COMPLETED ->
                if (Waechter.laeuft) T("Uhr entsperrt – Überwachung läuft weiter")
                else T("Uhr neu gestartet – Überwachung wird fortgesetzt")
            Intent.ACTION_MY_PACKAGE_REPLACED -> T("App aktualisiert – Überwachung wird fortgesetzt")
            UeberwachungsDienst.AKTION_PRUEFEN -> {
                // Wächter: Dienst (neu) starten, falls er laufen soll – er plant den nächsten Wächter selbst
                if (Einstellungen.holen(context).ueberwachungAn) {
                    try {
                        UeberwachungsDienst.senden(context, UeberwachungsDienst.AKTION_PRUEFEN)
                    } catch (e: Exception) {
                        Log.e("EpiEye", "Wächter: Überwachung nicht startbar", e)
                    }
                }
                return
            }
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
                MedPlaner.planen(context)      // Uhrzeit/Zeitzone geändert → Erinnerungen neu planen
                return
            }
            else -> return
        }

        // Medikamenten-Erinnerungen immer neu planen – auch wenn die Überwachung aus ist
        MedPlaner.planen(context)

        if (Einstellungen.holen(context).ueberwachungAn) {
            Log.i("EpiEye", text)
            Protokoll.schreiben(context, text, Art.UEBERWACHUNG)
            if (intent.action == Intent.ACTION_BOOT_COMPLETED && Waechter.laeuft) return
            try {
                UeberwachungsDienst.senden(context, UeberwachungsDienst.AKTION_START)
            } catch (e: Exception) {
                Log.e("EpiEye", "Überwachung konnte nicht gestartet werden", e)
            }
        }
    }
}
