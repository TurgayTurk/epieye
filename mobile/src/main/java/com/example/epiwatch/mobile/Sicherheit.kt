package com.example.epiwatch.mobile

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Sicherheitshinweis „kein Medizinprodukt“: erscheint nach jedem Neustart der App einmal, vor allem anderen.
 * Beim ersten Mal (bzw. nach einer neuen [VERSION]) muss „gelesen und verstanden“ angehakt werden.
 * Notruf, SMS und Verbindung zur Uhr laufen im Hintergrund weiter – der Hinweis hält nichts davon auf.
 *
 * Gleiche Texte wie auf der Uhr (app/Sicherheit.kt). Wird der Hinweis inhaltlich geändert,
 * [VERSION] erhöhen – dann muss er neu bestätigt werden.
 */
object Sicherheitshinweis {
    const val VERSION = 1

    /** Pro Prozess einmal: nach Neustart der App oder der Uhr wieder zeigen. */
    var gezeigt = false

    const val COPYRIGHT = "© 2026 Turgay Türk"
    const val LIZENZ_LINK = "gnu.org/licenses/gpl-3.0"

    /** Kurzfassung für die Uhr (deutsche Schlüssel für T()). */
    val KURZ = listOf(
        N("Kein Medizinprodukt. Kann Anfälle übersehen und Fehlalarme geben."),
        N("Ersetzt keine ärztliche Behandlung, keine Aufsicht und keinen Notruf."),
        N("Frag deine Neurologin oder deinen Neurologen, ob EpiEye für dich passt."),
    )

    /** Ausführlich (wie am Handy). */
    val PUNKTE = listOf(
        N("EpiEye ist ein privates, kostenloses Projekt und kein Medizinprodukt. Es ist nicht zertifiziert und nicht klinisch geprüft."),
        N("Die App kann Anfälle übersehen und Fehlalarme auslösen. Anfälle mit wenig Bewegung (z. B. Absencen) erkennt sie meist nicht."),
        N("Sie funktioniert nur, wenn die Uhr getragen wird, geladen ist und Handy oder Mobilfunk erreichbar sind."),
        N("Sie ersetzt nicht ärztliche Behandlung, Aufsicht durch andere Menschen oder den Notruf (in der EU 112)."),
        N("Ändere deine Medikamente oder Vorsichtsmaßnahmen nicht wegen dieser App."),
        N("Die Nutzung erfolgt auf eigene Verantwortung, ohne Gewährleistung (GNU GPL v3)."),
        N("Sprich mit deiner Neurologin oder deinem Neurologen über professionelle Überwachung und darüber, ob EpiEye für dich sinnvoll ist."),
    )

    private fun prefs(c: Context) = c.getSharedPreferences("hinweis", Context.MODE_PRIVATE)

    fun bestaetigt(c: Context): Boolean = prefs(c).getInt("version", 0) >= VERSION
    fun bestaetigtAm(c: Context): Long = prefs(c).getLong("am", 0L)

    /** „Bei jedem Start erinnern“ (Standard an). Aus = nur, solange die aktuelle [VERSION] noch nicht bestätigt ist. */
    fun immerZeigen(c: Context): Boolean = prefs(c).getBoolean("immer", true)
    fun immerZeigenSetzen(c: Context, an: Boolean) { prefs(c).edit().putBoolean("immer", an).apply() }
    /** Wird vom Handy gesetzt: Änderung des Schalters auch an die Uhr schicken. */
    var beiAenderung: ((Boolean) -> Unit)? = null

    /** Muss der Hinweis jetzt (nach einem Start) noch erscheinen? */
    fun faellig(c: Context): Boolean = !gezeigt && (immerZeigen(c) || !bestaetigt(c))

    fun bestaetigen(c: Context) {
        gezeigt = true
        prefs(c).edit().putInt("version", VERSION).putLong("am", System.currentTimeMillis()).apply()
    }

    /** App-Version für Anzeige und Fehlerberichte, z. B. „0.9.0 (1)“. */
    fun version(c: Context): String = try {
        val i = c.packageManager.getPackageInfo(c.packageName, 0)
        "${i.versionName} (${i.longVersionCode})"
    } catch (_: Exception) { "?" }

    /** Version + wann diese Version installiert wurde – zeigt sofort, ob ein neuer Build drauf ist. */
    fun versionLang(c: Context): String = try {
        val i = c.packageManager.getPackageInfo(c.packageName, 0)
        version(c) + " · " + java.text.SimpleDateFormat("dd.MM. HH:mm", java.util.Locale.GERMANY).format(java.util.Date(i.lastUpdateTime))
    } catch (_: Exception) { version(c) }

    /** Gerät und Android-Version, z. B. „SM-L715F · Android 16“. */
    fun geraet(): String = "${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}"
}

/**
 * Ganzer Bildschirm mit dem Sicherheitshinweis und „Über EpiEye“ (Version, Copyright, Lizenz).
 * @param ansehen true = aus den Einstellungen geöffnet (nur „Schließen“), false = beim Start (bestätigen).
 */
@Composable
fun SicherheitshinweisSeite(ansehen: Boolean, fertig: () -> Unit) {
    val c = LocalContext.current
    val schonBestaetigt = remember { Sicherheitshinweis.bestaetigt(c) }
    var gelesen by remember { mutableStateOf(false) }
    val farben = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("⚠ " + T("Wichtiger Sicherheitshinweis"), style = MaterialTheme.typography.headlineSmall, color = farben.error)
            for (p in Sicherheitshinweis.PUNKTE) {
                Row {
                    Text("•  ", fontWeight = FontWeight.Bold)
                    Text(T(p), style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (!ansehen) {
                if (schonBestaetigt) {
                    Button(onClick = fertig, Modifier.fillMaxWidth()) { Text(T("Verstanden")) }
                } else {
                    Row(
                        Modifier.fillMaxWidth().clickable { gelesen = !gelesen },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = gelesen, onCheckedChange = { gelesen = it })
                        Text(T("Ich habe das gelesen und verstanden."))
                    }
                    Button(onClick = { Sicherheitshinweis.bestaetigen(c); fertig() }, Modifier.fillMaxWidth(), enabled = gelesen) {
                        Text(T("Weiter"))
                    }
                }
            }
            if (ansehen) {
                var immer by remember { mutableStateOf(Sicherheitshinweis.immerZeigen(c)) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(T("Bei jedem Start erinnern"))
                        Text(T("Aus = nur noch, wenn sich der Hinweis ändert."), style = MaterialTheme.typography.bodySmall, color = farben.onSurfaceVariant)
                    }
                    Switch(checked = immer, onCheckedChange = { immer = it; Sicherheitshinweis.immerZeigenSetzen(c, it); Sicherheitshinweis.beiAenderung?.invoke(it) })
                }
            }
            HorizontalDivider()
            Text(T("Über EpiEye"), style = MaterialTheme.typography.titleMedium, color = farben.primary)
            Text(T("Version {0}", Sicherheitshinweis.versionLang(c)), style = MaterialTheme.typography.bodySmall)
            Text(Sicherheitshinweis.COPYRIGHT, style = MaterialTheme.typography.bodySmall)
            Text(
                T("Freie Software unter der GNU General Public License v3. Du darfst sie nutzen, ändern und weitergeben – ohne jede Gewährleistung. Lizenztext: {0}", Sicherheitshinweis.LIZENZ_LINK),
                style = MaterialTheme.typography.bodySmall
            )
            val am = Sicherheitshinweis.bestaetigtAm(c)
            if (am > 0) Text(
                T("Hinweis bestätigt am {0}", SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(am))),
                style = MaterialTheme.typography.bodySmall, color = farben.onSurfaceVariant
            )
            if (ansehen) Button(onClick = fertig, Modifier.fillMaxWidth()) { Text(T("Schließen")) }
        }
    }
}
