package com.example.epiwatch.presentation

import android.content.Context
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.Wearable
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * „Messdaten exportieren“ (vom Handy angefordert): packt Messwerte je Sekunde (aufzeichnung/), Rohdaten der
 * Aufnahmen (kalib_roh/), Lern-Beispiele, Einstellungen und Verlauf in eine ZIP-Datei und schickt sie über einen
 * Wearable-Kanal ans Handy. Fehler gehen als Nachricht [Pfade.EXPORT_FEHLER] zurück – das Handy zeigt sie an.
 */
object Export {
    private const val TAG = "EpiEye"
    @Volatile private var laeuft = false

    fun senden(c: Context, handy: String) {
        if (laeuft) return
        laeuft = true
        val app = c.applicationContext
        Thread {
            val dp = app.createDeviceProtectedStorageContext()
            val zip = File(dp.cacheDir, "export.zip")
            try {
                Aufzeichnung.schreiben(app)   // die letzten Sekunden aus dem Puffer in die Datei
                ZipOutputStream(zip.outputStream().buffered()).use { z ->
                    fun text(name: String, inhalt: String) {
                        z.putNextEntry(ZipEntry(name)); z.write(inhalt.toByteArray(Charsets.UTF_8)); z.closeEntry()
                    }
                    fun ordner(name: String) {
                        File(dp.filesDir, name).listFiles()?.filter { it.isFile }?.sortedBy { it.name }?.forEach { f ->
                            z.putNextEntry(ZipEntry("uhr/$name/${f.name}"))
                            f.inputStream().use { it.copyTo(z) }
                            z.closeEntry()
                        }
                    }
                    val e = Einstellungen.holen(app)
                    text("uhr/info.json", JSONObject()
                        .put("app", "EpiEye").put("version", Sicherheitshinweis.version(app))
                        .put("geraet", Sicherheitshinweis.geraet()).put("arm", e.uhrArm)
                        .put("zeit", System.currentTimeMillis()).toString(2))
                    text("uhr/einstellungen.json", e.alsJson())
                    Aktivitaeten.laden(app)
                    text("uhr/aktivitaeten.json", Aktivitaeten.alsJson())
                    Protokoll.vorbereiten(app)
                    text("uhr/verlauf.json", JSONArray().apply { for (p in Protokoll.eintraege.toList()) put(Protokoll.alsJson(p)) }.toString())
                    ordner("aufzeichnung")
                    ordner("kalib_roh")
                }
                val cc = Wearable.getChannelClient(app)
                val kanal = Tasks.await(cc.openChannel(handy, Pfade.EXPORT_DATEI), 30, TimeUnit.SECONDS)
                Tasks.await(cc.getOutputStream(kanal), 30, TimeUnit.SECONDS).use { aus ->
                    zip.inputStream().use { it.copyTo(aus, 64 * 1024) }
                    aus.flush()
                }
                Log.i(TAG, "Messdaten gesendet: ${zip.length() / 1024} kB")
                Protokoll.schreiben(app, T("Messdaten ans Handy geschickt ({0} kB)", zip.length() / 1024), Art.SYSTEM)
            } catch (ex: Exception) {
                Log.e(TAG, "Export fehlgeschlagen", ex)
                try {
                    Wearable.getMessageClient(app).sendMessage(handy, Pfade.EXPORT_FEHLER,
                        (ex.message ?: ex.javaClass.simpleName).toByteArray(Charsets.UTF_8))
                } catch (_: Exception) {}
            } finally {
                zip.delete()
                laeuft = false
            }
        }.start()
    }
}
