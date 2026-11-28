package com.example.epiwatch.presentation

import android.content.Context
import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Was ein Beispiel ist: eine Alltags-Bewegung (Fehlalarm) oder ein Anfall bzw. Sturz. */
enum class AktArt { ALLTAG, ANFALL, STURZ }

/**
 * Merkmale eines kurzen Messabschnitts (Beispiel). NaN = unbekannt (z. B. Kalibrierung ohne Schritte) –
 * unbekannte Merkmale zählen beim Vergleich nicht.
 */
data class Merkmale(
    val mittel: Float,      // Ø Stärke (wie die Erkennung)
    val max: Float,         // stärkster Wert
    val hz: Float,          // Ø Rhythmus
    val hzStreu: Float,     // wie sehr der Rhythmus schwankt (Tanzen/Klatschen: Takt; Zucken: wird langsamer)
    val schritte: Float,    // Schritte pro Sekunde
    val lageStreu: Float,   // wie sehr sich die Lage der Uhr ändert
    val lageZ: Float,       // Neigung der Uhr (Schwerkraft entlang der Uhr-Achse z, −100…100)
    val pulsPlus: Float = Float.NaN,  // Ø Puls über dem Ruhepuls (bpm), unbekannt ohne Puls/Ruhepuls
    /** Σ stärkster Wert je Sekunde / Σ Ø je Sekunde: harte Einzelstöße mit Pausen (Anfall, Klatschen) → hoch (v88). */
    val spitz: Float = Float.NaN,
    /** Uhrlage quer (x) und längs (y) – mit [lageZ] die volle Richtung der Schwerkraft (v0.9.12). */
    val lageX: Float = Float.NaN,
    val lageY: Float = Float.NaN,
    /**
     * Unregelmäßigkeit: Streuung ÷ Mittel des stärksten Werts je Sekunde. Gleichmäßig (Klatschen, Gehen, Putzen)
     * ≈ 0,1–0,4, nachgestellte Anfälle 0,43–1,04 (Messung 28.11.2026). Ab „Unregelmäßig ab“ hält Lernen nie zurück.
     */
    val unregel: Float = Float.NaN,
) {
    fun alsJson(): JSONArray = JSONArray().apply {
        for (w in werte()) put(if (w.isNaN()) JSONObject.NULL else ((w * 100f).roundToInt() / 100.0))
    }

    fun werte() = floatArrayOf(mittel, max, hz, hzStreu, schritte, lageStreu, lageZ, pulsPlus, spitz, lageX, lageY, unregel)

    /** Abstand zu einem anderen Abschnitt (je Merkmal auf eine typische Größe bezogen, unbekannte ausgelassen). */
    fun abstand(o: Merkmale): Float {
        val a = werte(); val b = o.werte()
        var summe = 0f; var n = 0
        for (i in a.indices) {
            if (a[i].isNaN() || b[i].isNaN()) continue
            val d = (a[i] - b[i]) / MASSSTAB[i]
            summe += d * d; n++
        }
        // Zu wenig gemeinsame Merkmale → gilt als weit weg
        return if (n < 3) 99f else sqrt(summe / n)
    }

    fun kurz(): String = "Ø %.1f · Max %.1f · %.1f Hz".format(mittel, max, hz) +
        (if (pulsPlus.isNaN()) "" else " · ❤ %+.0f".format(pulsPlus)) +
        (if (unregel.isNaN()) "" else " · ≈%.2f".format(unregel))

    companion object {
        /** Typische Größe je Merkmal – so zählt jedes Merkmal etwa gleich viel. */
        private val MASSSTAB = floatArrayOf(5f, 10f, 1.5f, 1f, 1f, 20f, 40f, 20f, 0.7f, 40f, 40f, 0.25f)

        /** Ruhepuls, solange die Uhr den eigenen noch nicht kennt (Normalbereich 60–100 bpm). */
        const val RUHE_VORLAEUFIG = 70

        fun ausJson(a: JSONArray) = Merkmale(
            f(a, 0), f(a, 1), f(a, 2), f(a, 3), f(a, 4), f(a, 5), f(a, 6), f(a, 7), f(a, 8), f(a, 9), f(a, 10), f(a, 11)
        )
        private fun f(a: JSONArray, i: Int): Float = if (i >= a.length() || a.isNull(i)) Float.NaN else a.optDouble(i).toFloat()

        /** Merkmale aus den Sekunden der laufenden Aufzeichnung. */
        fun aus(sek: List<Aufzeichnung.Sekunde>): Merkmale? {
            if (sek.size < 3) return null
            fun streu(w: List<Float>): Float {
                val m = w.average().toFloat()
                return sqrt(w.sumOf { ((it - m) * (it - m)).toDouble() }.toFloat() / w.size)
            }
            return Merkmale(
                mittel = sek.map { it.fensterMittel }.average().toFloat(),
                max = sek.maxOf { it.max },
                hz = sek.map { it.hz }.average().toFloat(),
                hzStreu = streu(sek.map { it.hz }),
                schritte = sek.map { it.schritte / SCHRITT_FENSTER_S.toFloat() }.average().toFloat(),
                lageStreu = sqrt(streu(sek.map { it.lx.toFloat() }).let { it * it } +
                    streu(sek.map { it.ly.toFloat() }).let { it * it } + streu(sek.map { it.lz.toFloat() }).let { it * it }),
                lageZ = sek.map { it.lz.toFloat() }.average().toFloat(),
                pulsPlus = sek.map { it.puls }.filter { it > 0 }.let { p ->
                    val ruhe = Waechter.ruhePuls.takeIf { it > 0 } ?: RUHE_VORLAEUFIG
                    if (p.isEmpty() || Waechter.pulsTest()) Float.NaN else (p.average() - ruhe).toFloat()
                },
                spitz = sek.sumOf { it.max.toDouble() }.toFloat() / sek.sumOf { it.mittel.toDouble() }.toFloat().coerceAtLeast(0.1f),
                lageX = sek.map { it.lx.toFloat() }.average().toFloat(),
                lageY = sek.map { it.ly.toFloat() }.average().toFloat(),
                unregel = unregelmaessig(sek.map { it.max }),
            )
        }

        /** Streuung ÷ Mittel der stärksten Werte je Sekunde (NaN bei zu wenig Bewegung). */
        fun unregelmaessig(maxJeSek: List<Float>): Float {
            if (maxJeSek.size < 3) return Float.NaN
            val m = maxJeSek.average().toFloat()
            if (m < 1f) return Float.NaN
            return sqrt(maxJeSek.sumOf { ((it - m) * (it - m)).toDouble() }.toFloat() / maxJeSek.size) / m
        }

        /** Merkmale eines Kalibrier-Durchlaufs (nur Stärke und Rhythmus bekannt). */
        fun ausDurchlauf(d: Durchlauf) = Merkmale(d.mittel, d.max, d.hz, Float.NaN, Float.NaN, Float.NaN, Float.NaN)
    }
}

/** Ein gespeichertes Beispiel. [quelle]: F = Fehlalarm benannt, K = Kalibrierung, N = nachgetragen. */
data class Beispiel(
    val id: Long, val name: String, val art: AktArt, val zeit: Long, val quelle: Char, val m: Merkmale,
    /** An welchem Arm die Uhr war: "L", "R" oder "" (unbekannt) – nur zur Information/Auswertung. */
    val arm: String = "",
) {
    fun alsJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("art", art.name)
        .put("zeit", zeit).put("quelle", quelle.toString()).put("m", m.alsJson()).put("arm", arm)

    companion object {
        fun ausJson(o: JSONObject) = Beispiel(
            o.getLong("id"), o.getString("name"),
            try { AktArt.valueOf(o.optString("art", "ALLTAG")) } catch (_: Exception) { AktArt.ALLTAG },
            o.optLong("zeit"), o.optString("quelle", "F").firstOrNull() ?: 'F', Merkmale.ausJson(o.getJSONArray("m")),
            o.optString("arm", "")
        )
    }
}

/**
 * Eigenes Anfall-Profil: eine Lage/Situation, in der (aus Erfahrung) Anfälle kommen, z. B. „im Bett liegend“.
 * Ist die Uhr in dieser Lage (Schwerkraft-Richtung innerhalb [winkel] Grad), gilt eine niedrigere Stärke-Grenze
 * ([prozent] der normalen) und das Lernen unterdrückt dort nichts.
 */
data class Profil(
    val id: Long,
    val name: String,
    /** Richtung der Schwerkraft in Uhr-Koordinaten ×100 (null = noch nicht aufgenommen). */
    val lage: IntArray?,
    val winkel: Int = 30,
    val prozent: Int = 70,
    val notiz: String = "",
    val an: Boolean = true,
) {
    fun alsJson(): JSONObject = JSONObject().put("id", id).put("name", name)
        .put("lage", lage?.let { JSONArray().put(it[0]).put(it[1]).put(it[2]) } ?: JSONObject.NULL)
        .put("winkel", winkel).put("prozent", prozent).put("notiz", notiz).put("an", an)

    /** Winkel (Grad) zwischen dieser Lage und [l] – 999 = unbekannt. */
    fun abstandGrad(l: IntArray): Double {
        val a = lage ?: return 999.0
        val na = kotlin.math.sqrt((a[0] * a[0] + a[1] * a[1] + a[2] * a[2]).toDouble())
        val nb = kotlin.math.sqrt((l[0] * l[0] + l[1] * l[1] + l[2] * l[2]).toDouble())
        if (na < 1 || nb < 1) return 999.0
        val c = ((a[0] * l[0] + a[1] * l[1] + a[2] * l[2]) / (na * nb)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(kotlin.math.acos(c))
    }

    override fun equals(other: Any?) = other is Profil && other.id == id && other.name == name &&
        other.lage.contentEquals(lage) && other.winkel == winkel && other.prozent == prozent && other.notiz == notiz && other.an == an
    override fun hashCode() = id.hashCode()

    companion object {
        fun ausJson(o: JSONObject) = Profil(
            o.getLong("id"), o.optString("name"),
            o.optJSONArray("lage")?.let { intArrayOf(it.optInt(0), it.optInt(1), it.optInt(2)) },
            o.optInt("winkel", 30).coerceIn(10, 90), o.optInt("prozent", 70).coerceIn(30, 100),
            o.optString("notiz"), o.optBoolean("an", true)
        )
    }
}

/**
 * Aktivitäten-Bibliothek: eine gemeinsame Liste für „Fehlalarm benennen“ und Kalibrierung.
 *
 * Jede Alltags-Aktivität (Gehen, Tanzen, …) sammelt Beispiele; dazu „Anfall“ und „Sturz“. Bei einem Verdacht
 * wird verglichen, wem die Bewegung am meisten ähnelt (nächste Nachbarn). Sicherheitsregeln siehe [bewerten].
 * Widersprüche (Aktivität und Anfall nicht auseinanderzuhalten, gleiche Bewegung verschieden benannt) siehe [widersprueche].
 */
object Aktivitaeten {
    /** Feste Namen (deutsch = Schlüssel für die Übersetzung). Eigene Namen kommen vom Handy dazu. */
    /** Achtung: Reihenfolge der ersten vier nicht ändern (Kalibrator nutzt STANDARD[0] und STANDARD[3]). */
    val STANDARD = listOf(N("Gehen/Laufen"), N("Tanzen"), N("Klatschen"), N("Zähneputzen"), N("Sport"), N("Hausarbeit"),
        N("Alltagsbewegung/Handgesten"), N("Putzen"), N("Freudengesten"))
    val ANFALL_NAME = N("Anfall")
    val STURZ_NAME = N("Sturz")
    /** „Später am Handy benennen“ */
    val UNBENANNT = N("Unbenannt")

    private const val MAX_BEISPIELE = 400
    /** Näher als das (Abstand) gilt eine Bewegung als „ähnlich“. */
    const val AEHNLICH = 1.0f
    /** Näher als das, aber verschieden benannt = Widerspruch. */
    const val WIDERSPRUCH = 0.35f

    val beispiele = mutableStateListOf<Beispiel>()
    val eigene = mutableStateListOf<String>()
    val profile = mutableStateListOf<Profil>()
    private var geladen = false

    private fun prefs(c: Context) = Speicher.prefs(c, "aktivitaeten")

    fun laden(c: Context) {
        if (geladen) return
        geladen = true
        try {
            val p = prefs(c)
            val l = JSONArray(p.getString("beispiele", "[]"))
            beispiele.clear()
            for (i in 0 until l.length()) beispiele.add(Beispiel.ausJson(l.getJSONObject(i)))
            val e = JSONArray(p.getString("eigene", "[]"))
            eigene.clear()
            for (i in 0 until e.length()) eigene.add(e.getString(i))
            val pr = JSONArray(p.getString("profile", "[]"))
            profile.clear()
            for (i in 0 until pr.length()) profile.add(Profil.ausJson(pr.getJSONObject(i)))
            // Einmalig: vorinstallierte Standard-Beispiele (Quelle „S“) – löschbar wie jedes andere Beispiel
            if (!p.getBoolean("standard_beispiele_v1", false)) {
                STANDARD_BEISPIELE.forEachIndexed { i, (name, art, w) ->
                    beispiele.add(Beispiel(STANDARD_ID + i, name, art, STANDARD_ZEIT, 'S',
                        standardMerkmale(w), "L"))
                }
                p.edit().putBoolean("standard_beispiele_v1", true).apply()
                speichern(c)
            }
            // Einmalig (v0.9.12): vorhandene Standard-Beispiele auf 12 Werte (Lage x/y, Unregelmäßigkeit, Puls) bringen –
            // gelöschte bleiben gelöscht
            if (!p.getBoolean("standard_beispiele_v2", false)) {
                for (i in beispiele.indices) {
                    val b = beispiele[i]
                    val n = (b.id - STANDARD_ID).toInt()
                    if (b.quelle == 'S' && n in STANDARD_BEISPIELE.indices)
                        beispiele[i] = b.copy(m = standardMerkmale(STANDARD_BEISPIELE[n].third))
                }
                p.edit().putBoolean("standard_beispiele_v2", true).apply()
                speichern(c)
            }
        } catch (ex: Exception) {
            Log.e("EpiEye", "Aktivitäten nicht lesbar", ex)
        }
    }

    private const val STANDARD_ID = 1_000_000L

    /**
     * Pulsanstieg der vorinstallierten Anfall-Beispiele (bpm über Ruhe), aus Studien: Anfall-Tachykardie gilt ab
     * > 20 % über dem Ruhepuls bzw. > 100 bpm (bei ~70–80 bpm Ruhe ≈ +15–20). Echte Anfälle („Doch ein Anfall“,
     * „Zeitraum hatte ich Anfall“) bringen ihren gemessenen Wert mit und verdrängen diese Beispiele mit der Zeit.
     */
    private const val STANDARD_PULS_PLUS = 20f

    private fun standardMerkmale(w: FloatArray) =
        Merkmale(w[0], w[1], w[2], w[3], w[4], w[5], w[6], w[11], w[7], w[8], w[9], w[10])
    private const val STANDARD_ZEIT = 1_795_859_000_000L      // 28.11.2026
    private val NA = Float.NaN

    /**
     * Vorinstallierte Beispiele aus Messungen des Autors (Galaxy Watch Ultra 2, linker Arm, 28.11.2026, je 10 s):
     * nachgestellte Anfälle (liegend, 3 davon nach einem Sturz aufs Bett) und Alltag. Werte wie [Merkmale]:
     * Ø, max, Hz, Hz-Streuung, Schritte/s, Lage-Streuung, Lage z, Spitzigkeit, Lage x, Lage y, Unregelmäßigkeit (alle gemessen)
     * und Puls über Ruhe (*nicht gemessen*: Anfall +20 = Studien-Schwelle Anfall-Tachykardie; Alltag aus der Anstrengung
     * geschätzt, Compendium of Physical Activities: Putzen/Klatschen +5, Gehen +20, Tanzen +40, Laufen +60).
     * Quellen und Rechenweg: forschung/MESSWERTE.md. Sport, Putzen usw. lernt jede Uhr selbst.
     */
    private val STANDARD_BEISPIELE: List<Triple<String, AktArt, FloatArray>> = listOf(
        // Ø, max, Hz, Hz-Streuung, Schritte/s, Lage-Streuung, Lage z, Spitzigkeit, Lage x, Lage y, Unregelmäßigkeit, Puls über Ruhe*
        Triple(ANFALL_NAME, AktArt.ANFALL, floatArrayOf(4.25f, 47.3f, 1.75f, 0.92f, 0f, 54.43f, 57.89f, 4.42f, -42.15f, -43.52f, 0.74f, 20f)),
        Triple(ANFALL_NAME, AktArt.ANFALL, floatArrayOf(6.08f, 50.3f, 1.98f, 0.51f, 0f, 26.2f, 49.71f, 4.11f, -48.78f, -66.78f, 0.43f, 20f)),
        Triple(ANFALL_NAME, AktArt.ANFALL, floatArrayOf(4.56f, 34.68f, 2.14f, 0.41f, 0f, 15.88f, 38.83f, 3.69f, -55.26f, -71.93f, 0.5f, 20f)),
        Triple(ANFALL_NAME, AktArt.ANFALL, floatArrayOf(5.6f, 63.69f, 1.9f, 0.54f, 0f, 58.64f, -7.91f, 3.73f, 26.45f, -76.07f, 0.8f, 20f)),
        Triple(ANFALL_NAME, AktArt.ANFALL, floatArrayOf(4.52f, 63.34f, 1.28f, 0.46f, 0f, 60.65f, -25.4f, 4.06f, 24.82f, -71.35f, 1.01f, 20f)),
        Triple(ANFALL_NAME, AktArt.ANFALL, floatArrayOf(4.84f, 39.48f, 1.75f, 0.62f, 0f, 34.48f, -41.97f, 2.88f, 26.09f, -79.8f, 0.98f, 20f)),
        Triple(ANFALL_NAME, AktArt.ANFALL, floatArrayOf(4.47f, 73.83f, 1.2f, 0.37f, 0f, 65.56f, -9.69f, 5.46f, 31.87f, -67.79f, 1.04f, 20f)),
        Triple(ANFALL_NAME, AktArt.ANFALL, floatArrayOf(3.33f, 33.45f, 1.41f, 0.31f, 0f, 69.97f, -27.2f, 4.14f, 28.21f, -59.65f, 0.67f, 20f)),
        Triple(ANFALL_NAME, AktArt.ANFALL, floatArrayOf(5.26f, 57.42f, 1.64f, 0.26f, 0f, 69.49f, -24.76f, 3.59f, 23.82f, -62.85f, 0.78f, 20f)),
        Triple(STANDARD[0], AktArt.ALLTAG, floatArrayOf(5.47f, 13.23f, 1.04f, 0.25f, 0.5f, 6.55f, 27.86f, 1.91f, -91.05f, -29.85f, 0.16f, 20f)),
        Triple(STANDARD[0], AktArt.ALLTAG, floatArrayOf(5.77f, 14.19f, 1.11f, 0.14f, 0.4f, 6.81f, 28.88f, 2.04f, -90.38f, -30.79f, 0.11f, 20f)),
        Triple(STANDARD[0], AktArt.ALLTAG, floatArrayOf(5.67f, 14.62f, 1.05f, 0.39f, 0.5f, 6.68f, 26.25f, 1.99f, -90.57f, -32.53f, 0.16f, 20f)),
        Triple(STANDARD[0], AktArt.ALLTAG, floatArrayOf(18.28f, 78.07f, 1.88f, 0.54f, 1.9f, 36.89f, 8.25f, 2.79f, -34.29f, -85.94f, 0.3f, 60f)),
        Triple(STANDARD[0], AktArt.ALLTAG, floatArrayOf(22.54f, 84f, 1.63f, 0.36f, 2.6f, 21.53f, -8.61f, 2.84f, -46.28f, -85.58f, 0.29f, 60f)),
        Triple(STANDARD[0], AktArt.ALLTAG, floatArrayOf(18.9f, 65.77f, 2.17f, 0.32f, 1.7f, 29.9f, -12.58f, 2.8f, -40.87f, -85.33f, 0.28f, 60f)),
        Triple(STANDARD[1], AktArt.ALLTAG, floatArrayOf(13.95f, 93.88f, 1.95f, 0.44f, 0.1f, 87.35f, 47.86f, 2.85f, 3.8f, -7.6f, 0.53f, 40f)),
        Triple(STANDARD[1], AktArt.ALLTAG, floatArrayOf(12.77f, 82.74f, 1.52f, 0.35f, 0f, 93.1f, 20.24f, 3.01f, -16.15f, -26.89f, 0.66f, 40f)),
        Triple(STANDARD[1], AktArt.ALLTAG, floatArrayOf(14.02f, 61.29f, 2.03f, 0.33f, 0f, 80.48f, 57.48f, 2.7f, 5.56f, 14.14f, 0.28f, 40f)),
        Triple(STANDARD[2], AktArt.ALLTAG, floatArrayOf(8.01f, 54.9f, 2.33f, 0.66f, 0.3f, 22.66f, 85.11f, 4.55f, 43.67f, -18.32f, 0.4f, 5f)),
        Triple(STANDARD[2], AktArt.ALLTAG, floatArrayOf(11.8f, 65.92f, 3.94f, 0.28f, 2.2f, 39.78f, 77.18f, 4.1f, 48.91f, -8.37f, 0.19f, 5f)),
        Triple(STANDARD[2], AktArt.ALLTAG, floatArrayOf(11.92f, 59.02f, 4.14f, 0.35f, 0.1f, 20.35f, 81.03f, 3.84f, 55.04f, -0.62f, 0.21f, 5f)),
        Triple(STANDARD[3], AktArt.ALLTAG, floatArrayOf(16.51f, 66.43f, 4.11f, 0.33f, NA, 38.6f, 51.43f, 2.63f, -11.31f, -75.52f, 0.28f, 5f)),
        Triple(STANDARD[3], AktArt.ALLTAG, floatArrayOf(11.49f, 36.7f, 3.86f, 0.2f, NA, 57.4f, 67.79f, 2.53f, -0.49f, -45.73f, 0.14f, 5f)),
        Triple(STANDARD[3], AktArt.ALLTAG, floatArrayOf(11.49f, 43.36f, 3.46f, 0.75f, NA, 40.74f, 52.84f, 2.74f, -8.44f, -74.19f, 0.25f, 5f)),
        Triple(STANDARD[3], AktArt.ALLTAG, floatArrayOf(6.56f, 22.49f, 4.65f, 0.51f, 0f, 17.49f, 75.15f, 2.42f, 36.57f, 52.17f, 0.22f, 5f)),
        Triple(STANDARD[3], AktArt.ALLTAG, floatArrayOf(7.41f, 20.27f, 5.41f, 0.51f, 0f, 12.22f, 78.18f, 2.1f, 14.58f, 59.41f, 0.15f, 5f)),
        Triple(STANDARD[3], AktArt.ALLTAG, floatArrayOf(6.84f, 19.48f, 4.45f, 0.65f, 0f, 26.47f, 73.17f, 2.17f, 48.23f, 40.49f, 0.18f, 5f)),
    )

    /** Lern-Bibliothek aus einer Sicherung (ersetzt Beispiele, eigene Namen und Anfall-Profile). */
    fun wiederherstellen(c: Context, o: JSONObject) {
        laden(c)
        o.optJSONArray("beispiele")?.let { l ->
            beispiele.clear(); for (i in 0 until l.length()) beispiele.add(Beispiel.ausJson(l.getJSONObject(i)))
        }
        o.optJSONArray("eigene")?.let { l -> eigene.clear(); for (i in 0 until l.length()) eigene.add(l.getString(i)) }
        o.optJSONArray("profile")?.let { l -> profile.clear(); for (i in 0 until l.length()) profile.add(Profil.ausJson(l.getJSONObject(i))) }
        speichern(c)
    }

    private fun speichern(c: Context) {
        val p = prefs(c)
        p.edit()
            .putString("beispiele", JSONArray().apply { for (b in beispiele) put(b.alsJson()) }.toString())
            .putString("eigene", JSONArray().apply { for (n in eigene) put(n) }.toString())
            .putString("profile", JSONArray().apply { for (pr in profile) put(pr.alsJson()) }.toString())
            .apply()
        senden(c)
    }

    /** Alle Namen für die Auswahl: feste + eigene (ohne doppelte). */
    fun namen(): List<String> = (STANDARD + eigene).distinct()

    fun hinzufuegen(c: Context, name: String, art: AktArt, quelle: Char, m: Merkmale, zeit: Long = System.currentTimeMillis()): Long {
        laden(c)
        val id = System.currentTimeMillis() * 1000 + (System.nanoTime() % 1000).let { if (it < 0) -it else it }
        eigeneMerken(name, art)
        beispiele.add(Beispiel(id, name, art, zeit, quelle, m, Einstellungen.holen(c).uhrArm))
        while (beispiele.size > MAX_BEISPIELE) {
            // die ältesten Kalibrier-/Alltags-Beispiele zuerst entfernen, Anfälle möglichst behalten
            val weg = beispiele.indexOfFirst { it.art == AktArt.ALLTAG }.takeIf { it >= 0 } ?: 0
            beispiele.removeAt(weg)
        }
        speichern(c)
        beispiele.lastOrNull { it.id == id }?.let { anfallAehnlichkeitMelden(c, listOf(it)) }
        return id
    }

    /** Abstand eines Alltags-Beispiels zum nächsten Anfall-/Sturz-Beispiel (99 = keins vorhanden). */
    fun anfallAbstand(b: Beispiel): Float =
        beispiele.filter { it.art != AktArt.ALLTAG }.minOfOrNull { it.m.abstand(b.m) } ?: 99f

    /**
     * Sicherheit: Ein Fehlalarm, der einem Anfall sehr ähnelt, wird NIE herausgefiltert (siehe [bewerten]) – aber wir
     * halten fest, welcher es war, damit man es sieht (Verlauf, Handy „Lernen“).
     * - neues Alltags-Beispiel nah an einem Anfall → „⚠ Fehlalarm … ähnelt einem Anfall (… %)“
     * - neue Anfall-Beispiele → welche gespeicherten Fehlalarme ihnen jetzt ähneln
     */
    private fun anfallAehnlichkeitMelden(c: Context, neu: List<Beispiel>) {
        val anfaelle = beispiele.filter { it.art != AktArt.ALLTAG }
        if (anfaelle.isEmpty()) return
        for (b in neu.filter { it.art == AktArt.ALLTAG && it.name != UNBENANNT }) {
            val a = anfallAbstand(b)
            if (a < AEHNLICH) Protokoll.schreiben(c, T("⚠ Fehlalarm „{0}“ ähnelt einem Anfall ({1} %) – so eine Bewegung löst weiter Alarm aus", T(b.name), aehnlichkeit(a)), Art.SYSTEM)
        }
        val neueAnfaelle = neu.filter { it.art != AktArt.ALLTAG }
        if (neueAnfaelle.isEmpty()) return
        val nah = beispiele.filter { it.art == AktArt.ALLTAG && it.name != UNBENANNT }
            .filter { b -> neueAnfaelle.any { it.m.abstand(b.m) < AEHNLICH } }
        if (nah.isNotEmpty()) {
            val liste = nah.groupingBy { it.name }.eachCount().entries.joinToString(", ") { "${T(it.key)} (${it.value})" }
            Protokoll.schreiben(c, T("⚠ Das neue Anfall-Beispiel ähnelt gespeicherten Fehlalarmen: {0} – solche Bewegungen lösen weiter Alarm aus", liste), Art.SYSTEM)
        }
    }

    /** Kalibrier-Beispiele einer Aktivität ersetzen (neu kalibriert → alte Kalibrierung zählt nicht mehr). */
    fun kalibrierungErsetzen(c: Context, name: String, art: AktArt, liste: List<Merkmale>) {
        laden(c)
        beispiele.removeAll { it.quelle == 'K' && it.name == name }
        val jetzt = System.currentTimeMillis()
        val arm = Einstellungen.holen(c).uhrArm
        val neu = liste.mapIndexed { i, m -> Beispiel(jetzt * 1000 + i, name, art, jetzt, 'K', m, arm) }
        beispiele.addAll(neu)
        speichern(c)
        anfallAehnlichkeitMelden(c, neu)
    }

    fun eigeneHinzufuegen(c: Context, name: String) {
        laden(c)
        val n = name.trim().take(30)
        if (n.isEmpty() || n in namen()) return
        eigene.add(n)
        speichern(c)
    }

    fun loeschen(c: Context, id: Long) {
        laden(c)
        beispiele.removeAll { it.id == id }
        speichern(c)
    }

    /** Neuer Name (am Handy selbst eingegeben) → in die Liste der eigenen Aktivitäten aufnehmen. */
    private fun eigeneMerken(name: String, art: AktArt) {
        val n = name.trim()
        if (art == AktArt.ALLTAG && n.isNotEmpty() && n != UNBENANNT && n !in namen()) eigene.add(n.take(30))
    }

    fun umbenennen(c: Context, id: Long, name: String, art: AktArt) {
        laden(c)
        val i = beispiele.indexOfFirst { it.id == id }
        if (i < 0) return
        eigeneMerken(name, art)
        beispiele[i] = beispiele[i].copy(name = name.trim().take(30), art = art)
        speichern(c)
    }

    /** Aktivität ganz entfernen (eigener Name und alle Beispiele). */
    fun aktivitaetLoeschen(c: Context, name: String) {
        laden(c)
        beispiele.removeAll { it.name == name && it.art == AktArt.ALLTAG }
        eigene.remove(name)
        speichern(c)
    }

    // ---------- Vergleichen ----------

    /** Ergebnis des Vergleichs: wem ähnelt die Bewegung? */
    data class Bewertung(val name: String, val treffer: Int, val von: Int, val abstand: Float, val anfallAbstand: Float)

    /**
     * Ähnelt [m] klar einer Alltags-Aktivität? Dann (und nur dann) liefert es deren Namen – sonst null.
     *
     * Regeln (Sicherheit vor Bequemlichkeit):
     *  - mindestens [minBeispiele] Beispiele dieser Aktivität, die Mehrheit der nächsten Nachbarn gehört zu ihr
     *  - der nächste Nachbar ist wirklich ähnlich (Abstand < [AEHNLICH])
     *  - ein Anfall-/Sturz-Beispiel ist nicht ähnlich nah (mindestens doppelt so weit weg)
     *  - die Aktivität ist nicht als „nicht unterscheidbar“ bekannt ([widersprueche])
     * Sehr starkes oder langes Zucken prüft der Aufrufer zusätzlich (dann immer Alarm).
     */
    fun bewerten(c: Context, m: Merkmale, minBeispiele: Int): Bewertung? {
        laden(c)
        if (beispiele.isEmpty()) return null
        val sortiert = beispiele.map { it to it.m.abstand(m) }.sortedBy { it.second }
        val k = sortiert.take(5)
        val alltag = k.filter { it.first.art == AktArt.ALLTAG && it.first.name != UNBENANNT }
        if (alltag.isEmpty()) return null
        val name = alltag.groupingBy { it.first.name }.eachCount().maxBy { it.value }.key
        val treffer = k.count { it.first.name == name && it.first.art == AktArt.ALLTAG }
        val naechster = alltag.filter { it.first.name == name }.minOf { it.second }
        val anfall = sortiert.firstOrNull { it.first.art != AktArt.ALLTAG }?.second ?: 99f
        val anzahl = beispiele.count { it.name == name && it.art == AktArt.ALLTAG }
        val ok = anzahl >= minBeispiele && treffer * 2 > k.size && naechster < AEHNLICH &&
            anfall > 2 * naechster && name !in nichtUnterscheidbar()
        return if (ok) Bewertung(name, treffer, k.size, naechster, anfall) else null
    }

    /** Alltags-Aktivitäten, die sich von Anfall/Sturz nicht auseinanderhalten lassen. */
    fun nichtUnterscheidbar(): Set<String> {
        val anfaelle = beispiele.filter { it.art != AktArt.ALLTAG }
        if (anfaelle.isEmpty()) return emptySet()
        return beispiele.filter { it.art == AktArt.ALLTAG }.groupBy { it.name }.filter { (_, l) ->
            // mehr als ein Drittel der Beispiele liegt näher an einem Anfall als an der eigenen Aktivität
            val schlecht = l.count { b ->
                val eigen = l.filter { it.id != b.id }.minOfOrNull { it.m.abstand(b.m) } ?: 99f
                val fremd = anfaelle.minOf { it.m.abstand(b.m) }
                fremd < AEHNLICH && fremd <= eigen
            }
            schlecht * 3 > l.size
        }.keys
    }

    /** Lesbare Widersprüche (für Uhr und Handy). */
    fun widersprueche(): List<String> {
        val liste = ArrayList<String>()
        for (n in nichtUnterscheidbar()) {
            liste += T("„{0}“ sieht für die Uhr aus wie ein Anfall – wird nicht herausgefiltert", T(n))
        }
        // gleiche Bewegung, verschieden benannt
        val gesehen = HashSet<String>()
        for (i in beispiele.indices) for (j in i + 1 until beispiele.size) {
            val a = beispiele[i]; val b = beispiele[j]
            if (a.name == b.name || a.name == UNBENANNT || b.name == UNBENANNT) continue
            if (a.m.abstand(b.m) < WIDERSPRUCH) {
                val schluessel = listOf(a.name, b.name).sorted().joinToString("|")
                if (gesehen.add(schluessel)) liste += T("Fast gleiche Bewegung als „{0}“ und „{1}“ benannt", T(a.name), T(b.name))
            }
        }
        return liste
    }

    /** Wie gut ist eine Aktivität erkennbar? Anzahl Beispiele und ob sie sich vom Anfall unterscheidet. */
    fun uebersicht(): JSONArray {
        val schlecht = nichtUnterscheidbar()
        return JSONArray().apply {
            for (n in (namen() + beispiele.map { it.name }).distinct()) {
                val l = beispiele.filter { it.name == n }
                put(JSONObject().put("name", n).put("anzahl", l.size).put("unterscheidbar", n !in schlecht))
            }
        }
    }

    // ---------- Abgleich mit dem Handy ----------

    fun alsJson(): String = JSONObject()
        .put("beispiele", JSONArray().apply {
            val mitAnfall = beispiele.any { it.art != AktArt.ALLTAG }
            for (b in beispiele) put(b.alsJson().apply {
                if (mitAnfall && b.art == AktArt.ALLTAG) anfallAbstand(b).let { a -> put("anfall", aehnlichkeit(a)).put("anfallNah", a < AEHNLICH) }
            })
        })
        .put("eigene", JSONArray().apply { for (n in eigene) put(n) })
        .put("profile", JSONArray().apply { for (pr in profile) put(pr.alsJson()) })
        .put("standard", JSONArray().apply { for (n in STANDARD) put(n) })
        .put("widersprueche", JSONArray().apply { for (w in widersprueche()) put(w) })
        .put("unterscheidbar", uebersicht())
        .toString()

    fun senden(c: Context) {
        try {
            laden(c)
            val anfrage = PutDataMapRequest.create(Pfade.AKTIVITAETEN).apply {
                dataMap.putString("json", alsJson())
                dataMap.putLong("zeit", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(c).putDataItem(anfrage)
        } catch (e: Exception) {
            Log.e("EpiEye", "Aktivitäten nicht gesendet", e)
        }
    }

    /**
     * Befehl vom Handy: "eigene|Name", "loeschen|id", "umbenennen|id|ART|Name", "aktivLoeschen|Name",
     * "nachtragen|ART|Name|vonMs|bisMs" (verpassten Anfall/Sturz bzw. Aktivität aus der Aufzeichnung).
     */
    fun befehl(c: Context, text: String) {
        val t = text.split("|")
        fun art(s: String?) = try { AktArt.valueOf(s ?: "ALLTAG") } catch (_: Exception) { AktArt.ALLTAG }
        when (t[0]) {
            "eigene" -> eigeneHinzufuegen(c, t.getOrElse(1) { "" })
            "loeschen" -> t.getOrNull(1)?.toLongOrNull()?.let { loeschen(c, it) }
            "umbenennen" -> {
                val id = t.getOrNull(1)?.toLongOrNull() ?: return
                umbenennen(c, id, t.drop(3).joinToString("|"), art(t.getOrNull(2)))
            }
            "aktivLoeschen" -> aktivitaetLoeschen(c, t.drop(1).joinToString("|"))
            "nachtragen" -> {
                val a = art(t.getOrNull(1))
                val name = t.getOrElse(2) { "" }.ifEmpty { if (a == AktArt.STURZ) STURZ_NAME else ANFALL_NAME }
                val von = t.getOrNull(3)?.toLongOrNull() ?: return
                val bis = t.getOrNull(4)?.toLongOrNull() ?: return
                val sek = Aufzeichnung.lesen(c, von, bis)
                val m = Merkmale.aus(sek)
                if (m == null) {
                    Protokoll.schreiben(c, T("Nachtragen: keine Messwerte für diesen Zeitraum gespeichert"), Art.SYSTEM)
                } else {
                    hinzufuegen(c, name, a, 'N', m, von)
                    val info = t.drop(5).joinToString("|")
                    Protokoll.schreiben(c, T("Nachgetragen: {0} ({1} s Messwerte, {2})", T(name), sek.size, m.kurz()) +
                        (if (info.isNotBlank()) " · $info" else ""), Art.SYSTEM)
                }
            }
            "sync" -> senden(c)
            // Anfall-Profile: "profilNeu|Name", "profilLage|id", "profil|id|prozent|winkel|an|notiz", "profilLoeschen|id"
            "profilNeu" -> {
                val n = t.drop(1).joinToString("|").trim().take(30)
                if (n.isNotEmpty()) { profile.add(Profil(System.currentTimeMillis(), n, null)); speichern(c) }
            }
            "profilLage" -> t.getOrNull(1)?.toLongOrNull()?.let { profilLageAufnehmen(c, it) }
            "profil" -> {
                val id = t.getOrNull(1)?.toLongOrNull() ?: return
                val i = profile.indexOfFirst { it.id == id }
                if (i < 0) return
                profile[i] = profile[i].copy(
                    prozent = t.getOrNull(2)?.toIntOrNull()?.coerceIn(30, 100) ?: profile[i].prozent,
                    winkel = t.getOrNull(3)?.toIntOrNull()?.coerceIn(10, 90) ?: profile[i].winkel,
                    an = t.getOrNull(4)?.let { it == "1" } ?: profile[i].an,
                    notiz = if (t.size > 5) t.drop(5).joinToString("|").take(200) else profile[i].notiz,
                )
                speichern(c)
            }
            "profilLoeschen" -> t.getOrNull(1)?.toLongOrNull()?.let { id -> profile.removeAll { it.id == id }; speichern(c) }
        }
    }

    /** Aktuelle Lage der Uhr als Lage des Profils speichern (Überwachung muss laufen). */
    /** Kennung des Anfall-Profils aus der Kalibrierung („Anfall nachstellen“) – wird bei jeder Kalibrierung ersetzt. */
    const val KALIB_PROFIL_ID = 1L

    /** Haltung beim Nachstellen als Anfall-Profil speichern (vorhandenes ersetzen, Prozent/Winkel/an bleiben). */
    fun kalibProfilSetzen(c: Context, lage: IntArray) {
        laden(c)
        val i = profile.indexOfFirst { it.id == KALIB_PROFIL_ID }
        if (i >= 0) profile[i] = profile[i].copy(lage = lage)
        else profile.add(Profil(KALIB_PROFIL_ID, T("Haltung aus der Kalibrierung"), lage))
        speichern(c)
        Protokoll.schreiben(c, T("Anfall-Profil „{0}“: Lage aus der Kalibrierung übernommen", T("Haltung aus der Kalibrierung")), Art.SYSTEM)
    }

    fun profilLageAufnehmen(c: Context, id: Long) {
        laden(c)
        val i = profile.indexOfFirst { it.id == id }
        if (i < 0) return
        val l = UeberwachungsDienst.instanz?.aktuelleLage()
        if (l == null) {
            Protokoll.schreiben(c, T("Lage aufnehmen: Überwachung läuft nicht – bitte einschalten"), Art.SYSTEM)
            return
        }
        profile[i] = profile[i].copy(lage = l)
        speichern(c)
        Protokoll.schreiben(c, T("Anfall-Profil „{0}“: Lage aufgenommen", profile[i].name), Art.SYSTEM)
    }

    /** Passt die aktuelle Lage [l] zu einem eingeschalteten Profil? Das mit der niedrigsten Grenze. */
    fun passendesProfil(l: IntArray?): Profil? {
        if (l == null) return null
        return profile.filter { it.an && it.lage != null && it.abstandGrad(l) <= it.winkel }.minByOrNull { it.prozent }
    }

    /** Unterschied in Prozent (für Texte), z. B. wie ähnlich. */
    fun aehnlichkeit(abstand: Float): Int = (100f * (1f - abs(abstand).coerceAtMost(2f) / 2f)).roundToInt()
}
