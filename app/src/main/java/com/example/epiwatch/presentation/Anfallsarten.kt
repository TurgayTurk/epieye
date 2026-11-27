package com.example.epiwatch.presentation

import org.json.JSONObject

/**
 * Werte eines Erkenners (je Anfallsart): ab welcher Stärke, in welchem Rhythmus und nach wie vielen Sekunden Alarm,
 * ob der Schritt-Filter und das Lernen gelten und ob ein Pulsanstieg den Anfall bestätigt (Lernen unterdrückt dann nicht).
 */
data class ErkennerWerte(
    val staerke: Float,
    val hzMin: Float,
    val hzMax: Float,
    val alarmNach: Int,
    val schritte: Boolean,
    val lernen: Boolean,
    val puls: Boolean,
    /** Schritt-Filter auch nachts (siehe „Nacht von/bis“); aus = nachts zählt Strampeln nie als Gehen. */
    val schritteNachts: Boolean = true,
) {
    /** In die erlaubten Bereiche bringen (wie die Einstellungen „Erkennung“). */
    fun begrenzt(): ErkennerWerte {
        val min = hzMin.coerceIn(0.5f, 14.5f)
        return copy(
            staerke = staerke.coerceIn(1f, 60f), hzMin = min, hzMax = hzMax.coerceIn(min + 0.5f, 15f),
            alarmNach = alarmNach.coerceIn(3, 60)
        )
    }

    fun alsJson(): JSONObject = JSONObject()
        .put("staerke", staerke.toDouble()).put("hzMin", hzMin.toDouble()).put("hzMax", hzMax.toDouble())
        .put("alarmNach", alarmNach).put("schritte", schritte).put("lernen", lernen).put("puls", puls)
        .put("schritteNachts", schritteNachts)

    /** Kurzfassung für Übersichten, z. B. „Stärke 7 · 2,0–8,0 Hz · 10 s“. */
    fun kurz(): String = T("Stärke {0} · {1}–{2} Hz · {3} s", "%.0f".format(staerke), "%.1f".format(hzMin), "%.1f".format(hzMax), alarmNach)

    companion object {
        fun aus(o: JSONObject, std: ErkennerWerte) = ErkennerWerte(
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
 * „Meine Anfallsarten“: welche Anfälle die Person hat – wählbar nach Name oder nach Beschreibung.
 * Daraus ergeben sich Empfehlungen für die Einstellungen (nur nach „Übernehmen“) und ehrliche Hinweise,
 * was die Uhr mit Bewegungssensoren erkennen kann und was nicht.
 *
 * Gleicher Katalog wie auf dem Handy (mobile/Anfallsarten.kt) – Kennungen müssen übereinstimmen.
 */
object Anfallsarten {

    /** @param id Kennung (wird gespeichert und abgeglichen), Texte sind deutsche Schlüssel für T(). */
    class Art(val id: String, val name: String, val symptome: String, val hinweis: String)

    const val UNBEKANNT = "un"
    /** „Allgemein“: der tonisch-klonische Erkenner – läuft immer (Werte = Einstellungen „Erkennung“). */
    const val ALLGEMEIN = "tk"
    /** Fokal mit Bewusstseinsstörung: Puls-Alarm (braucht „Puls dauerhaft messen“). */
    const val PULS_ART = "fb"

    /** Anfallsarten mit eigenem Bewegungs-Erkenner, der zusätzlich zu „Allgemein“ läuft, wenn die Art gewählt ist. */
    val MIT_ERKENNER = listOf("fm", "hk")

    /**
     * Empfohlene Werte je Erkenner (aus der Recherche, siehe README „Seizure types and body signals“):
     * - tk: kräftiges Zucken 2–5 Hz, 1–3 min → heutige Standardwerte, Schritt-Filter und Lernen an
     * - fm: schwächer, nur ein Körperteil, meist bei Bewusstsein → niedrigere Stärke, 10 s (weniger Fehlalarme), kein Lernen
     * - hk: ausfahrend und langsamer (1–3 Hz), kurz → ab 1 Hz, kein Lernen; Schritt-Filter an (sonst Fehlalarme beim Laufen)
     */
    fun standard(id: String): ErkennerWerte = when (id) {
        "fm" -> ErkennerWerte(7f, 2f, 8f, 10, schritte = true, lernen = false, puls = true)
        "hk" -> ErkennerWerte(10f, 1f, 6f, 5, schritte = true, lernen = false, puls = true, schritteNachts = false)
        else -> ErkennerWerte(Einstellungen.STANDARD_STAERKE, Einstellungen.STANDARD_HZ_MIN, Einstellungen.STANDARD_HZ_MAX,
            Einstellungen.STANDARD_ALARM_NACH, schritte = true, lernen = true, puls = true)
    }

    /** Erklärung je Erkenner für die Einstellungs-Seite. */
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

    fun art(id: String): Art? = ALLE.firstOrNull { it.id == id }

    /** Auswahl umschalten: „Weiß ich nicht“ schließt die anderen aus und umgekehrt. */
    fun umschalten(gewaehlt: Set<String>, id: String): Set<String> = when {
        id in gewaehlt -> gewaehlt - id
        id == UNBEKANNT -> setOf(UNBEKANNT)
        else -> gewaehlt - UNBEKANNT + id
    }

    /** Kurzfassung der Auswahl für Übersichten. */
    fun kurz(gewaehlt: Set<String>): String =
        if (gewaehlt.isEmpty()) T("noch nicht gewählt")
        else ALLE.filter { it.id in gewaehlt }.joinToString(", ") { T(it.name) }

    /** Eine empfohlene Änderung: Text „Einstellung: alt → neu“ und was beim Übernehmen passiert. */
    class Empfehlung(val text: String, val anwenden: () -> Unit)

    /** Nur Änderungen, die noch nicht eingestellt sind. */
    fun empfehlungen(e: Einstellungen, gewaehlt: Set<String>): List<Empfehlung> {
        val liste = ArrayList<Empfehlung>()
        if (("tk" in gewaehlt || "at" in gewaehlt) && !e.sturzAn)
            liste += Empfehlung(T("Sturzerkennung: aus → an")) { e.sturzAn = true }
        if ("at" in gewaehlt && e.sturzStufe < 2)
            liste += Empfehlung(T("Sturz-Empfindlichkeit: {0} → {1}", e.sturzStufeName(), T("Hoch"))) { e.sturzStufe = 2 }
        if ("tk" in gewaehlt && !e.nachSturzEmpfindlich)
            liste += Empfehlung(T("Nach Sturz empfindlicher: aus → an")) { e.nachSturzEmpfindlich = true }
        if (PULS_ART in gewaehlt && !e.pulsDauerhaft)
            liste += Empfehlung(T("Puls dauerhaft messen: aus → an")) { e.pulsDauerhaft = true }
        return liste
    }
}
