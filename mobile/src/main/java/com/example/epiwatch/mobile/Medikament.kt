package com.example.epiwatch.mobile

import org.json.JSONArray
import org.json.JSONObject

/**
 * Ein Medikament (wie auf der Uhr). Die Uhr plant und zeigt die Erinnerungen,
 * das Handy bearbeitet nur die Liste.
 *
 * @param zeiten  Minuten seit Mitternacht
 * @param tage    Bitmaske Mo = 1 … So = 64, 127 = täglich
 * @param hinweis 0 Egal · 1 Nüchtern · 2 Zum Essen · 3 Nach dem Essen
 */
data class Medikament(
    val id: Long = System.currentTimeMillis(),
    val name: String = "",
    val zeiten: List<Int> = listOf(8 * 60),
    val tage: Int = TAEGLICH,
    val hinweis: Int = 0,
    val notiz: String = "",
    val aktiv: Boolean = true
) {
    companion object {
        const val TAEGLICH = 127
        val HINWEISE = listOf(N("Egal"), N("Nüchtern"), N("Zum Essen"), N("Nach d. Essen"))
        val HINWEISE_LANG = listOf("", N("Nüchtern (vor dem Essen)"), N("Zum Essen"), N("Nach dem Essen"))
        val TAGE_KURZ = listOf(N("Mo"), N("Di"), N("Mi"), N("Do"), N("Fr"), N("Sa"), N("So"))

        fun ausJson(o: JSONObject): Medikament {
            val z = o.optJSONArray("zeiten") ?: JSONArray()
            return Medikament(
                id = o.optLong("id", System.currentTimeMillis()),
                name = o.optString("name"),
                zeiten = (0 until z.length()).map { z.getInt(it) }.sorted(),
                tage = o.optInt("tage", TAEGLICH),
                hinweis = o.optInt("hinweis", 0).coerceIn(0, 3),
                notiz = o.optString("notiz"),
                aktiv = o.optBoolean("aktiv", true)
            )
        }

        fun zeitText(minuten: Int): String = "%02d:%02d".format(minuten / 60, minuten % 60)
    }

    fun alsJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name)
        .put("zeiten", JSONArray().apply { zeiten.forEach { put(it) } })
        .put("tage", tage).put("hinweis", hinweis).put("notiz", notiz).put("aktiv", aktiv)

    val zeitenText: String get() = if (zeiten.isEmpty()) T("ohne feste Zeit") else zeiten.joinToString(", ") { zeitText(it) }
    val ohneZeit: Boolean get() = zeiten.isEmpty()

    /** Einnahme-Hinweis ausführlich, in der App-Sprache ("" bei „Egal“). */
    fun hinweisLang(): String = HINWEISE_LANG[hinweis].let { if (it.isBlank()) "" else T(it) }

    val tageText: String
        get() = if (zeiten.isEmpty()) T("keine Erinnerung") else when (tage) {
            TAEGLICH -> T("täglich")
            31 -> T("Mo–Fr")
            96 -> T("Sa–So")
            0 -> T("nie")
            else -> TAGE_KURZ.filterIndexed { i, _ -> tage and (1 shl i) != 0 }.joinToString(" ") { T(it) }
        }
}
