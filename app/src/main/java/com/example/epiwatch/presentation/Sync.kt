package com.example.epiwatch.presentation

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import org.json.JSONArray

/**
 * Schickt Einstellungen und Protokoll der Uhr an die Handy-App.
 * Benutzt "Datenobjekte" (DataClient): Ist das Handy gerade nicht verbunden,
 * werden sie automatisch nachgeliefert, sobald es wieder da ist.
 */
object Sync {
    private const val PROTOKOLL_EINTRAEGE = 200     // so viele Einträge sieht das Handy

    private val handler = Handler(Looper.getMainLooper())
    private var ctx: Context? = null

    private val einstellungenAufgabe = Runnable { ctx?.let { einstellungenJetzt(it) } }
    private val protokollAufgabe = Runnable { ctx?.let { protokollJetzt(it) } }

    /** Kurz sammeln (viele Änderungen hintereinander → nur eine Übertragung). */
    fun einstellungenSenden(context: Context) {
        ctx = context.applicationContext
        handler.removeCallbacks(einstellungenAufgabe)
        handler.postDelayed(einstellungenAufgabe, 500)
    }

    fun protokollSenden(context: Context) {
        ctx = context.applicationContext
        handler.removeCallbacks(protokollAufgabe)
        handler.postDelayed(protokollAufgabe, 1500)
    }

    fun allesSenden(context: Context) {
        einstellungenSenden(context)
        protokollSenden(context)
    }

    private fun einstellungenJetzt(c: Context) {
        try {
            val anfrage = PutDataMapRequest.create(Pfade.EINSTELLUNGEN).apply {
                dataMap.putString("json", Einstellungen.holen(c).alsJson())
                dataMap.putLong("zeit", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(c).putDataItem(anfrage)
        } catch (e: Exception) {
            Log.e("EpiEye", "Einstellungen konnten nicht ans Handy gesendet werden", e)
        }
    }

    private fun protokollJetzt(c: Context) {
        try {
            Protokoll.vorbereiten(c)
            val liste = JSONArray()
            for (e in Protokoll.eintraege.takeLast(PROTOKOLL_EINTRAEGE)) {
                liste.put(Protokoll.alsJson(e))
            }
            val anfrage = PutDataMapRequest.create(Pfade.PROTOKOLL).apply {
                dataMap.putString("json", liste.toString())
                dataMap.putLong("zeit", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(c).putDataItem(anfrage)
        } catch (e: Exception) {
            Log.e("EpiEye", "Protokoll konnte nicht ans Handy gesendet werden", e)
        }
    }
}
