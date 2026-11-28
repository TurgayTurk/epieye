package com.example.epiwatch.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sqrt

/*
 * Kalibrieren vom Handy aus: Das Handy ist Fernbedienung und großer Bildschirm, gemessen wird an der Uhr.
 * Die Uhr schickt ihren Zustand ([Pfade.KALIB_STATUS]), das Handy schickt Befehle ([Pfade.KALIB]).
 * Schritte (Namen, Anleitungen, Bilder) müssen mit der Uhr (Kalibrator.kt) übereinstimmen.
 */

private data class HSchritt(val name: String, val anleitung: String, val bild: Bild, val soll: Boolean = false)

/** Name des Schritts „Anfall nachstellen“; „Zittern“ = alter Name (gespeicherte Ergebnisse vor v62). */
const val ANFALL_SCHRITT = "Anfall nachstellen"
fun istAnfallSchritt(name: String) = name == ANFALL_SCHRITT || name == N("Zittern")

/** Anleitung aus mehreren Zeilen (je Zeile ein Übersetzungs-Schlüssel) übersetzen. */
fun anleitungText(a: String): String = a.split("\n").filter { it.isNotBlank() }.joinToString("\n") { T(it) }

private val ANFALL = listOf(
    HSchritt(N("Ruhig"), N("Arm ruhig auf den Tisch legen"), Bild.RUHIG),
    HSchritt(N("Gehen"), N("Normal durch den Raum gehen"), Bild.GEHEN),
    HSchritt(N("Zähneputzen"), N("Zähne putzen oder ähnlich schnelle Handbewegung – egal, an welcher Hand die Uhr ist"), Bild.ZAEHNE),
    // Anleitung und Bild schickt die Uhr (passend zu den gewählten Anfallsarten)
    HSchritt(N("Anfall nachstellen"), "", Bild.SITZEN),
)

private val STURZ = listOf(
    HSchritt(N("Klatschen"), N("Kräftig in die Hände klatschen"), Bild.KLATSCHEN),
    HSchritt(N("Auf den Tisch hauen"), N("Mit der Uhr-Hand abwechselnd mit der Faust und der flachen Hand kräftig auf den Tisch hauen"), Bild.TISCH),
    HSchritt(
        N("Sturz"),
        N("Nur auf weicher Unterlage! Auf dem Bett stehen, seitlich oder nach hinten auf die Matratze fallen lassen und liegen bleiben, bis es piept."),
        Bild.STURZ, soll = true
    ),
)

private const val STURZ_MIN_G = 1.5f
private val GRUEN = Color(0xFF2E7D32)
private val ORANGE = Color(0xFFEF6C00)

/** Ein gemessener Durchlauf (wie auf der Uhr). */
data class HDurchlauf(val mittel: Float, val max: Float, val hz: Float)

/** Zustand der Kalibrierung, wie ihn die Uhr meldet. */
data class KalibStatus(
    val offen: Boolean,
    val sturz: Boolean,
    /** Eine Aktivität aus der Bibliothek wird aufgenommen (Name in [name]). */
    val aktiv: Boolean,
    val name: String,
    /** Namen der Schritte in diesem Durchgang (Kurz-Kalibrierung lässt welche weg). */
    val schritteNamen: List<String>,
    /** Anleitungen (Zeilen = Übersetzungs-Schlüssel) und Bilder der Schritte, wie die Uhr sie meldet. */
    val anleitungen: List<String> = emptyList(),
    val bilder: List<String> = emptyList(),
    /** Höchster Ø-Wert der weggelassenen Alltags-Schritte aus der Aktivitäten-Liste. */
    val alltagBib: Float,
    val stufe: String,
    val schritt: Int,
    val durchlauf: Int,
    val sekunden: Int,
    val staerke: Float,
    val maxG: Float,
    val fehler: String,
    val n: Int,
    val dauer: Int,
    val pause: Int,
    val jetzt: List<HDurchlauf>,
    val laeufe: List<List<HDurchlauf>>,
    val alltag: Float,
    val fall: Float,
    val grenze: Float,
) {
    companion object {
        private fun liste(a: JSONArray?): List<HDurchlauf> {
            if (a == null) return emptyList()
            return (0 until a.length()).map {
                val d = a.getJSONArray(it)
                HDurchlauf(d.optDouble(0).toFloat(), d.optDouble(1).toFloat(), d.optDouble(2).toFloat())
            }
        }

        fun ausJson(json: String): KalibStatus {
            val o = JSONObject(json)
            val l = o.optJSONArray("laeufe") ?: JSONArray()
            return KalibStatus(
                offen = o.optBoolean("offen"),
                sturz = o.optString("art") == "STURZ",
                aktiv = o.optString("art") == "AKTIVITAET",
                name = o.optString("name"),
                schritteNamen = (o.optJSONArray("schritte") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) } },
                anleitungen = (o.optJSONArray("anleitungen") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) } },
                bilder = (o.optJSONArray("bilder") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) } },
                alltagBib = o.optDouble("alltagBib", 0.0).toFloat(),
                stufe = o.optString("stufe", "ANLEITUNG"),
                schritt = o.optInt("schritt"),
                durchlauf = o.optInt("durchlauf"),
                sekunden = o.optInt("sekunden"),
                staerke = o.optDouble("staerke", 0.0).toFloat(),
                maxG = o.optDouble("maxG", 0.0).toFloat(),
                fehler = o.optString("fehler"),
                n = o.optInt("n", 3),
                dauer = o.optInt("dauer", 10),
                pause = o.optInt("pause", 8),
                jetzt = liste(o.optJSONArray("jetzt")),
                laeufe = (0 until l.length()).map { liste(l.getJSONArray(it)) },
                alltag = o.optDouble("alltag", 0.0).toFloat(),
                fall = o.optDouble("fall", 0.0).toFloat(),
                grenze = o.optDouble("grenze", 0.0).toFloat(),
            )
        }
    }
}

private fun mittel(w: List<Float>) = if (w.isEmpty()) 0f else w.average().toFloat()
private fun streu(w: List<Float>): Float {
    if (w.size < 2) return 0f
    val m = mittel(w)
    return sqrt(w.sumOf { ((it - m) * (it - m)).toDouble() }.toFloat() / (w.size - 1))
}

private fun durchlaufText(sturz: Boolean, d: HDurchlauf) =
    if (sturz) "%.1f g".format(d.max) else "Ø %.1f · Max %.1f · %.1f Hz".format(d.mittel, d.max, d.hz)

private fun zusammenfassung(sturz: Boolean, l: List<HDurchlauf>): String {
    if (l.isEmpty()) return ""
    return if (sturz) {
        val g = l.map { it.max }
        T("Ø {0} ± {1} g · stärkster {2} g", "%.1f".format(mittel(g)), "%.1f".format(streu(g)), "%.1f".format(g.max()))
    } else {
        val m = l.map { it.mittel }
        val hz = l.map { it.hz }
        T("Ø {0} ± {1} · {2} ± {3} Hz", "%.1f".format(mittel(m)), "%.1f".format(streu(m)), "%.1f".format(mittel(hz)), "%.1f".format(streu(hz)))
    }
}

/** Anleitungs-Bild für eine Aktivität (wie auf der Uhr). */
fun bildFuer(name: String): Bild = when (name) {
    "Zähneputzen" -> Bild.ZAEHNE
    "Klatschen" -> Bild.KLATSCHEN
    "Anfall" -> Bild.ZITTERN
    else -> Bild.GEHEN
}

/** Warten auf die erste Antwort der Uhr. */
@Composable
fun KalibWarten(modifier: Modifier, abbrechen: () -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(40.dp))
        CircularProgressIndicator()
        Text(T("Warte auf die Uhr …"), style = MaterialTheme.typography.titleMedium)
        Text(T("Uhr in der Nähe und mit dem Handy verbunden?"), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        OutlinedButton(onClick = abbrechen) { Text(T("Abbrechen")) }
    }
}

/**
 * Kalibrierung am Handy: gleiches Bild, gleicher Ablauf wie auf der Uhr.
 * @param d Einstellungen der Uhr (für die Prüfung der Grenzwerte)
 * @param senden Befehl an die Uhr („start“, „abbrechen“, „weiter“, …)
 */
@Composable
fun KalibAnsicht(modifier: Modifier, k: KalibStatus, d: UhrDaten?, grenzeSetzen: (Float) -> Unit = {}, senden: (String) -> Unit) {
    val schritte = when {
        k.aktiv -> listOf(HSchritt(k.name, N("Die Aktivität so machen wie im Alltag"), bildFuer(k.name)))
        k.sturz -> STURZ
        k.schritteNamen.isNotEmpty() -> k.schritteNamen.mapIndexed { i, n ->
            val basis = ANFALL.firstOrNull { it.name == n } ?: HSchritt(n, "", bildFuer(n))
            val bild = k.bilder.getOrNull(i)?.let { b -> Bild.entries.firstOrNull { it.name == b } } ?: basis.bild
            basis.copy(anleitung = k.anleitungen.getOrNull(i)?.takeIf { it.isNotBlank() } ?: basis.anleitung, bild = bild)
        }
        else -> ANFALL
    }
    val schritt = schritte[k.schritt.coerceIn(0, schritte.size - 1)]

    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            when { k.aktiv -> T("Aufnehmen: {0}", T(k.name)); k.sturz -> T("Sturz kalibrieren"); else -> T("Anfall kalibrieren") },
            style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary
        )
        Text(T("Gemessen wird an der Uhr – Piepton und Vibration kommen von der Uhr."), style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center)
        if (k.fehler.isNotEmpty()) Text(k.fehler, color = ORANGE, textAlign = TextAlign.Center)

        when (k.stufe) {
            "ANLEITUNG" -> {
                Text(T("Kalibrierung {0} von {1}", k.schritt + 1, schritte.size), style = MaterialTheme.typography.labelLarge)
                if (k.sturz) Text(
                    if (schritt.soll) T("Soll auslösen") else T("Darf NICHT auslösen"),
                    color = if (schritt.soll) ORANGE else GRUEN, fontWeight = FontWeight.Medium
                )
                Bildfeld(schritt.bild)
                if (!k.sturz && !k.aktiv && istAnfallSchritt(schritt.name)) {
                    OutlinedButton(onClick = { senden("haltung") }) {
                        Text(if (schritt.bild == Bild.LIEGEN) T("Liegend · antippen: sitzend") else T("Sitzend · antippen: liegend"))
                    }
                }
                Text(T(schritt.name), style = MaterialTheme.typography.headlineSmall)
                Text(anleitungText(schritt.anleitung), textAlign = TextAlign.Center)
                Text(T("{0} × {1} s, Pause {2} s – Piepton bei Start und Ende", k.n, k.dauer, k.pause),
                    style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                Button(onClick = { senden("start") }, modifier = Modifier.widthIn(min = 200.dp)) { Text(T("Start")) }
            }

            "VORLAUF" -> {
                Text(T("Gleich geht's los"), style = MaterialTheme.typography.labelLarge)
                Bildfeld(schritt.bild)
                Text("${k.sekunden}", fontSize = 56.sp, fontWeight = FontWeight.Bold)
                Text(T(schritt.name))
                OutlinedButton(onClick = { senden("abbrechen") }) { Text(T("Abbrechen")) }
            }

            "AUFNAHME" -> {
                Text(T("{0} · Durchlauf {1} von {2}", T(schritt.name), k.durchlauf + 1, k.n), style = MaterialTheme.typography.labelLarge)
                Bildfeld(schritt.bild)
                Text("${k.sekunden}", fontSize = 56.sp, fontWeight = FontWeight.Bold, color = GRUEN)
                Text(
                    if (k.sturz) T("stärkster Stoß: {0} g", "%.1f".format(k.maxG))
                    else T("Stärke: {0}", "%.1f".format(k.staerke))
                )
                OutlinedButton(onClick = { senden("abbrechen") }) { Text(T("Abbrechen")) }
            }

            "PAUSE" -> {
                Text(T("Pause – gleich Durchlauf {0} von {1}", k.durchlauf + 2, k.n), style = MaterialTheme.typography.labelLarge)
                Text("${k.sekunden}", fontSize = 56.sp, fontWeight = FontWeight.Bold, color = ORANGE)
                k.jetzt.lastOrNull()?.let { Text(T("Durchlauf {0}: {1}", k.jetzt.size, durchlaufText(k.sturz, it))) }
                Bildfeld(schritt.bild)
                OutlinedButton(onClick = { senden("abbrechen") }) { Text(T("Abbrechen")) }
            }

            "SCHRITT_FERTIG" -> {
                Text(T("{0} – fertig", T(schritt.name)), style = MaterialTheme.typography.headlineSmall)
                k.jetzt.forEachIndexed { i, dl ->
                    val zuSchwach = k.sturz && schritt.soll && dl.max < STURZ_MIN_G
                    Text(
                        "${i + 1}) " + durchlaufText(k.sturz, dl) + if (zuSchwach) " ⚠ " + T("zu schwach") else "",
                        color = if (zuSchwach) ORANGE else Color.Unspecified
                    )
                }
                Text(zusammenfassung(k.sturz, k.jetzt), color = GRUEN, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { senden("wiederholen") }, modifier = Modifier.weight(1f)) {
                        Text(T("Schritt wiederholen"), maxLines = 1)
                    }
                    Button(onClick = { senden("weiter") }, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = GRUEN)) {
                        Text(if (k.schritt < schritte.size - 1) T("Weiter") else T("Auswerten"), maxLines = 1)
                    }
                }
            }

            "ERGEBNIS" -> when {
                k.aktiv -> {
                    Text(T("Gespeichert: {0} Beispiele für „{1}“", k.laeufe.lastOrNull()?.size ?: 0, T(k.name)),
                        style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    Button(onClick = { senden("schliessen") }, colors = ButtonDefaults.buttonColors(containerColor = GRUEN)) { Text(T("Fertig")) }
                }
                k.sturz -> SturzErgebnis(k, senden)
                else -> AnfallErgebnis(k, schritte, d, grenzeSetzen, senden)
            }
        }

        Spacer(Modifier.height(8.dp))
        if (k.stufe != "ERGEBNIS") {
            OutlinedButton(onClick = { senden("schliessen") }) { Text(T("Kalibrierung beenden")) }
        }
    }
}

/** Animiertes Anleitungs-Bild auf dunklem Grund (wie auf der Uhr). */
@Composable
private fun Bildfeld(bild: Bild) {
    Box(
        Modifier.fillMaxWidth().widthIn(max = 420.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black).padding(8.dp)
    ) {
        KalibAnimation(bild, hinweis = if (bild == Bild.ZITTERN || bild == Bild.SITZEN || bild == Bild.LIEGEN) T("Anfall nachstellen") else "")
    }
}

@Composable
private fun AnfallErgebnis(k: KalibStatus, schritte: List<HSchritt>, d: UhrDaten?, grenzeSetzen: (Float) -> Unit, senden: (String) -> Unit) {
    Text(T("Kalibrierung fertig"), style = MaterialTheme.typography.headlineSmall)
    val weg = emptyList<HSchritt>()   // seit v84 nur „Anfall nachstellen“ – Alltag kommt aus Bibliothek/Standard
    if (weg.isNotEmpty()) Text(T("Aus der Aktivitäten-Liste übernommen: {0}", weg.joinToString(", ") { T(it.name) }),
        style = MaterialTheme.typography.bodySmall)
    schritte.forEachIndexed { i, s ->
        val l = k.laeufe.getOrNull(i) ?: return@forEachIndexed
        Text(T(s.name), fontWeight = FontWeight.Medium)
        Text(zusammenfassung(false, l), style = MaterialTheme.typography.bodySmall)
    }
    if (d != null) {
        val zitternNr = schritte.indexOfFirst { istAnfallSchritt(it.name) }.coerceAtLeast(0)
        val alltag = maxOf((0 until zitternNr).mapNotNull { k.laeufe.getOrNull(it) }.flatten().maxOfOrNull { it.mittel } ?: 0f, k.alltagBib)
        val zittern = k.laeufe.getOrNull(zitternNr).orEmpty()
        val zitternAb = zittern.minOfOrNull { it.mittel } ?: 0f
        val zitternHz = mittel(zittern.map { it.hz })
        val g = d.staerke
        val ok = alltag < g && zitternAb >= g
        // Vorschlag: näher am Alltag als am Zittern (lieber empfindlicher)
        val vorschlag = if (zitternAb > alltag) Math.round(alltag + (zitternAb - alltag) * 0.4f).coerceIn(1, 60).toFloat() else 0f
        if (vorschlag > 0f && vorschlag != g) {
            Button(onClick = { grenzeSetzen(vorschlag) }, colors = ButtonDefaults.buttonColors(containerColor = GRUEN)) {
                Text(T("Grenze {0} übernehmen", "%.0f".format(vorschlag)))
            }
        }
        Text(
            if (ok) T("✓ Grenze {0} liegt zwischen Alltag (bis {1}) und Anfall (ab {2})",
                "%.0f".format(g), "%.1f".format(alltag), "%.1f".format(zitternAb))
            else T("⚠ Grenze {0} passt nicht: Alltag bis {1}, Anfall ab {2}",
                "%.0f".format(g), "%.1f".format(alltag), "%.1f".format(zitternAb)),
            color = if (ok) GRUEN else ORANGE, textAlign = TextAlign.Center
        )
        if (zittern.isNotEmpty() && (zitternHz < d.hzMin || zitternHz > d.hzMax)) {
            Text(
                T("⚠ Rhythmus beim nachgestellten Anfall {0} Hz liegt außerhalb {1}–{2} Hz",
                    "%.1f".format(zitternHz), "%.1f".format(d.hzMin), "%.1f".format(d.hzMax)),
                color = ORANGE, textAlign = TextAlign.Center
            )
        }
    }
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { senden("oeffnen|ANFALL") }, modifier = Modifier.weight(1f)) { Text(T("Neu kalibrieren"), maxLines = 1) }
        Button(onClick = { senden("schliessen") }, modifier = Modifier.weight(1f),
            colors = ButtonDefaults.buttonColors(containerColor = GRUEN)) { Text(T("Fertig"), maxLines = 1) }
    }
}

@Composable
private fun SturzErgebnis(k: KalibStatus, senden: (String) -> Unit) {
    Text(T("Ergebnis"), style = MaterialTheme.typography.headlineSmall)
    STURZ.forEachIndexed { i, s ->
        val l = k.laeufe.getOrNull(i) ?: return@forEachIndexed
        Text(T(s.name) + ": " + l.joinToString(" / ") { "%.1f".format(it.max) } + " g")
    }
    Text(T("Alltag: {0} g · Sturz: {1} g", "%.1f".format(k.alltag), "%.1f".format(k.fall)), fontWeight = FontWeight.Medium)
    if (k.fall >= STURZ_MIN_G) {
        Text(T("Grenze bei „Mittel“: {0} g", "%.1f".format(k.grenze)))
        Text(T("aus dem schwächsten Sturz – so wird auch ein leichterer Sturz erkannt"), style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center)
        if (k.alltag > k.grenze) {
            Text(T("Alltagsstöße erreichen die Grenze auch – sie werden durch „danach ruhig + Lage geändert“ herausgefiltert."),
                style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
        Button(onClick = { senden("sturz_uebernehmen") }, colors = ButtonDefaults.buttonColors(containerColor = GRUEN),
            modifier = Modifier.widthIn(min = 200.dp)) { Text(T("Übernehmen")) }
    } else {
        Text(T("Kein deutlicher Aufprall gemessen – bitte wiederholen."), color = ORANGE, textAlign = TextAlign.Center)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { senden("oeffnen|STURZ") }, modifier = Modifier.weight(1f)) { Text(T("Wiederholen"), maxLines = 1) }
        OutlinedButton(onClick = { senden("schliessen") }, modifier = Modifier.weight(1f)) { Text(T("Abbrechen"), maxLines = 1) }
    }
}
