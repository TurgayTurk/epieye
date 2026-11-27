package com.example.epiwatch.mobile

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Updates ohne Google Play.
 *
 * - Die Handy-App fragt höchstens einmal am Tag (Schalter „Nach Updates suchen“, Standard an) bei GitHub nach dem
 *   neuesten Release. Dabei werden keine persönlichen Daten gesendet – GitHub sieht nur die IP-Adresse.
 * - „Aktualisieren“ lädt `epieye-phone.apk` direkt in eine Installations-Sitzung von Android (PackageInstaller) und
 *   öffnet den Bestätigungs-Dialog. Einstellungen bleiben erhalten (gleiche App-ID und gleicher Schlüssel).
 * - Die Uhr kann sich nicht selbst aktualisieren (Wear OS: nur per ADB) → [UhrUpdateDialog] mit Anleitung.
 *
 * Release-Dateien müssen immer `epieye-phone.apk` und `epieye-watch.apk` heißen (siehe Website-Download-Knöpfe).
 */
object Updates {
    private const val API = "https://api.github.com/repos/TurgayTurk/epieye/releases/latest"
    const val RELEASES = "https://github.com/TurgayTurk/epieye/releases"
    const val APK_UHR = "$RELEASES/latest/download/epieye-watch.apk"
    private const val TAG = "EpiEye"
    private const val TAG_MS = 24L * 60 * 60 * 1000

    /** Neuestes Release, wenn es neuer ist als die installierte Handy-App. */
    class Info(val version: String, val seite: String, val apkHandy: String?)

    /** Für die Anzeige: neues Release (oder null), laufender Download in Prozent (oder null). */
    var neu by mutableStateOf<Info?>(null)
    var neuesteVersion by mutableStateOf("")       // neueste veröffentlichte Version (auch wenn nicht neuer)
    var fortschritt by mutableStateOf<Int?>(null)

    private val haupt = Handler(Looper.getMainLooper())
    private fun prefs(c: Context) = c.getSharedPreferences("updates", Context.MODE_PRIVATE)

    fun an(c: Context): Boolean = prefs(c).getBoolean("an", true)
    fun anSetzen(c: Context, an: Boolean) { prefs(c).edit().putBoolean("an", an).apply(); if (!an) neu = null }

    /** Versionsname ohne Build-Nummer, z. B. „0.9.0“. */
    fun eigeneVersion(c: Context): String = try {
        c.packageManager.getPackageInfo(c.packageName, 0).versionName.orEmpty()
    } catch (_: Exception) { "" }

    /** Vergleicht „0.9.0“, „v0.10.1“, „0.9.0 (1)“ – positiv, wenn [a] neuer ist als [b]. */
    fun vergleichen(a: String, b: String): Int {
        fun teile(s: String) = s.trim().removePrefix("v").substringBefore(" ").split('.', '-').map { it.toIntOrNull() ?: 0 }
        val x = teile(a); val y = teile(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrElse(i) { 0 }) - (y.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /** Gespeichertes Ergebnis der letzten Prüfung anzeigen (ohne Netz). */
    fun gespeichertLaden(c: Context) {
        val p = prefs(c)
        neuesteVersion = p.getString("version", "").orEmpty()
        neu = if (an(c) && neuesteVersion.isNotBlank() && vergleichen(neuesteVersion, eigeneVersion(c)) > 0)
            Info(neuesteVersion, p.getString("seite", RELEASES).orEmpty(), p.getString("apk", null)) else null
    }

    /**
     * Bei GitHub nachsehen. Automatisch höchstens einmal am Tag; [manuell] = sofort, Ergebnis immer melden.
     * [fertig] bekommt einen Text für die Anzeige (null = nichts zu melden).
     */
    fun pruefen(c: Context, manuell: Boolean, fertig: (String?) -> Unit = {}) {
        val app = c.applicationContext
        if (!manuell && (!an(app) || System.currentTimeMillis() - prefs(app).getLong("zeit", 0L) < TAG_MS)) {
            gespeichertLaden(app); return
        }
        Thread {
            val text: String? = try {
                val v = (URL(API).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000; readTimeout = 15_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "EpiEye-App")
                }
                val code = v.responseCode
                if (code != 200) throw IllegalStateException("HTTP $code")
                val o = JSONObject(v.inputStream.bufferedReader().use { it.readText() })
                val version = o.optString("tag_name").removePrefix("v")
                val assets = o.optJSONArray("assets")
                var apk: String? = null
                if (assets != null) for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name") == "epieye-phone.apk") apk = a.optString("browser_download_url")
                }
                prefs(app).edit().putLong("zeit", System.currentTimeMillis()).putString("version", version)
                    .putString("seite", o.optString("html_url", RELEASES)).putString("apk", apk).apply()
                if (vergleichen(version, eigeneVersion(app)) > 0) T("Neue Version {0} verfügbar", version)
                else if (manuell) T("EpiEye ist aktuell ({0})", eigeneVersion(app)) else null
            } catch (e: Exception) {
                Log.w(TAG, "Update-Prüfung fehlgeschlagen", e)
                if (manuell) T("Update-Prüfung fehlgeschlagen: {0}", e.message ?: e.javaClass.simpleName) else null
            }
            haupt.post { gespeichertLaden(app); fertig(text) }
        }.start()
    }

    /**
     * Neue Handy-APK laden und installieren. Braucht die Erlaubnis „Unbekannte Apps installieren“ für EpiEye –
     * fehlt sie, öffnet sich die Einstellung und [melden] erklärt, was zu tun ist.
     */
    fun aktualisieren(a: Activity, melden: (String) -> Unit) {
        val info = neu ?: return
        val url = info.apkHandy
        if (url.isNullOrBlank()) { melden(T("Im Release fehlt die Datei epieye-phone.apk")); return }
        if (!a.packageManager.canRequestPackageInstalls()) {
            melden(T("Erlaube EpiEye „Unbekannte Apps installieren“ und tippe danach noch einmal auf „Aktualisieren“."))
            try {
                a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.packageName)))
            } catch (_: Exception) {}
            return
        }
        if (fortschritt != null) return
        fortschritt = 0
        val app = a.applicationContext
        Thread {
            val installer = app.packageManager.packageInstaller
            var sitzung: PackageInstaller.Session? = null
            try {
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                    .apply { setAppPackageName(app.packageName) }
                val id = installer.createSession(params)
                sitzung = installer.openSession(id)
                val v = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "EpiEye-App")
                }
                if (v.responseCode != 200) throw IllegalStateException("HTTP ${v.responseCode}")
                val gesamt = v.contentLengthLong
                sitzung.openWrite("epieye-phone.apk", 0, if (gesamt > 0) gesamt else -1).use { aus ->
                    v.inputStream.use { ein ->
                        val puffer = ByteArray(64 * 1024)
                        var summe = 0L
                        while (true) {
                            val n = ein.read(puffer); if (n < 0) break
                            aus.write(puffer, 0, n); summe += n
                            if (gesamt > 0) { val p = (summe * 100 / gesamt).toInt(); haupt.post { fortschritt = p } }
                        }
                    }
                    sitzung.fsync(aus)
                }
                val rueckmeldung = PendingIntent.getBroadcast(
                    app, id, Intent(app, UpdateEmpfaenger::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                sitzung.commit(rueckmeldung.intentSender)
                sitzung.close()
                haupt.post { fortschritt = 100 }
            } catch (e: Exception) {
                Log.e(TAG, "Update fehlgeschlagen", e)
                try { sitzung?.abandon() } catch (_: Exception) {}
                haupt.post {
                    fortschritt = null
                    melden(T("Update fehlgeschlagen: {0}", e.message ?: e.javaClass.simpleName))
                }
            }
        }.start()
    }

    /** Ergebnis der Installation (vom [UpdateEmpfaenger]) – Fehler werden als Toast gemeldet. */
    internal fun ergebnis(c: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val bestaetigen = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                bestaetigen?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let {
                    try { c.startActivity(it) } catch (e: Exception) { Log.e(TAG, "Bestätigung nicht startbar", e) }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> fortschritt = null   // die App wird gleich neu gestartet
            else -> {
                fortschritt = null
                val text = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Status $status"
                android.widget.Toast.makeText(c, T("Update nicht installiert: {0}", text), android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
}

/** Rückmeldung der Installations-Sitzung (Bestätigung nötig, fertig oder Fehler). */
class UpdateEmpfaenger : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Updates.ergebnis(context, intent)
}

/** Anleitung, wie die Uhr-App aktualisiert wird (Wear OS erlaubt das nur per ADB). */
@Composable
fun UhrUpdateDialog(uhrVersion: String, neueste: String, schliessen: () -> Unit) {
    val c = LocalContext.current
    val befehle = listOf(
        "adb connect IP:PORT",
        "adb install -r epieye-watch.apk"
    )
    AlertDialog(
        onDismissRequest = schliessen,
        title = { Text(T("Uhr aktualisieren")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(T("Auf der Uhr: {0} · neueste Version: {1}", uhrVersion.ifBlank { "?" }, neueste.ifBlank { "?" }),
                    style = MaterialTheme.typography.bodySmall)
                Text(T("Wear OS erlaubt Updates von außerhalb von Google Play nur per kabellosem Debugging – wie bei der ersten Installation. Einstellungen und Kontakte bleiben erhalten."),
                    style = MaterialTheme.typography.bodySmall)
                Text("1. " + T("epieye-watch.apk aus dem neuesten Release herunterladen."))
                Text("2. " + T("Uhr: Entwickleroptionen › Kabelloses Debugging einschalten, IP und Port ablesen."))
                Text("3. " + T("Am PC (oder mit einer Installer-App am Handy):"))
                for (b in befehle) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(b, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        val z = c.getSystemService(android.content.ClipboardManager::class.java)
                        z.setPrimaryClip(android.content.ClipData.newPlainText("adb", b))
                        android.widget.Toast.makeText(c, T("Kopiert"), android.widget.Toast.LENGTH_SHORT).show()
                    }) { Text(T("Kopieren")) }
                }
                Text("4. " + T("Danach Kabelloses Debugging wieder ausschalten."), fontWeight = FontWeight.Normal)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updates.APK_UHR))) } catch (_: Exception) {}
            }) { Text(T("Uhr-APK herunterladen")) }
        },
        dismissButton = { TextButton(onClick = schliessen) { Text(T("Schließen")) } }
    )
}
