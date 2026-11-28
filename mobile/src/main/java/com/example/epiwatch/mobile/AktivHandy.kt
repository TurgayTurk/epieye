package com.example.epiwatch.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.platform.LocalContext
import java.util.Calendar
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Aktivitäten-Bibliothek am Handy: ansehen, benennen, eigene Aktivitäten anlegen, Beispiele löschen,
 * verpasste Anfälle/Stürze nachtragen. Gespeichert und verglichen wird auf der Uhr (Aktivitaeten.kt).
 */

/** Feste Namen wie auf der Uhr (für die Übersetzung hier noch einmal aufgeführt). */
private val STANDARD_NAMEN = listOf(N("Gehen/Laufen"), N("Tanzen"), N("Klatschen"), N("Zähneputzen"), N("Sport"), N("Hausarbeit"),
        N("Alltagsbewegung/Handgesten"), N("Putzen"), N("Freudengesten"))
private val ANFALL = N("Anfall")
private val STURZ = N("Sturz")
private val UNBENANNT = N("Unbenannt")
private val ORANGE = Color(0xFFEF6C00)
private val GRUEN = Color(0xFF2E7D32)

data class HBeispiel(val id: Long, val name: String, val art: String, val zeit: Long, val quelle: Char, val werte: List<Double?>, val arm: String = "",
                    /** Ähnlichkeit zum nächsten Anfall-Beispiel in % (-1 = unbekannt); [anfallNah] = zählt als „wie Anfall“. */
                    val anfall: Int = -1, val anfallNah: Boolean = false) {
    fun kurz(): String {
        val m = werte.getOrNull(0); val mx = werte.getOrNull(1); val hz = werte.getOrNull(2)
        val puls = werte.getOrNull(7)?.let { " · ❤ %+.0f bpm".format(it) } ?: ""
        val spitz = werte.getOrNull(8)?.let { " · " + T("Spitzigkeit {0}", "%.1f".format(it)) } ?: ""
        val unr = werte.getOrNull(11)?.let { " · " + T("Unregelmäßig {0}", "%.2f".format(it)) } ?: ""
        return "Ø %.1f · Max %.1f · %.1f Hz".format(m ?: 0.0, mx ?: 0.0, hz ?: 0.0) + spitz + unr + puls
    }
}

data class AktivDaten(
    val beispiele: List<HBeispiel>,
    val namen: List<String>,
    val widersprueche: List<String>,
    val unterscheidbar: Map<String, Boolean>,
    val profile: List<HProfil> = emptyList(),
) {
    companion object {
        fun ausJson(json: String): AktivDaten {
            val o = JSONObject(json)
            val b = o.optJSONArray("beispiele") ?: JSONArray()
            val liste = (0 until b.length()).map {
                val e = b.getJSONObject(it)
                val m = e.optJSONArray("m") ?: JSONArray()
                HBeispiel(e.getLong("id"), e.getString("name"), e.optString("art", "ALLTAG"), e.optLong("zeit"),
                    e.optString("quelle", "F").firstOrNull() ?: 'F',
                    (0 until m.length()).map { i -> if (m.isNull(i)) null else m.optDouble(i) }, e.optString("arm", ""),
                    e.optInt("anfall", -1), e.optBoolean("anfallNah", false))
            }
            fun strings(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.getString(it) }
            val u = o.optJSONArray("unterscheidbar") ?: JSONArray()
            return AktivDaten(
                beispiele = liste,
                namen = (strings(o.optJSONArray("standard")) + strings(o.optJSONArray("eigene"))).distinct(),
                widersprueche = strings(o.optJSONArray("widersprueche")),
                profile = (o.optJSONArray("profile") ?: JSONArray()).let { a ->
                    (0 until a.length()).map { i ->
                        val p = a.getJSONObject(i)
                        HProfil(p.getLong("id"), p.optString("name"), !p.isNull("lage") && p.optJSONArray("lage") != null,
                            p.optInt("winkel", 30), p.optInt("prozent", 70), p.optString("notiz"), p.optBoolean("an", true))
                    }
                },
                unterscheidbar = (0 until u.length()).associate { u.getJSONObject(it).let { x -> x.getString("name") to x.optBoolean("unterscheidbar", true) } },
            )
        }
    }
}

/** Eigenes Anfall-Profil (Lage, in der Anfälle kommen). */
data class HProfil(val id: Long, val name: String, val hatLage: Boolean, val winkel: Int, val prozent: Int, val notiz: String, val an: Boolean)

/**
 * Eigene Anfall-Profile: Lagen/Situationen, in denen (aus Erfahrung) Anfälle kommen. In dieser Lage gilt eine
 * niedrigere Stärke-Grenze. Die Lage wird an der Uhr gemessen („Lage jetzt aufnehmen“ – dabei so liegen/sitzen/stehen).
 */
@Composable
fun ProfileBereich(a: AktivDaten?, senden: (String) -> Unit) {
    Text(T("Lagen, in denen deine Anfälle kommen (z. B. im Bett liegend). Liegt die Uhr so, reagiert sie empfindlicher. Zum Aufnehmen der Lage so hinlegen/setzen, wie es dann ist."),
        style = MaterialTheme.typography.bodySmall)
    for (p in a?.profile.orEmpty()) {
        var notiz by remember(p.id, p.notiz) { mutableStateOf(p.notiz) }
        fun speichern(prozent: Int = p.prozent, winkel: Int = p.winkel, an: Boolean = p.an, n: String = notiz) =
            senden("profil|${p.id}|$prozent|$winkel|${if (an) "1" else "0"}|$n")
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(checked = p.an, onCheckedChange = { speichern(an = it) })
            }
            Text(if (p.hatLage) T("Lage aufgenommen ✓") else T("Lage fehlt – bitte aufnehmen"),
                color = if (p.hatLage) GRUEN else ORANGE, style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(T("Grenze dort"), modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { speichern(prozent = (p.prozent - 10).coerceAtLeast(30)) }) { Text("−") }
                Text(" ${p.prozent} % ")
                OutlinedButton(onClick = { speichern(prozent = (p.prozent + 10).coerceAtMost(100)) }) { Text("+") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(T("Abweichung bis"), modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { speichern(winkel = (p.winkel - 5).coerceAtLeast(10)) }) { Text("−") }
                Text(" ${p.winkel}° ")
                OutlinedButton(onClick = { speichern(winkel = (p.winkel + 5).coerceAtMost(90)) }) { Text("+") }
            }
            OutlinedTextField(notiz, { notiz = it.take(200) }, label = { Text(T("Notiz (z. B. Puls, Dauer, Tageszeit)")) },
                modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { senden("profilLage|${p.id}") }) { Text(T("Lage jetzt aufnehmen")) }
                if (notiz != p.notiz) Button(onClick = { speichern() }) { Text(T("Notiz speichern")) }
                TextButton(onClick = { senden("profilLoeschen|${p.id}") }) { Text("✕") }
            }
        }
        HorizontalDivider()
    }
    var neu by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(neu, { neu = it.take(30) }, label = { Text(T("Neues Profil (z. B. Im Bett)")) }, singleLine = true,
            modifier = Modifier.weight(1f))
        Button(onClick = { if (neu.isNotBlank()) { senden("profilNeu|" + neu.trim()); neu = "" } }) { Text("＋") }
    }
}

/** Eigenen Namen für eine Aktivität eingeben (wird auf der Uhr in die Liste aufgenommen). */
@Composable
fun EigenerNameDialog(abbrechen: () -> Unit, ok: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = abbrechen,
        title = { Text(T("Eigener Name")) },
        text = {
            OutlinedTextField(text, { text = it.take(30) }, singleLine = true, label = { Text(T("z. B. Gartenarbeit")) })
        },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { ok(text.trim()) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = abbrechen) { Text(T("Abbrechen")) } },
    )
}

private fun quelleText(q: Char) = when (q) {
    'K' -> T("Kalibrierung")
    'N' -> T("nachgetragen")
    'S' -> T("vorinstalliert")
    else -> T("Fehlalarm")
}

private val zeitFormat = SimpleDateFormat("dd.MM. HH:mm", Locale.getDefault())

/**
 * Bereich „Aktivitäten & Lernen“ (in den Einstellungen).
 * @param senden Befehl an die Uhr (Pfade.AKTIV)
 */
@Composable
fun AktivitaetenBereich(a: AktivDaten?, aufnehmen: (String) -> Unit, senden: (String) -> Unit) {
    if (a == null) {
        Text(T("Noch keine Daten von der Uhr."), style = MaterialTheme.typography.bodySmall)
        return
    }
    for (w in a.widersprueche) Text("⚠ $w", color = ORANGE, style = MaterialTheme.typography.bodySmall)

    var offen by remember { mutableStateOf("") }
    val alleNamen = (a.namen + a.beispiele.map { it.name }).distinct().sortedBy { if (it == UNBENANNT) 0 else 1 }
    val gruppen = listOf(ANFALL, STURZ) + alleNamen.filter { it != ANFALL && it != STURZ }
    for (n in gruppen) {
        val l = a.beispiele.filter { it.name == n }
        if (l.isEmpty() && (n == STURZ || n == UNBENANNT)) continue   // „Anfall“ immer zeigen (Nachstellen aufnehmen)
        val ok = a.unterscheidbar[n] ?: true
        Row(
            Modifier.fillMaxWidth().clickable { offen = if (offen == n) "" else n }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(T(n), modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium,
                color = if (n == UNBENANNT) ORANGE else Color.Unspecified)
            Text(
                when {
                    n == ANFALL || n == STURZ -> T("{0} Beispiele", l.size)
                    l.isEmpty() -> T("noch keine Beispiele")
                    !ok -> T("{0} Beispiele · ⚠ wie Anfall", l.size)
                    else -> T("{0} Beispiele · ✓", l.size)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (!ok) ORANGE else if (l.isNotEmpty()) GRUEN else Color.Unspecified
            )
            Text(if (offen == n) "  ▴" else "  ▾")
        }
        if (offen == n) {
            Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for (b in l.sortedByDescending { it.zeit }) BeispielZeile(b, a.namen, senden)
                if (n != UNBENANNT && n != STURZ) {
                    OutlinedButton(onClick = { aufnehmen(n) }) {
                        Text(if (n == ANFALL) T("Anfall nachstellen (aufnehmen)") else T("Jetzt aufnehmen"))
                    }
                }
                if (n in a.namen && n !in STANDARD_NAMEN) {
                    TextButton(onClick = { senden("aktivLoeschen|$n") }) { Text(T("Aktivität „{0}“ entfernen", n), color = ORANGE) }
                }
            }
        }
        HorizontalDivider()
    }

    // eigene Aktivität anlegen
    var neu by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(neu, { neu = it.take(30) }, label = { Text(T("Eigene Aktivität")) }, singleLine = true,
            modifier = Modifier.weight(1f))
        Button(onClick = { if (neu.isNotBlank()) { senden("eigene|" + neu.trim()); neu = "" } }) { Text("＋") }
    }
}

@Composable
private fun BeispielZeile(b: HBeispiel, namen: List<String>, senden: (String) -> Unit) {
    var menue by remember { mutableStateOf(false) }
    var eigenerName by remember { mutableStateOf(false) }
    if (eigenerName) EigenerNameDialog({ eigenerName = false }) { n -> eigenerName = false; senden("umbenennen|${b.id}|ALLTAG|$n") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(zeitFormat.format(Date(b.zeit)) + " · " + quelleText(b.quelle) +
                when (b.arm) { "L" -> " · " + T("links"); "R" -> " · " + T("rechts"); else -> "" },
                style = MaterialTheme.typography.bodySmall)
            Text(b.kurz(), style = MaterialTheme.typography.bodySmall)
            if (b.anfall >= 0) Text(
                if (b.anfallNah) T("⚠ ähnelt einem Anfall ({0} %) – löst weiter Alarm aus", b.anfall)
                else T("Anfall-Ähnlichkeit {0} %", b.anfall),
                style = MaterialTheme.typography.bodySmall,
                color = if (b.anfallNah) ORANGE else Color.Unspecified
            )
        }
        Column {
            TextButton(onClick = { menue = true }) { Text(T("Benennen")) }
            DropdownMenu(expanded = menue, onDismissRequest = { menue = false }) {
                for (n in namen) DropdownMenuItem(text = { Text(T(n)) }, onClick = { menue = false; senden("umbenennen|${b.id}|ALLTAG|$n") })
                DropdownMenuItem(text = { Text(T("Doch ein Anfall")) }, onClick = { menue = false; senden("umbenennen|${b.id}|ANFALL|$ANFALL") })
                DropdownMenuItem(text = { Text(T("Sturz")) }, onClick = { menue = false; senden("umbenennen|${b.id}|STURZ|$STURZ") })
                DropdownMenuItem(text = { Text(T("＋ Eigener Name …")) }, onClick = { menue = false; eigenerName = true })
            }
        }
        TextButton(onClick = { senden("loeschen|${b.id}") }) { Text("✕") }
    }
}

/** Was Samsung Health (Health Connect) für den Zeitraum hat. */
@Composable
private fun GesundheitAnzeige(g: Gesundheit.Ergebnis) {
    if (g.fehler.isNotEmpty()) {
        Text(g.fehler, color = ORANGE, style = MaterialTheme.typography.bodySmall)
        return
    }
    val uhr = SimpleDateFormat("HH:mm", Locale.getDefault())
    if (g.puls.isEmpty()) {
        Text(T("Kein Puls gespeichert in diesem Zeitraum."), style = MaterialTheme.typography.bodySmall)
    } else {
        Text(T("Puls: Ø {0} · min {1} · max {2} ({3} Werte)", g.pulsMittel, g.pulsMin, g.pulsMax, g.puls.size),
            fontWeight = FontWeight.Medium)
        // je Minute der höchste Wert – so sieht man einen Anstieg
        val jeMinute = g.puls.groupBy { it.first / 60_000L }.toSortedMap().map { (m, l) -> m * 60_000L to l.maxOf { it.second } }
        Text(jeMinute.takeLast(30).joinToString(" · ") { "${uhr.format(Date(it.first))} ${it.second}" },
            style = MaterialTheme.typography.bodySmall)
    }
    Text(T("Schritte: {0}", g.schritte), style = MaterialTheme.typography.bodySmall)
    if (g.schlaf.isNotEmpty()) {
        Text(T("Schlaf: {0}", g.schlaf.joinToString(", ") { "${uhr.format(Date(it.first))}–${uhr.format(Date(it.second))}" }),
            style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * Verpassten Anfall / Sturz (oder eine Aktivität) nachtragen: Zeitpunkt und Dauer wählen,
 * die Uhr nimmt die Messwerte aus ihrer Aufzeichnung als Beispiel.
 */
@Composable
fun NachtragenBereich(
    namen: List<String>,
    aufzeichnungStunden: Int,
    /** Puls/Schritte/Schlaf aus Health Connect holen (fragt bei Bedarf nach der Erlaubnis). */
    gesundheitHolen: (von: Long, bis: Long, fertig: (Gesundheit.Ergebnis) -> Unit) -> Unit,
    senden: (String) -> Unit,
) {
    var gesundheit by remember { mutableStateOf<Gesundheit.Ergebnis?>(null) }
    var laedt by remember { mutableStateOf(false) }
    // Beginn: Standard vor 30 Minuten, auf die volle Minute
    var beginn by remember { mutableLongStateOf((System.currentTimeMillis() - 30 * 60_000L) / 60_000L * 60_000L) }
    val kontext = LocalContext.current
    var dauerS by remember { mutableIntStateOf(60) }
    var wahl by remember { mutableStateOf(ANFALL) }
    var menue by remember { mutableStateOf(false) }
    var gesendet by remember { mutableStateOf("") }
    var eigenerNameNachtragen by remember { mutableStateOf(false) }
    if (eigenerNameNachtragen) EigenerNameDialog({ eigenerNameNachtragen = false }) { n -> eigenerNameNachtragen = false; wahl = n }
    val kal = Calendar.getInstance().apply { timeInMillis = beginn }
    val zuAlt = beginn < System.currentTimeMillis() - aufzeichnungStunden * 3_600_000L
    val zukunft = beginn > System.currentTimeMillis()

    Text(T("Gab es einen Anfall oder Sturz, den die Uhr nicht erkannt hat? Zeitpunkt wählen – die Uhr nimmt ihre Messwerte als Beispiel."),
        style = MaterialTheme.typography.bodySmall)
    // Beginn: Datum und Uhrzeit antippen → Kalender bzw. Uhr von Android
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(T("Beginn"), modifier = Modifier.weight(1f))
        OutlinedButton(onClick = {
            android.app.DatePickerDialog(kontext, { _, j, m, t ->
                beginn = Calendar.getInstance().apply { timeInMillis = beginn; set(j, m, t) }.timeInMillis
            }, kal.get(Calendar.YEAR), kal.get(Calendar.MONTH), kal.get(Calendar.DAY_OF_MONTH)).apply {
                datePicker.maxDate = System.currentTimeMillis()
            }.show()
        }) { Text(SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(beginn))) }
        OutlinedButton(onClick = {
            android.app.TimePickerDialog(kontext, { _, h, min ->
                beginn = Calendar.getInstance().apply {
                    timeInMillis = beginn; set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, min); set(Calendar.SECOND, 0)
                }.timeInMillis
            }, kal.get(Calendar.HOUR_OF_DAY), kal.get(Calendar.MINUTE), true).show()
        }) { Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(beginn))) }
    }
    if (zuAlt) Text(T("So alte Messwerte hat die Uhr nicht mehr (aufgehoben werden {0} h).", aufzeichnungStunden),
        color = ORANGE, style = MaterialTheme.typography.bodySmall)
    if (zukunft) Text(T("Der Beginn liegt in der Zukunft."), color = ORANGE, style = MaterialTheme.typography.bodySmall)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(T("Dauer"), modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { dauerS = (dauerS - 10).coerceAtLeast(10) }) { Text("−") }
        Text(" $dauerS s ")
        OutlinedButton(onClick = { dauerS = (dauerS + 10).coerceAtMost(600) }) { Text("+") }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(T("Was war es?"), modifier = Modifier.weight(1f))
        Column {
            OutlinedButton(onClick = { menue = true }) { Text(T(wahl)) }
            DropdownMenu(expanded = menue, onDismissRequest = { menue = false }) {
                for (n in listOf(ANFALL, STURZ) + namen) DropdownMenuItem(text = { Text(T(n)) }, onClick = { wahl = n; menue = false })
                DropdownMenuItem(text = { Text(T("＋ Eigener Name …")) }, onClick = { menue = false; eigenerNameNachtragen = true })
            }
        }
    }
    // Samsung Health (über Health Connect): Puls, Schritte, Schlaf rund um den Zeitraum (±10 min)
    OutlinedButton(enabled = !zukunft && !laedt, onClick = {
        laedt = true
        gesundheitHolen(beginn - 10 * 60_000L, beginn + dauerS * 1000L + 10 * 60_000L) { gesundheit = it; laedt = false }
    }) { Text(if (laedt) T("Lade …") else T("Puls & Schritte aus Samsung Health")) }
    gesundheit?.let { g -> GesundheitAnzeige(g) }

    Button(enabled = !zuAlt && !zukunft, onClick = {
        val art = when (wahl) { ANFALL -> "ANFALL"; STURZ -> "STURZ"; else -> "ALLTAG" }
        val info = gesundheit?.takeIf { it.fehler.isEmpty() && (it.puls.isNotEmpty() || it.schritte > 0) }?.let { g ->
            "Samsung Health: " + (if (g.puls.isNotEmpty()) "❤ Ø ${g.pulsMittel} · max ${g.pulsMax} · " else "") + "👣 ${g.schritte}"
        } ?: ""
        senden("nachtragen|$art|$wahl|$beginn|${beginn + dauerS * 1000L}|$info")
        gesendet = T("An die Uhr geschickt – Ergebnis steht im Verlauf.")
    }) { Text(T("Nachtragen")) }
    if (gesendet.isNotEmpty()) Text(gesendet, style = MaterialTheme.typography.bodySmall, color = GRUEN)
}
