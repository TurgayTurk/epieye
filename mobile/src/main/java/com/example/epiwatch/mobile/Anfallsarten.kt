package com.example.epiwatch.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** Werte eines Erkenners je Anfallsart – wie auf der Uhr (app/Anfallsarten.kt, ErkennerWerte). */
data class ErkennerWerte(
    val staerke: Float,
    val hzMin: Float,
    val hzMax: Float,
    val alarmNach: Int,
    val schritte: Boolean,
    val lernen: Boolean,
    val puls: Boolean,
    val schritteNachts: Boolean = true,
) {
    fun begrenzt(): ErkennerWerte {
        val min = hzMin.coerceIn(0.5f, 14.5f)
        return copy(staerke = staerke.coerceIn(1f, 60f), hzMin = min, hzMax = hzMax.coerceIn(min + 0.5f, 15f),
            alarmNach = alarmNach.coerceIn(3, 60))
    }

    fun alsJson(): JSONObject = JSONObject()
        .put("staerke", staerke.toDouble()).put("hzMin", hzMin.toDouble()).put("hzMax", hzMax.toDouble())
        .put("alarmNach", alarmNach).put("schritte", schritte).put("lernen", lernen).put("puls", puls)
        .put("schritteNachts", schritteNachts)

    fun kurz(): String = T("Stärke {0} · {1}–{2} Hz · {3} s", "%.0f".format(staerke), "%.1f".format(hzMin), "%.1f".format(hzMax), alarmNach)

    companion object {
        fun aus(o: JSONObject?, std: ErkennerWerte): ErkennerWerte = if (o == null) std else ErkennerWerte(
            o.optDouble("staerke", std.staerke.toDouble()).toFloat(),
            o.optDouble("hzMin", std.hzMin.toDouble()).toFloat(),
            o.optDouble("hzMax", std.hzMax.toDouble()).toFloat(),
            o.optInt("alarmNach", std.alarmNach),
            o.optBoolean("schritte", std.schritte),
            o.optBoolean("lernen", std.lernen),
            o.optBoolean("puls", std.puls),
            o.optBoolean("schritteNachts", std.schritteNachts),
        ).begrenzt()
    }
}

/**
 * „Meine Anfallsarten“ auf dem Handy: gleicher Katalog wie auf der Uhr (app/Anfallsarten.kt) –
 * Kennungen müssen übereinstimmen. Auswahl nach Name oder nach Beschreibung,
 * ehrliche Hinweise und empfohlene Einstellungen (erst nach „Übernehmen“).
 */
object Anfallsarten {

    class Art(val id: String, val name: String, val symptome: String, val hinweis: String)

    const val UNBEKANNT = "un"
    const val ALLGEMEIN = "tk"
    const val PULS_ART = "fb"
    val MIT_ERKENNER = listOf("fm", "hk")

    /** Empfohlene Werte der zusätzlichen Erkenner (gleich wie auf der Uhr). */
    fun standard(id: String): ErkennerWerte = when (id) {
        "fm" -> ErkennerWerte(7f, 2f, 8f, 10, schritte = true, lernen = false, puls = true)
        "hk" -> ErkennerWerte(10f, 1f, 6f, 5, schritte = true, lernen = false, puls = true, schritteNachts = false)
        else -> ErkennerWerte(10f, 2f, 8f, 5, schritte = true, lernen = true, puls = true)
    }

    fun erkennerHinweis(id: String): String = when (id) {
        "fm" -> T("Schwächeres Zucken eines Körperteils. Niedrigere Grenze, Alarm erst nach 10 s, kein Lernen (du kannst meist selbst abbrechen).")
        "hk" -> T("Ausfahrende, langsamere Bewegungen ab 1 Hz, ohne Lernen (oft nur ~30 s). Schritt-Filter an gegen Fehlalarme beim Laufen – zählt die Uhr dein Strampeln als Schritte, ausschalten.")
        else -> T("Läuft immer – auch wenn du andere Anfallsarten hast, kann ein Anfall in einen tonisch-klonischen übergehen.")
    }

    val ALLE = listOf(
        Art("tk", N("Tonisch-klonisch (Grand Mal)"),
            N("Körper wird steif, dann rhythmisches Zucken von Armen und Beinen; oft Sturz, nicht ansprechbar, meist 1–3 Minuten."),
            N("Gut erkennbar: kräftiges, rhythmisches Zucken.")),
        Art("fm", N("Fokal motorisch"),
            N("Zucken oder Steifwerden nur eines Körperteils (ein Arm, ein Bein, eine Gesichtshälfte), oft bei Bewusstsein."),
            N("Nur erkennbar, wenn der Arm mit der Uhr mitzuckt – Uhr am stärker betroffenen Arm tragen.")),
        Art("fb", N("Fokal mit Bewusstseinsstörung"),
            N("Starrer Blick, nicht ansprechbar, Kauen, Schmatzen, Nesteln an der Kleidung; meist 1–2 Minuten."),
            N("Kaum erkennbar – die Bewegungen sind zu schwach. Puls und Ansprech-Test sind geplant.")),
        Art("hk", N("Hyperkinetisch"),
            N("Heftige, ausfahrende Bewegungen (Strampeln, Treten, Schlagen), oft aus dem Schlaf heraus, kurz."),
            N("Erkennbar, aber langsamer als Zittern.")),
        Art("at", N("Atonisch / tonisch (Sturzanfall)"),
            N("Plötzlich erschlafft oder versteift der Körper, Sturz ohne Vorwarnung; dauert nur Sekunden."),
            N("Erkennbar über die Sturzerkennung.")),
        Art("ab", N("Absence"),
            N("Wenige Sekunden „weggetreten“, leerer Blick, keine großen Bewegungen."),
            N("Mit Bewegungssensoren nicht erkennbar.")),
        Art("my", N("Myoklonisch"),
            N("Einzelne, blitzartige Zuckungen, oft morgens nach dem Aufwachen, meist bei Bewusstsein."),
            N("Zu kurz für einen Alarm – meist auch nicht nötig.")),
        Art(UNBEKANNT, N("Weiß ich nicht"),
            N("Anfallsart unbekannt oder noch nicht festgestellt."),
            N("Die Standard-Einstellungen bleiben.")),
    )

    private val STURZ_STUFEN = listOf(N("Niedrig"), N("Mittel"), N("Hoch"))

    fun art(id: String): Art? = ALLE.firstOrNull { it.id == id }

    /** „Weiß ich nicht“ schließt die anderen aus und umgekehrt. */
    fun umschalten(gewaehlt: Set<String>, id: String): Set<String> = when {
        id in gewaehlt -> gewaehlt - id
        id == UNBEKANNT -> setOf(UNBEKANNT)
        else -> gewaehlt - UNBEKANNT + id
    }

    fun kurz(gewaehlt: Set<String>): String =
        if (gewaehlt.isEmpty()) T("noch nicht gewählt")
        else ALLE.filter { it.id in gewaehlt }.joinToString(", ") { T(it.name) }

    /** Empfohlene Änderung: Text „Einstellung: alt → neu“ und die geänderten Daten. */
    class Empfehlung(val text: String, val anwenden: (UhrDaten) -> UhrDaten)

    /** Nur Änderungen, die noch nicht eingestellt sind. */
    fun empfehlungen(d: UhrDaten): List<Empfehlung> {
        val g = d.anfallsarten
        val liste = ArrayList<Empfehlung>()
        if (("tk" in g || "at" in g) && !d.sturz)
            liste += Empfehlung(T("Sturzerkennung: aus → an")) { it.copy(sturz = true) }
        if ("at" in g && d.sturzStufe < 2)
            liste += Empfehlung(T("Sturz-Empfindlichkeit: {0} → {1}", T(STURZ_STUFEN[d.sturzStufe.coerceIn(0, 2)]), T("Hoch"))) {
                it.copy(sturzStufe = 2)
            }
        if ("tk" in g && !d.nachSturz)
            liste += Empfehlung(T("Nach Sturz empfindlicher: aus → an")) { it.copy(nachSturz = true) }
        if (PULS_ART in g && !d.pulsDauerhaft)
            liste += Empfehlung(T("Puls dauerhaft messen: aus → an")) { it.copy(pulsDauerhaft = true) }
        return liste
    }
}

/**
 * Auswahl der Anfallsarten – in den Einstellungen und beim ersten Start (Status-Seite).
 * Jede Änderung zählt als „gefragt“.
 */
@Composable
fun AnfallsartenBereich(d: UhrDaten, aendern: (UhrDaten) -> Unit) {
    var nachSymptom by remember { mutableStateOf(false) }
    val farben = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(T("Was passiert bei deinen Anfällen? Mehrere möglich."), style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!nachSymptom) Button(onClick = {}) { Text(T("nach Name")) }
            else OutlinedButton(onClick = { nachSymptom = false }) { Text(T("nach Name")) }
            if (nachSymptom) Button(onClick = {}) { Text(T("nach Beschreibung")) }
            else OutlinedButton(onClick = { nachSymptom = true }) { Text(T("nach Beschreibung")) }
        }
        for (a in Anfallsarten.ALLE) {
            val an = a.id in d.anfallsarten
            val waehlen = { aendern(d.copy(anfallsarten = Anfallsarten.umschalten(d.anfallsarten, a.id), anfallsartGefragt = true)) }
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (an) farben.secondaryContainer else Color.Transparent)
                    .clickable { waehlen() }
                    .padding(end = 8.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(checked = an, onCheckedChange = { waehlen() })
                Column(Modifier.weight(1f)) {
                    if (nachSymptom) {
                        Text(T(a.symptome), style = MaterialTheme.typography.bodyMedium)
                        Text(T(a.name), style = MaterialTheme.typography.bodySmall, color = farben.onSurfaceVariant)
                    } else {
                        Text(T(a.name), style = MaterialTheme.typography.bodyLarge)
                    }
                    if (an) Text(T(a.hinweis), style = MaterialTheme.typography.bodySmall, color = farben.tertiary)
                }
            }
        }
        val empf = Anfallsarten.empfehlungen(d)
        if (empf.isNotEmpty()) {
            Text(T("Empfohlene Einstellungen"), fontWeight = FontWeight.Medium)
            for (x in empf) Text("• " + x.text, style = MaterialTheme.typography.bodySmall)
            Button(onClick = { aendern(empf.fold(d) { acc, x -> x.anwenden(acc) }) }) { Text(T("Übernehmen")) }
        }
        Text(T("Die genaue Anfallsart kennt deine Neurologin oder dein Neurologe."), style = MaterialTheme.typography.bodySmall)
    }
}
