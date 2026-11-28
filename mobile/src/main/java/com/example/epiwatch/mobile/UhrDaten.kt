package com.example.epiwatch.mobile

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Die Einstellungen der Uhr, wie sie auf dem Handy angezeigt und bearbeitet werden.
 * Die Uhr ist die "Hauptquelle": Sie schickt ihre Einstellungen, das Handy schickt Änderungen zurück.
 */
data class UhrDaten(
    val name: String = "",
    val kontakte: List<Kontakt> = emptyList(),
    val alle: Boolean = false,
    val sms: Boolean = true,
    val anrufen: Boolean = true,
    val ueberHandy: Boolean = true,
    val countdown: Int = 15,
    val klingeln: Int = 20,
    val runden: Int = 1,                  // Anrufrunden, wenn niemand abnimmt
    val nachSturz: Boolean = true,        // nach einem Aufprall empfindlicher
    val nachSturzProzent: Int = 60,
    val nachSturzSekunden: Int = 60,
    val smsWarten: Int = 10,
    val staerke: Float = 10f,
    val hzMin: Float = 2f,
    val hzMax: Float = 8f,
    val alarmNach: Int = 5,
    val alarmTon: Boolean = true,
    val pulsInSms: Boolean = false,
    val medikamente: List<Medikament> = emptyList(),
    val medSpaeter: Int = 10,
    val medInSms: Boolean = true,
    val medVerpasstSms: Boolean = false,
    val medKlang: Int = 3,
    val countdownKlang: Int = 2,
    val medNachhaken: Int = 30,
    val medNachhakenAnzahl: Int = 2,
    val sturz: Boolean = true,
    val schritte: Boolean = true,          // Schritte als Filter (Gehen ist kein Anfall)
    val arm: String = "",                  // Uhr am Arm: "L", "R", "" (nur Information)
    val lernen: Boolean = true,            // aus benannten Beispielen lernen
    val lernenMin: Int = 3,
    val lernUnregel: Int = 42,          // ×0,01: ab so unregelmäßig hält Lernen nie zurück
    val immerAlarm: Int = 30,
    val aufzeichnung: Int = 48,            // Stunden Messwerte je Sekunde auf der Uhr
    val sturzStufe: Int = 1,          // 0 Niedrig, 1 Mittel, 2 Hoch
    val sturzRuhe: Int = 5,
    val sturzAlltag: Float = 0f,      // Kalibrierung (nur Anzeige, wird auf der Uhr gemessen)
    val sturzFall: Float = 0f,
    val sturzGrenze: Float = 3f,
    val kalibDurchlaeufe: Int = 3,        // Kalibrierung: Durchläufe je Schritt
    val kalibDauer: Int = 10,             // Sekunden je Durchlauf
    val kalibPause: Int = 8,              // Sekunden Pause dazwischen
    val kalibKurz: Boolean = true,        // Gehen/Zähneputzen weglassen, wenn genug Beispiele da sind
    val wachHalten: Boolean = false,      // Diagnose: Uhr ständig wach halten (Standard: „Schlafen + Wecken“)
    val abholen: Int = 5,                 // Sekunden: Messwerte abholen alle
    val erreichbar: Int = 5,              // Minuten: Handy-Erreichbarkeit prüfen alle
    val sturzRate: Int = 50,              // Messungen pro Sekunde für die Sturzerkennung
    val wecker: Int = 20,                 // Sekunden: Zeit-Wecker bei „Schlafen + Wecken“
    val kalibAnfall: List<KalibErgebnis> = emptyList(),   // letzte Anfall-Kalibrierung (nur Anzeige)
    val kalibAnfallZeit: Long = 0L,
    val ueberwachung: Boolean = false,    // nur Anzeige (wird über eigene Nachricht geschaltet)
    val pausiert: String = "",            // nur Anzeige: "" / "laden" / "abgenommen" / "keinpuls"
    val uhrVersion: String = "",          // nur Anzeige: Version der Uhr-App, z. B. „0.9.0 (1)“
    val uhrGeraet: String = "",           // nur Anzeige: Modell und Android-Version der Uhr
    val sprache: String = "",             // App-Sprache von Uhr und Handy ("" = wie System)
    val anfallsarten: Set<String> = emptySet(),   // „Meine Anfallsarten“ (Kennungen, siehe Anfallsarten)
    val anfallsartGefragt: Boolean = true,        // false = beim ersten Start fragen (kommt von der Uhr)
    val erkenner: Map<String, ErkennerWerte> = Anfallsarten.MIT_ERKENNER.associateWith { Anfallsarten.standard(it) },
    val pulsDauerhaft: Boolean = false,   // Puls ständig messen (Ruhepuls, Puls-Alarm)
    val pulsBestaetigt: Boolean = true,   // Allgemein: Pulsanstieg bestätigt Anfall
    val pulsAnstieg: Int = 30,            // Puls-Alarm: bpm über Ruhepuls
    val pulsProzent: Int = 20,            // Puls bestätigt Anfall: % über Ruhepuls (oder > 100 bpm)
    val pulsStichprobe: Int = 10,         // Ruhepuls-Kurzmessung alle … min, 0 = aus
    val pulsTestBis: Long = 0L,           // Test ohne Puls bis (ms)
    val ruhePuls: Int = 0,                // nur Anzeige: Ruhepuls der Uhr, 0 = unbekannt
    val pulsAlarmSek: Int = 20,           // Puls-Alarm nach (s)
    val pulsOhneSchritte: Int = 5,        // Minuten ohne Schritte davor
    val ansprechTest: Boolean = true,     // „Alles ok?“ vor Puls-Alarm / Stille danach
    val ansprechSek: Int = 15,
    val stilleDanach: Boolean = true,     // Stille nach zurückgehaltenem Verdacht → Ansprech-Test
    val stilleSek: Int = 20,
    val schritteNachts: Boolean = true,   // Allgemein: Schritt-Filter auch nachts
    val zucken: Boolean = true,           // Zuck-Regel: schwächer, aber harte Einzelstöße (v88)
    val hinweisImmer: Boolean = true,     // Sicherheitshinweis bei jedem Start (Uhr und Handy gleich)
    val zuckStaerke: Float = 4f,
    val zuckHzMin: Float = 1f,
    val zuckHzMax: Float = 3f,
    val zuckSpitz: Float = 3.2f,
    val nachtVon: Int = 22,
    val nachtBis: Int = 7,
    val pauseAbgenommen: Boolean = true,  // Überwachung pausieren, wenn nicht getragen
    val pauseLaden: Boolean = true,       // … und beim Laden
    val erinnernMin: Int = 30             // abgenommen → „Uhr wieder anlegen?“ nach … min (0 = nie)
) {
    fun erkennerWerte(id: String): ErkennerWerte = erkenner[id] ?: Anfallsarten.standard(id)
    companion object {
        const val MAX_KONTAKTE = 10

        fun ausJson(json: String): UhrDaten {
            val o = JSONObject(json)
            val liste = o.optJSONArray("kontakte") ?: JSONArray()
            return UhrDaten(
                name = o.optString("name"),
                kontakte = (0 until liste.length()).map {
                    val k = liste.getJSONObject(it)
                    Kontakt(k.optString("name"), k.optString("nummer"), k.optString("sprache"))
                },
                alle = o.optBoolean("alle", false),
                sms = o.optBoolean("sms", true),
                anrufen = o.optBoolean("anrufen", true),
                ueberHandy = o.optBoolean("ueberHandy", true),
                countdown = o.optInt("countdown", 15),
                klingeln = o.optInt("klingeln", 20),
                runden = o.optInt("runden", 1),
                nachSturz = o.optBoolean("nachSturz", true),
                nachSturzProzent = o.optInt("nachSturzProzent", 60),
                nachSturzSekunden = o.optInt("nachSturzSekunden", 60),
                smsWarten = o.optInt("smsWarten", 10),
                staerke = o.optDouble("staerke", 10.0).toFloat(),
                hzMin = o.optDouble("hzMin", 2.0).toFloat(),
                hzMax = o.optDouble("hzMax", 8.0).toFloat(),
                alarmNach = o.optInt("alarmNach", 5),
                alarmTon = o.optBoolean("alarmTon", true),
                pulsInSms = o.optBoolean("pulsInSms", false),
                medikamente = (o.optJSONArray("medikamente") ?: JSONArray()).let { l ->
                    (0 until l.length()).map { Medikament.ausJson(l.getJSONObject(it)) }
                },
                medSpaeter = o.optInt("medSpaeter", 10),
                medInSms = o.optBoolean("medInSms", true),
                medVerpasstSms = o.optBoolean("medVerpasstSms", false),
                medKlang = o.optInt("medKlang", 3),
                countdownKlang = o.optInt("countdownKlang", 2),
                medNachhaken = o.optInt("medNachhaken", 30),
                medNachhakenAnzahl = o.optInt("medNachhakenAnzahl", 2),
                sturz = o.optBoolean("sturz", true),
                schritte = o.optBoolean("schritte", true),
                arm = o.optString("arm", ""),
                lernen = o.optBoolean("lernen", true),
                lernenMin = o.optInt("lernenMin", 3),
                lernUnregel = o.optInt("lernUnregel", 42),
                immerAlarm = o.optInt("immerAlarm", 30),
                aufzeichnung = o.optInt("aufzeichnung", 48),
                sturzStufe = o.optInt("sturzStufe", 1).coerceIn(0, 2),
                sturzRuhe = o.optInt("sturzRuhe", 5),
                sturzAlltag = o.optDouble("sturzAlltag", 0.0).toFloat(),
                sturzFall = o.optDouble("sturzFall", 0.0).toFloat(),
                sturzGrenze = o.optDouble("sturzGrenze", 3.0).toFloat(),
                kalibDurchlaeufe = o.optInt("kalibDurchlaeufe", 3),
                kalibDauer = o.optInt("kalibDauer", 10),
                kalibPause = o.optInt("kalibPause", 8),
                kalibKurz = o.optBoolean("kalibKurz", true),
                wachHalten = o.optBoolean("wachHalten", false),
                abholen = o.optInt("abholen", 5),
                erreichbar = o.optInt("erreichbar", 5),
                sturzRate = o.optInt("sturzRate", 50),
                wecker = o.optInt("wecker", 20),
                kalibAnfall = (o.optJSONArray("kalibAnfall") ?: JSONArray()).let { l ->
                    (0 until l.length()).map { KalibErgebnis.ausJson(l.getJSONObject(it)) }
                },
                kalibAnfallZeit = o.optLong("kalibAnfallZeit", 0L),
                ueberwachung = o.optBoolean("ueberwachung", false),
                pausiert = o.optString("pausiert", ""),
                uhrVersion = o.optString("version", ""),
                uhrGeraet = o.optString("geraet", ""),
                sprache = o.optString("sprache", ""),
                anfallsarten = (o.optJSONArray("anfallsarten") ?: JSONArray()).let { l ->
                    (0 until l.length()).map { l.getString(it) }.filter { Anfallsarten.art(it) != null }.toSet()
                },
                anfallsartGefragt = o.optBoolean("anfallsartGefragt", true),
                erkenner = Anfallsarten.MIT_ERKENNER.associateWith {
                    ErkennerWerte.aus(o.optJSONObject("erkenner")?.optJSONObject(it), Anfallsarten.standard(it))
                },
                pulsDauerhaft = o.optBoolean("pulsDauerhaft", false),
                pulsBestaetigt = o.optBoolean("pulsBestaetigt", true),
                pulsAnstieg = o.optInt("pulsAnstieg", 30),
                pulsProzent = o.optInt("pulsProzent", 20),
                pulsStichprobe = o.optInt("pulsStichprobe", 10),
                pulsTestBis = o.optLong("pulsTestBis", 0L),
                ruhePuls = o.optInt("ruhePuls", 0),
                pulsAlarmSek = o.optInt("pulsAlarmSek", 20),
                pulsOhneSchritte = o.optInt("pulsOhneSchritte", 5),
                ansprechTest = o.optBoolean("ansprechTest", true),
                ansprechSek = o.optInt("ansprechSek", 15),
                stilleDanach = o.optBoolean("stilleDanach", true),
                stilleSek = o.optInt("stilleSek", 20),
                schritteNachts = o.optBoolean("schritteNachts", true),
                zucken = o.optBoolean("zucken", true),
                hinweisImmer = o.optBoolean("hinweisImmer", true),
                zuckStaerke = o.optDouble("zuckStaerke", 4.0).toFloat(),
                zuckHzMin = o.optDouble("zuckHzMin", 1.0).toFloat(),
                zuckHzMax = o.optDouble("zuckHzMax", 3.0).toFloat(),
                zuckSpitz = o.optDouble("zuckSpitz", 3.2).toFloat(),
                nachtVon = o.optInt("nachtVon", 22),
                nachtBis = o.optInt("nachtBis", 7),
                pauseAbgenommen = o.optBoolean("pauseAbgenommen", true),
                pauseLaden = o.optBoolean("pauseLaden", true),
                erinnernMin = o.optInt("erinnernMin", 30)
            )
        }
    }

    fun alsJson(): String = JSONObject()
        .put("name", name)
        .put("kontakte", JSONArray().apply {
            for (k in kontakte) put(JSONObject().put("name", k.name).put("nummer", k.nummer).put("sprache", k.sprache))
        })
        .put("alle", alle)
        .put("sms", sms)
        .put("anrufen", anrufen)
        .put("ueberHandy", ueberHandy)
        .put("countdown", countdown)
        .put("klingeln", klingeln)
        .put("runden", runden)
        .put("nachSturz", nachSturz)
        .put("nachSturzProzent", nachSturzProzent)
        .put("nachSturzSekunden", nachSturzSekunden)
        .put("smsWarten", smsWarten)
        .put("staerke", staerke.toDouble())
        .put("hzMin", hzMin.toDouble())
        .put("hzMax", hzMax.toDouble())
        .put("alarmNach", alarmNach)
        .put("alarmTon", alarmTon)
        .put("pulsInSms", pulsInSms)
        .put("medikamente", JSONArray().apply { for (m in medikamente) put(m.alsJson()) })
        .put("medSpaeter", medSpaeter)
        .put("medInSms", medInSms)
        .put("medVerpasstSms", medVerpasstSms)
        .put("medKlang", medKlang)
        .put("countdownKlang", countdownKlang)
        .put("medNachhaken", medNachhaken)
        .put("medNachhakenAnzahl", medNachhakenAnzahl)
        .put("sturz", sturz)
        .put("schritte", schritte)
        .put("arm", arm)
        .put("lernen", lernen)
        .put("lernenMin", lernenMin)
        .put("lernUnregel", lernUnregel)
        .put("immerAlarm", immerAlarm)
        .put("aufzeichnung", aufzeichnung)
        .put("sturzStufe", sturzStufe)
        .put("sturzRuhe", sturzRuhe)
        .put("kalibDurchlaeufe", kalibDurchlaeufe)
        .put("kalibDauer", kalibDauer)
        .put("kalibPause", kalibPause)
        .put("kalibKurz", kalibKurz)
        .put("wachHalten", wachHalten)
        .put("abholen", abholen)
        .put("erreichbar", erreichbar)
        .put("sturzRate", sturzRate)
        .put("wecker", wecker)
        .put("sprache", sprache)
        .put("anfallsarten", JSONArray(anfallsarten.sorted()))
        .put("anfallsartGefragt", anfallsartGefragt)
        .put("erkenner", JSONObject().apply { for (id in Anfallsarten.MIT_ERKENNER) put(id, erkennerWerte(id).alsJson()) })
        .put("pulsDauerhaft", pulsDauerhaft)
        .put("pulsBestaetigt", pulsBestaetigt)
        .put("pulsAnstieg", pulsAnstieg)
        .put("pulsProzent", pulsProzent)
        .put("pulsStichprobe", pulsStichprobe)
        .put("pulsTestBis", pulsTestBis)
        .put("pulsAlarmSek", pulsAlarmSek)
        .put("pulsOhneSchritte", pulsOhneSchritte)
        .put("ansprechTest", ansprechTest)
        .put("ansprechSek", ansprechSek)
        .put("stilleDanach", stilleDanach)
        .put("stilleSek", stilleSek)
        .put("schritteNachts", schritteNachts)
        .put("zucken", zucken)
        .put("hinweisImmer", hinweisImmer)
        .put("zuckStaerke", zuckStaerke.toDouble())
        .put("zuckHzMin", zuckHzMin.toDouble())
        .put("zuckHzMax", zuckHzMax.toDouble())
        .put("zuckSpitz", zuckSpitz.toDouble())
        .put("nachtVon", nachtVon)
        .put("nachtBis", nachtBis)
        .put("pauseAbgenommen", pauseAbgenommen)
        .put("pauseLaden", pauseLaden)
        .put("erinnernMin", erinnernMin)
        .toString()
}

/**
 * Ergebnis eines Schritts der Anfall-Kalibrierung (auf der Uhr gemessen).
 * @param name deutscher Schlüssel (z. B. "Zittern") – angezeigt mit T(name)
 */
data class KalibErgebnis(
    val name: String,
    val mittel: Float,
    val streuung: Float,
    val hz: Float,
    val hzStreuung: Float,
    val durchlaeufe: Int
) {
    companion object {
        fun ausJson(o: JSONObject) = KalibErgebnis(
            name = o.optString("name"),
            mittel = o.optDouble("mittel", 0.0).toFloat(),
            streuung = o.optDouble("streuung", 0.0).toFloat(),
            hz = o.optDouble("hz", 0.0).toFloat(),
            hzStreuung = o.optDouble("hzStreuung", 0.0).toFloat(),
            durchlaeufe = o.optJSONArray("laeufe")?.length() ?: 0
        )
    }
}

/** Namen der Kalibrier-Schritte (kommen als deutscher Schlüssel von der Uhr) – hier nur, damit sie übersetzt werden. */
@Suppress("unused")
private val KALIB_NAMEN = listOf(N("Ruhig"), N("Gehen"), N("Zähneputzen"), N("Zittern"), N("Anfall nachstellen"))

/** Töne, die die Uhr spielen kann (gleiche Reihenfolge wie auf der Uhr). */
val KLANG_NAMEN_DE = listOf(N("Aus"), N("Piepton"), N("Doppelton"), N("Glocke"), N("Sirene"), N("Weckton (Uhr)"))
val KLANG_NAMEN: List<String> get() = KLANG_NAMEN_DE.map { T(it) }

/** Ein Eintrag aus dem Protokoll der Uhr. */
data class ProtokollEintrag(
    val zeit: Long,
    val text: String,
    val art: String = "SYSTEM",     // UEBERWACHUNG, VERDACHT, ALARM, NOTRUF, STANDORT, SMS, ANRUF, ENTWARNUNG, SYSTEM
    val gruppe: Long = 0,
    val werte: String = "",
    val code: String = ""           // Kennung (Code.*) – unabhängig von der Sprache
)

fun protokollAusJson(json: String): List<ProtokollEintrag> {
    val liste = JSONArray(json)
    return (0 until liste.length()).map {
        val o = liste.getJSONObject(it)
        ProtokollEintrag(
            o.getLong("t"), o.getString("x"),
            o.optString("a", "SYSTEM"), o.optLong("g", 0), o.optString("w", ""), o.optString("c", "")
        )
    }
}

// ---------- Verlauf: gruppieren und filtern (wie auf der Uhr) ----------

enum class VerlaufFilter(private val name_: String) {
    ALLE(N("Alle")), ALARME(N("Alarme")), ANRUFE(N("Anrufe")), SMS(N("SMS")), MEDIKAMENTE(N("Medikamente")), SYSTEM(N("System"));

    val titel: String get() = T(name_)
}

sealed class VerlaufZeile {
    data class Einzel(val eintrag: ProtokollEintrag) : VerlaufZeile()

    data class Gruppe(
        val id: Long,
        val alle: List<ProtokollEintrag>,
        val sichtbar: List<ProtokollEintrag>
    ) : VerlaufZeile() {
        val start: ProtokollEintrag get() = alle.first()
        val istAlarm: Boolean get() = alle.any { it.art == "ALARM" }
        val istSturz: Boolean get() = alle.any { it.code == Code.STURZ }
        val titel: String get() = when {
            istSturz -> T("STURZ")
            istAlarm -> T("ALARM")
            else -> T("Verdacht")
        }

        val zusammenfassung: String
            get() {
                val teile = mutableListOf<String>()
                when {
                    alle.any { it.code == Code.NOTRUF } -> teile.add(T("Notruf ausgelöst"))
                    alle.any { it.code == Code.ABGEBROCHEN } -> teile.add(T("abgebrochen"))
                    !istAlarm -> teile.add(T("kein Alarm"))
                }
                val sms = alle.count { it.code == Code.SMS_OK }
                if (sms > 0) teile.add(T("{0} SMS ✓", sms))
                val anrufe = alle.count { it.code == Code.ANRUF }
                if (alle.any { it.code == Code.ANGENOMMEN }) teile.add(T("angenommen ✓"))
                else if (anrufe > 0) teile.add(if (anrufe == 1) T("1 Anruf") else T("{0} Anrufe", anrufe))
                if (alle.any { it.code == Code.ENTWARNUNG }) teile.add(T("Entwarnung"))
                return teile.joinToString(" · ")
            }

        val messwerte: JSONObject?
            get() {
                val e = alle.lastOrNull { it.art == "ALARM" && it.werte.isNotBlank() }
                    ?: alle.lastOrNull { it.werte.isNotBlank() }
                    ?: return null
                return try { JSONObject(e.werte) } catch (_: Exception) { null }
            }
    }
}

fun verlaufAufbauen(eintraege: List<ProtokollEintrag>, filter: VerlaufFilter): List<VerlaufZeile> {
    val zeilen = mutableListOf<VerlaufZeile>()
    var i = 0
    while (i < eintraege.size) {
        val e = eintraege[i]
        if (e.gruppe != 0L) {
            val g = mutableListOf<ProtokollEintrag>()
            while (i < eintraege.size && eintraege[i].gruppe == e.gruppe) g.add(eintraege[i++])
            zeilen.add(VerlaufZeile.Gruppe(e.gruppe, g, g))
        } else {
            zeilen.add(VerlaufZeile.Einzel(e))
            i++
        }
    }
    fun nurArten(arten: Set<String>) = zeilen.mapNotNull { z ->
        when (z) {
            is VerlaufZeile.Einzel -> z.takeIf { it.eintrag.art in arten }
            is VerlaufZeile.Gruppe -> z.alle.filter { it.art in arten }
                .takeIf { it.isNotEmpty() }?.let { z.copy(sichtbar = it) }
        }
    }
    return when (filter) {
        VerlaufFilter.ALLE -> zeilen
        VerlaufFilter.ALARME -> zeilen.filterIsInstance<VerlaufZeile.Gruppe>()
        VerlaufFilter.ANRUFE -> nurArten(setOf("ANRUF"))
        VerlaufFilter.SMS -> nurArten(setOf("SMS"))
        VerlaufFilter.MEDIKAMENTE -> zeilen.filterIsInstance<VerlaufZeile.Einzel>()
            .filter { it.eintrag.art == "MEDIKAMENT" }
        VerlaufFilter.SYSTEM -> zeilen.filterIsInstance<VerlaufZeile.Einzel>()
            .filter { it.eintrag.art in setOf("UEBERWACHUNG", "SYSTEM", "NOTRUF") }
    }
}

/** Verlauf als lesbarer Text – zum Teilen/Kopieren (z. B. an den PC). */
fun verlaufAlsText(zeilen: List<VerlaufZeile>, filter: VerlaufFilter): String {
    val datum = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.GERMANY)
    val zeit = SimpleDateFormat("HH:mm:ss", Locale.GERMANY)
    val sb = StringBuilder()
    sb.append(T("EpiEye – Verlauf (Filter: {0})", filter.titel) + "\n")
    sb.append(T("Exportiert: {0}", datum.format(Date())) + "\n")
    sb.append("==============================\n\n")

    for (z in zeilen) {
        when (z) {
            is VerlaufZeile.Einzel ->
                sb.append("${datum.format(Date(z.eintrag.zeit))}  ${z.eintrag.text}\n")

            is VerlaufZeile.Gruppe -> {
                sb.append("\n--- ${datum.format(Date(z.start.zeit))}  ${z.titel}")
                if (z.zusammenfassung.isNotBlank()) sb.append("  (${z.zusammenfassung})")
                sb.append(" ---\n")

                z.messwerte?.takeIf { it.has("aufprall") }?.let { m ->
                    sb.append(T("Messwerte (Sturz)") + ":\n")
                    sb.append("  " + T("Aufprall {0} g (Grenze {1} g)", "%.1f".format(m.optDouble("aufprall")), "%.1f".format(m.optDouble("grenzeG"))) +
                        ", " + T("Empfindlichkeit {0} · {1}", T(m.optString("stufe")),
                        if (m.optBoolean("kalibriert")) T("kalibriert") else T("Standard")) + "\n")
                    val w = m.optDouble("winkel")
                    sb.append("  " + (if (w >= 0) T("Lage {0}° verändert", "%.0f".format(w)) + ", " else "") +
                        T("{0} s ruhig", m.optInt("ruhe")) + ", " + T("Countdown {0} s", m.optInt("countdown")) + "\n")
                }
                z.messwerte?.takeIf { !it.has("aufprall") }?.let { m ->
                    sb.append(T("Messwerte") + ":\n")
                    sb.append("  " + T("Ø Stärke {0} (Grenze {1}) · Maximum {2}", "%.1f".format(m.optDouble("staerke")),
                        "%.0f".format(m.optDouble("schwelle")), "%.1f".format(m.optDouble("maxStaerke"))) + "\n")
                    sb.append("  " + T("Rhythmus {0} Hz (Bereich {1}–{2} Hz)", "%.1f".format(m.optDouble("hz")),
                        "%.1f".format(m.optDouble("hzMin")), "%.1f".format(m.optDouble("hzMax"))) + "\n")
                    sb.append("  " + T("Verdacht {0} s · Alarm ab {1} s · Countdown {2} s",
                        m.optInt("sekunden"), m.optInt("alarmNach"), m.optInt("countdown")) + "\n")
                    m.optJSONArray("verlauf")?.let { v ->
                        if (v.length() > 0) {
                            sb.append("  " + T("Sekunde für Sekunde") + ":\n")
                            for (k in 0 until v.length()) {
                                val p = v.getJSONArray(k)
                                sb.append("    +%ds  Ø %.1f  %.1f Hz\n".format(p.getInt(0), p.getDouble(1), p.getDouble(2)))
                            }
                        }
                    }
                }
                sb.append(T("Ablauf") + ":\n")
                for (e in z.sichtbar) sb.append("  ${zeit.format(Date(e.zeit))}  ${e.text}\n")
                sb.append("\n")
            }
        }
    }
    return sb.toString()
}

// ---------- Verlauf nach Tagen (neueste zuerst, aufklappbar) ----------

/** Ein Tag im Verlauf; [zeilen] neueste zuerst. [schluessel] = „yyyy-MM-dd“. */
data class VerlaufTag(val schluessel: String, val zeilen: List<VerlaufZeile>) {
    val titel: String get() = tagTitel(schluessel)
    val hatAlarm: Boolean get() = zeilen.any { it is VerlaufZeile.Gruppe && it.istAlarm }
    val zusammenfassung: String
        get() {
            val teile = mutableListOf(if (zeilen.size == 1) T("1 Eintrag") else T("{0} Einträge", zeilen.size))
            val alarme = zeilen.count { it is VerlaufZeile.Gruppe && it.istAlarm }
            val verdacht = zeilen.count { it is VerlaufZeile.Gruppe && !it.istAlarm }
            val warnungen = zeilen.count { it is VerlaufZeile.Einzel && it.eintrag.text.startsWith("⚠") }
            if (alarme > 0) teile.add(T("{0} × Alarm", alarme))
            if (verdacht > 0) teile.add(T("{0} × Verdacht", verdacht))
            if (warnungen > 0) teile.add("⚠ $warnungen")
            return teile.joinToString(" · ")
        }
}

fun zeileZeit(z: VerlaufZeile): Long = when (z) {
    is VerlaufZeile.Einzel -> z.eintrag.zeit
    is VerlaufZeile.Gruppe -> z.start.zeit
}

fun tagSchluessel(ms: Long): String =
    java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(ms))

/** „Heute“, „Gestern“ oder „25.11.2026“. */
fun tagTitel(schluessel: String): String {
    val jetzt = System.currentTimeMillis()
    return when (schluessel) {
        tagSchluessel(jetzt) -> T("Heute")
        tagSchluessel(jetzt - 86_400_000L) -> T("Gestern")
        else -> if (schluessel.length == 10)
            schluessel.substring(8, 10) + "." + schluessel.substring(5, 7) + "." + schluessel.substring(0, 4) else schluessel
    }
}

/** Zeilen (älteste zuerst, wie aus [verlaufAufbauen]) → Tage, neuester Tag zuerst, im Tag neueste Zeile zuerst. */
fun nachTagen(zeilen: List<VerlaufZeile>): List<VerlaufTag> =
    zeilen.groupBy { tagSchluessel(zeileZeit(it)) }
        .map { (k, l) -> VerlaufTag(k, l.asReversed().toList()) }
        .sortedByDescending { it.schluessel }

/** Erste Zeile und Rest (z. B. Absturz-Bericht), der erst nach Antippen erscheint. */
fun kopfUndDetails(text: String): Pair<String, String> = text.substringBefore('\n') to text.substringAfter('\n', "")
