package com.example.epiwatch.mobile

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.google.android.gms.wearable.Wearable
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPOutputStream

/**
 * Sicherung der Uhr-Einstellungen (Kontakte, Medikamente, Erkennung, Kalibrierung, Lern-Beispiele, Anfall-Profile).
 *
 * - **Automatisch:** Das Handy merkt sich bei jedem Abgleich den letzten Stand der Uhr, der Kontakte, Medikamente
 *   oder eigene Lern-Beispiele hat. Ist die Uhr danach leer (neu installiert), bietet die Statusseite
 *   „Wiederherstellen“ an. Wird das Handy neu installiert, schickt die Uhr ohnehin alles von selbst.
 * - **Als Datei:** `epieye-sicherung-….json` über das Teilen-Menü; „Aus Datei wiederherstellen“ für ein neues
 *   Gerät oder wenn Uhr und Handy gleichzeitig neu installiert wurden. Dieselbe Datei liest die Website („Meine Daten“).
 */
object Sicherung {
    const val TYP = "epieye-sicherung"
    private fun prefs(c: Context) = c.getSharedPreferences("sicherung", Context.MODE_PRIVATE)

    /** Ändert sich, wenn sich die gemerkte Sicherung ändert (für die Anzeige). */
    var stand by mutableIntStateOf(0)
        private set

    fun merkenEinstellungen(c: Context, json: String) {
        val e = prefs(c).edit().putString("einst_jetzt", json)
        if (einstWertvoll(json)) e.putString("einst", json).putLong("zeit", System.currentTimeMillis())
        e.apply(); stand++
    }

    fun merkenAktiv(c: Context, json: String) {
        val e = prefs(c).edit().putString("aktiv_jetzt", json)
        if (aktivWertvoll(json)) e.putString("aktiv", json)
        e.apply(); stand++
    }

    private fun einstWertvoll(json: String) = try {
        val o = JSONObject(json)
        (o.optJSONArray("kontakte")?.length() ?: 0) > 0 || (o.optJSONArray("medikamente")?.length() ?: 0) > 0
    } catch (_: Exception) { false }

    private fun aktivWertvoll(json: String) = try {
        val o = JSONObject(json)
        val b = o.optJSONArray("beispiele")
        val eigene = b != null && (0 until b.length()).any { b.getJSONObject(it).optString("quelle") != "S" }
        eigene || (o.optJSONArray("profile")?.length() ?: 0) > 0
    } catch (_: Exception) { false }

    /** Zeitpunkt der gemerkten Sicherung, wenn die Uhr jetzt leer ist (keine Kontakte, keine Medikamente). */
    fun angebotZeit(c: Context, d: UhrDaten?): Long? {
        if (stand < 0 || d == null) return null
        if (d.kontakte.isNotEmpty() || d.medikamente.isNotEmpty()) return null
        val p = prefs(c)
        val zeit = p.getLong("zeit", 0L)
        if (zeit == 0L || p.getString("einst", null) == null || p.getLong("abgelehnt", 0L) == zeit) return null
        return zeit
    }

    fun ablehnen(c: Context) {
        val p = prefs(c); p.edit().putLong("abgelehnt", p.getLong("zeit", 0L)).apply(); stand++
    }

    /** Die automatisch gemerkte Sicherung (letzter Stand mit Kontakten/Medikamenten). */
    fun gemerkt(c: Context): JSONObject? {
        val p = prefs(c)
        val e = p.getString("einst", null) ?: return null
        return baue(c, e, p.getString("aktiv", null), p.getLong("zeit", System.currentTimeMillis()))
    }

    /** Für die Datei: aktueller Stand, wenn er wertvoll ist, sonst die gemerkte Sicherung. */
    fun aktuell(c: Context): JSONObject? {
        val p = prefs(c)
        val e = p.getString("einst_jetzt", null)?.takeIf { einstWertvoll(it) } ?: p.getString("einst", null) ?: return null
        val a = p.getString("aktiv_jetzt", null)?.takeIf { aktivWertvoll(it) } ?: p.getString("aktiv", null)
        return baue(c, e, a, System.currentTimeMillis())
    }

    private fun baue(c: Context, einst: String, aktiv: String?, zeit: Long): JSONObject = JSONObject()
        .put("typ", TYP).put("format", 1).put("zeit", zeit)
        .put("app", Sicherheitshinweis.version(c)).put("handy", Sicherheitshinweis.geraet())
        .put("einstellungen", JSONObject(einst))
        .put("aktivitaeten", aktiv?.let { try { JSONObject(it) } catch (_: Exception) { null } } ?: JSONObject())

    /** Kurzfassung für Bestätigungs-Dialoge, z. B. „2 Kontakte · 3 Medikamente · 27 Lern-Beispiele“. */
    fun inhalt(s: JSONObject): String {
        val e = s.optJSONObject("einstellungen") ?: JSONObject()
        val k = e.optJSONArray("kontakte")?.length() ?: 0
        val m = e.optJSONArray("medikamente")?.length() ?: 0
        val b = s.optJSONObject("aktivitaeten")?.optJSONArray("beispiele")?.length() ?: 0
        return T("{0} Kontakte · {1} Medikamente · {2} Lern-Beispiele", k, m, b)
    }

    fun datum(ms: Long): String = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date(ms))

    /** Datei lesen und prüfen; wirft eine Ausnahme mit lesbarem Text, wenn es keine EpiEye-Sicherung ist. */
    fun ausDatei(c: Context, uri: Uri): JSONObject {
        val text = c.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: throw IllegalStateException(T("Datei nicht lesbar"))
        val o = try { JSONObject(text) } catch (_: Exception) { throw IllegalStateException(T("Keine EpiEye-Sicherung")) }
        if (o.optString("typ") != TYP || o.optJSONObject("einstellungen") == null) throw IllegalStateException(T("Keine EpiEye-Sicherung"))
        return o
    }

    /** An die Uhr schicken (gepackt, eine Nachricht). [fertig] bekommt null = gesendet, sonst den Fehlertext. */
    fun wiederherstellen(c: Context, s: JSONObject, fertig: (String?) -> Unit) {
        val app = c.applicationContext
        val inhalt = JSONObject()
            .put("einstellungen", s.getJSONObject("einstellungen"))
            .put("aktivitaeten", s.optJSONObject("aktivitaeten") ?: JSONObject())
            .toString().toByteArray(Charsets.UTF_8)
        val gepackt = ByteArrayOutputStream().also { b -> GZIPOutputStream(b).use { it.write(inhalt) } }.toByteArray()
        Wearable.getNodeClient(app).connectedNodes
            .addOnSuccessListener { knoten ->
                if (knoten.isEmpty()) { fertig(T("Uhr nicht verbunden")); return@addOnSuccessListener }
                for (k in knoten) Wearable.getMessageClient(app).sendMessage(k.id, Pfade.WIEDERHERSTELLEN, gepackt)
                    .addOnSuccessListener { fertig(null) }
                    .addOnFailureListener { e -> fertig(e.message ?: e.javaClass.simpleName) }
            }
            .addOnFailureListener { e -> fertig(e.message ?: e.javaClass.simpleName) }
    }

    /** Sicherung als Datei speichern und über das Teilen-Menü anbieten. Gibt einen Fehlertext zurück oder null. */
    fun teilen(a: Activity): String? = try {
        val s = aktuell(a) ?: return T("Noch keine Daten von der Uhr – Uhr-App einmal öffnen")
        val ordner = File(a.filesDir, "export").apply { mkdirs() }
        ordner.listFiles()?.filter { it.name.startsWith("epieye-sicherung-") }?.forEach { it.delete() }
        val f = File(ordner, "epieye-sicherung-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".json")
        f.writeText(s.toString(2))
        val uri = FileProvider.getUriForFile(a, a.packageName + ".dateien", f)
        a.startActivity(Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, f.name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            T("Sicherung speichern")))
        null
    } catch (e: Exception) { e.message ?: e.javaClass.simpleName }
}
