package com.example.epiwatch.presentation

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Art eines Protokolleintrags – für Filter und Farben. */
enum class Art { UEBERWACHUNG, VERDACHT, ALARM, NOTRUF, STANDORT, SMS, ANRUF, ENTWARNUNG, SYSTEM, MEDIKAMENT }

/** Art eines Notruf-Ereignisses aus seiner Kennung (siehe [Code]). */
fun artVonCode(code: String): Art = when {
    code.startsWith("SMS") -> Art.SMS
    code.startsWith("ANRUF") || code == Code.ANGENOMMEN || code == Code.NICHT_ERREICHT || code == Code.ALLE_ANGERUFEN -> Art.ANRUF
    code == Code.STANDORT -> Art.STANDORT
    code == Code.ENTWARNUNG -> Art.ENTWARNUNG
    else -> Art.NOTRUF
}

/**
 * Dauerhaftes Protokoll mit genauer Uhrzeit.
 *
 * Zusammengehörige Einträge (Verdacht → Alarm → SMS → Anrufe → Entwarnung) bekommen dieselbe
 * "gruppe" (= Startzeit des Verdachts). So zeigt der Verlauf sie als eine aufklappbare Karte.
 * Messwerte (Stärke, Rhythmus, Verlauf Sekunde für Sekunde) stehen als JSON in "werte".
 */
object Protokoll {

    data class Eintrag(
        val zeit: Long,
        val text: String,
        val art: Art = Art.SYSTEM,
        val gruppe: Long = 0,
        val werte: String = "",
        /** Feste Kennung (siehe [Code]) – für die Logik, unabhängig von der Sprache. */
        val code: String = ""
    ) {
        val uhrzeit: String get() = SimpleDateFormat("dd.MM. HH:mm:ss", Locale.GERMANY).format(Date(zeit))
    }

    private const val MAX_EINTRAEGE = 800

    /** Älteste Einträge zuerst, neueste am Ende. */
    val eintraege = mutableStateListOf<Eintrag>()

    private var prefs: SharedPreferences? = null

    // Laufende Gruppe (Verdacht/Alarm); 0 = keine
    private var gruppe = 0L
    private var gruppeEnde = Long.MAX_VALUE

    @Synchronized
    private fun laden(context: Context) {
        if (prefs != null) return
        val p = Speicher.prefs(context, "protokoll")     // auch vor der ersten PIN-Eingabe lesbar
        prefs = p
        try {
            val liste = JSONArray(p.getString("eintraege", "[]"))
            for (i in 0 until liste.length()) {
                val o = liste.getJSONObject(i)
                val text = o.getString("x")
                val art = try { Art.valueOf(o.optString("a")) } catch (_: Exception) { Art.SYSTEM }
                eintraege.add(Eintrag(o.getLong("t"), text, art, o.optLong("g", 0), o.optString("w", ""), o.optString("c", "")))
            }
        } catch (_: Exception) {
        }
    }

    /** Für die Anzeige: lädt das gespeicherte Protokoll, falls noch nicht geschehen. */
    fun vorbereiten(context: Context) = laden(context)

    /** Ab jetzt gehören alle Einträge zu einer neuen Gruppe (Verdacht beginnt). */
    fun gruppeStarten() {
        gruppe = System.currentTimeMillis()
        gruppeEnde = Long.MAX_VALUE
    }

    /** Gruppe schließen – optional erst später (damit z. B. verspätete SMS-Zustellungen noch dazugehören). */
    fun gruppeBeenden(nachMs: Long = 0) {
        gruppeEnde = System.currentTimeMillis() + nachMs
    }

    /** @param code feste Kennung (siehe [Code]); leer = keine */
    fun schreiben(context: Context, text: String, art: Art, werte: String = "", code: String = "") {
        laden(context)
        val jetzt = System.currentTimeMillis()
        if (gruppe != 0L && jetzt > gruppeEnde) gruppe = 0L
        eintraege.add(Eintrag(jetzt, text, art, gruppe, werte, code))
        while (eintraege.size > MAX_EINTRAEGE) eintraege.removeAt(0)
        speichern()
        Sync.protokollSenden(context)
    }

    fun leeren(context: Context) {
        laden(context)
        eintraege.clear()
        speichern()
        Sync.protokollSenden(context)
    }

    fun alsJson(e: Eintrag): JSONObject =
        JSONObject().put("t", e.zeit).put("x", e.text).put("a", e.art.name).put("g", e.gruppe).put("w", e.werte).put("c", e.code)

    private fun speichern() {
        val liste = JSONArray()
        for (e in eintraege) liste.put(alsJson(e))
        prefs?.edit()?.putString("eintraege", liste.toString())?.apply()
    }
}
