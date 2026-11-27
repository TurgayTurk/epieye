package com.example.epiwatch.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Schritte, um die Uhr-App ohne Google Play auf die Uhr zu bringen (deutsche Schlüssel für T()). */
private val SCHRITTE = listOf(
    N("Lade die Uhr-APK aus demselben GitHub-Release wie diese App herunter – nur dann passen beide zusammen."),
    N("Uhr: Einstellungen › Info zur Uhr › Software-Informationen › Softwareversion mehrmals antippen, bis die Entwickleroptionen frei sind."),
    N("Uhr: Entwickleroptionen › ADB-Debugging und Kabelloses Debugging einschalten. Uhr und Handy bzw. PC im selben WLAN."),
    N("Installieren: am PC mit „adb connect“ und „adb install“ oder am Handy mit einer Installer-App für Wear OS (z. B. Wear Installer 2, GeminiMan)."),
    N("Gleich danach die Tiefschlaf-Ausnahme setzen (ohne sie kommt ein Alarm bei ruhigem Arm zu spät): adb shell dumpsys deviceidle whitelist +io.github.turgayturk.epieye"),
    N("Danach Kabelloses Debugging wieder ausschalten und EpiEye auf der Uhr einmal öffnen."),
)

/**
 * Statt der Status-Seite, wenn eine Uhr verbunden ist, auf der EpiEye fehlt.
 * EpiEye läuft auf der Uhr – ohne Uhr-App kann die Handy-App nichts tun.
 */
@Composable
fun UhrAppFehlt(modifier: Modifier, uhr: String, erneut: () -> Unit, download: () -> Unit) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("⌚ " + T("Uhr-App fehlt"), style = MaterialTheme.typography.headlineSmall)
        Text(T("Die Uhr {0} ist verbunden, aber EpiEye ist dort noch nicht installiert. Die Überwachung läuft auf der Uhr – die Handy-App ergänzt sie nur (Einstellungen, Verlauf, Notruf über das Handy).", uhr))
        Text(T("So kommt EpiEye auf die Uhr:"), fontWeight = FontWeight.Medium)
        SCHRITTE.forEachIndexed { i, s ->
            Row {
                Text("${i + 1}.  ", fontWeight = FontWeight.Bold)
                Text(T(s), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Button(onClick = download, Modifier.fillMaxWidth()) { Text(T("GitHub-Release öffnen")) }
        OutlinedButton(onClick = erneut, Modifier.fillMaxWidth()) { Text(T("Erneut prüfen")) }
    }
}
