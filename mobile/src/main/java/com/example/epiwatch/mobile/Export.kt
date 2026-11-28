package com.example.epiwatch.mobile

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.Wearable
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * „Messdaten exportieren“: fordert bei der Uhr eine ZIP-Datei an (Messwerte, Aufnahmen, Lern-Beispiele, Einstellungen,
 * Verlauf), legt das Handy-Protokoll dazu und bietet sie über „Teilen“ an (E-Mail, Drive, Quick Share …).
 * Jeder Schritt und jeder Fehler wird angezeigt; ohne Antwort der Uhr nach 2 Minuten → Fehlermeldung.
 */
object Export {
    private const val TAG = "EpiEye"
    private const val ZEITLIMIT_MS = 120_000L

    var status by mutableStateOf("")
    var fehler by mutableStateOf(false)
    var laeuft by mutableStateOf(false)
    var datei by mutableStateOf<File?>(null)

    private val haupt = Handler(Looper.getMainLooper())
    private val zeitlimit = Runnable {
        if (laeuft) fehlerZeigen(T("Keine Antwort von der Uhr. Ist sie in der Nähe und EpiEye auf ihr installiert?"))
    }

    fun anfordern(c: Context) {
        if (laeuft) return
        val app = c.applicationContext
        laeuft = true; fehler = false; datei = null
        status = T("Frage die Uhr an …")
        haupt.removeCallbacks(zeitlimit); haupt.postDelayed(zeitlimit, ZEITLIMIT_MS)
        Wearable.getNodeClient(app).connectedNodes
            .addOnSuccessListener { knoten ->
                if (knoten.isEmpty()) { fehlerZeigen(T("Uhr nicht verbunden")); return@addOnSuccessListener }
                status = T("Uhr packt die Daten …")
                for (k in knoten) Wearable.getMessageClient(app).sendMessage(k.id, Pfade.EXPORT, ByteArray(0))
                    .addOnFailureListener { e -> fehlerZeigen(T("Anfrage an die Uhr fehlgeschlagen: {0}", e.message ?: "")) }
            }
            .addOnFailureListener { e -> fehlerZeigen(T("Anfrage an die Uhr fehlgeschlagen: {0}", e.message ?: "")) }
    }

    /** Die Uhr meldet einen Fehler (Nachricht [Pfade.EXPORT_FEHLER]). */
    fun fehlerVonUhr(text: String) = haupt.post { fehlerZeigen(T("Die Uhr meldet: {0}", text)) }

    private fun fehlerZeigen(text: String) {
        haupt.removeCallbacks(zeitlimit)
        laeuft = false; fehler = true; status = text
    }

    /** Die Uhr öffnet den Kanal [Pfade.EXPORT_DATEI] (läuft im Hintergrund-Thread des WearableListenerService). */
    fun empfangen(c: Context, kanal: ChannelClient.Channel) {
        val app = c.applicationContext
        haupt.post {
            laeuft = true; fehler = false; status = T("Empfange Daten …")
            haupt.removeCallbacks(zeitlimit); haupt.postDelayed(zeitlimit, ZEITLIMIT_MS)
        }
        Thread {
            val cc = Wearable.getChannelClient(app)
            val ordner = File(app.filesDir, "export").apply { mkdirs() }
            val roh = File(ordner, "uhr.zip")
            try {
                var n = 0L
                Tasks.await(cc.getInputStream(kanal), 60, TimeUnit.SECONDS).use { ein ->
                    roh.outputStream().use { aus ->
                        val puffer = ByteArray(64 * 1024)
                        var gemeldet = 0L
                        while (true) {
                            val r = ein.read(puffer); if (r < 0) break
                            aus.write(puffer, 0, r); n += r
                            if (n - gemeldet > 256 * 1024) {
                                gemeldet = n
                                val mb = "%.1f".format(n / 1e6)
                                haupt.post { status = T("Empfange Daten … {0} MB", mb) }
                            }
                        }
                    }
                }
                try { cc.close(kanal) } catch (_: Exception) {}
                if (n < 22) throw IllegalStateException(T("Datei ist leer"))
                // Endgültige Datei: Inhalt der Uhr + Handy-Protokoll und Handy-Info
                val name = "epieye-messdaten-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".zip"
                ordner.listFiles()?.filter { it.name.startsWith("epieye-messdaten-") }?.forEach { it.delete() }
                val ziel = File(ordner, name)
                ZipOutputStream(ziel.outputStream().buffered()).use { z ->
                    ZipInputStream(roh.inputStream().buffered()).use { zin ->
                        while (true) {
                            val e = zin.nextEntry ?: break
                            z.putNextEntry(ZipEntry(e.name)); zin.copyTo(z); z.closeEntry()
                        }
                    }
                    fun text(n: String, inhalt: String) {
                        z.putNextEntry(ZipEntry(n)); z.write(inhalt.toByteArray(Charsets.UTF_8)); z.closeEntry()
                    }
                    text("handy/info.json", JSONObject().put("version", Sicherheitshinweis.version(app))
                        .put("geraet", Sicherheitshinweis.geraet()).put("zeit", System.currentTimeMillis()).toString(2))
                    NotrufAblauf.protokollVorbereiten(app)
                    text("handy/protokoll.txt", NotrufAblauf.protokoll.toList().joinToString("\n"))
                    // Dieselbe Sicherung wie „Als Datei sichern“ – die Website zeigt daraus Einstellungen und Lern-Bibliothek
                    Sicherung.aktuell(app)?.let { text("sicherung.json", it.toString(2)) }
                }
                roh.delete()
                val mb = "%.1f".format(ziel.length() / 1e6)
                haupt.post {
                    haupt.removeCallbacks(zeitlimit)
                    laeuft = false; fehler = false; datei = ziel
                    status = T("Fertig: {0} ({1} MB) – jetzt teilen", ziel.name, mb)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Export-Empfang fehlgeschlagen", e)
                try { cc.close(kanal) } catch (_: Exception) {}
                roh.delete()
                haupt.post { fehlerZeigen(T("Empfang fehlgeschlagen: {0}", e.message ?: e.javaClass.simpleName)) }
            }
        }.start()
    }

    /**
     * Anonyme Kopie zum Spenden (Forschung, GitHub Discussions): Messwerte, Aufnahmen, Lern-Beispiele und
     * Einstellungen – **ohne** Namen, Kontakte, Medikamente, Handy-Protokoll und Sicherung. Vom Verlauf bleiben nur
     * Überwachung, Verdacht und Alarm (keine SMS/Anrufe mit Namen).
     */
    fun anonymTeilen(a: Activity) {
        val quelle = datei ?: return
        try {
            quelle.parentFile?.listFiles()?.filter { it.name.startsWith("epieye-anonym-") }?.forEach { it.delete() }
            val ziel = File(quelle.parentFile, quelle.name.replace("epieye-messdaten-", "epieye-anonym-"))
            val behalten = setOf("UEBERWACHUNG", "VERDACHT", "ALARM")
            ZipOutputStream(ziel.outputStream().buffered()).use { z ->
                ZipInputStream(quelle.inputStream().buffered()).use { zin ->
                    while (true) {
                        val e = zin.nextEntry ?: break
                        when (e.name) {
                            "handy/protokoll.txt", "sicherung.json" -> continue
                            "uhr/einstellungen.json" -> {
                                val o = JSONObject(zin.readBytes().toString(Charsets.UTF_8))
                                for (k in listOf("name", "kontakte", "medikamente")) o.remove(k)
                                z.putNextEntry(ZipEntry(e.name)); z.write(o.toString().toByteArray(Charsets.UTF_8)); z.closeEntry()
                            }
                            "uhr/verlauf.json" -> {
                                val l = JSONArray(zin.readBytes().toString(Charsets.UTF_8))
                                val neu = JSONArray()
                                for (i in 0 until l.length()) l.getJSONObject(i).let { if (it.optString("a") in behalten) neu.put(it) }
                                z.putNextEntry(ZipEntry(e.name)); z.write(neu.toString().toByteArray(Charsets.UTF_8)); z.closeEntry()
                            }
                            else -> { z.putNextEntry(ZipEntry(e.name)); zin.copyTo(z); z.closeEntry() }
                        }
                    }
                }
                z.putNextEntry(ZipEntry("anonym.json"))
                z.write(JSONObject().put("anonym", true)
                    .put("entfernt", JSONArray(listOf("name", "kontakte", "medikamente", "handy/protokoll.txt", "sicherung.json", "SMS/Anrufe/Medikamente im Verlauf")))
                    .toString(2).toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
            val uri = FileProvider.getUriForFile(a, a.packageName + ".dateien", ziel)
            a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/zip")
                .putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, ziel.name)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), T("Anonym teilen")))
        } catch (e: Exception) {
            fehler = true
            status = T("Teilen fehlgeschlagen: {0}", e.message ?: e.javaClass.simpleName)
        }
    }

    /** Fertige Datei über das Teilen-Menü anbieten. */
    fun teilen(a: Activity) {
        val f = datei ?: return
        try {
            val uri = FileProvider.getUriForFile(a, a.packageName + ".dateien", f)
            val senden = Intent(Intent.ACTION_SEND)
                .setType("application/zip")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, f.name)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            a.startActivity(Intent.createChooser(senden, T("Messdaten teilen")))
        } catch (e: Exception) {
            fehler = true
            status = T("Teilen fehlgeschlagen: {0}", e.message ?: e.javaClass.simpleName)
        }
    }
}
