package com.example.epiwatch.presentation

import org.json.JSONObject

/** Filter für den Verlauf. */
enum class VerlaufFilter(private val name_: String) {
    ALLE(N("Alle")), ALARME(N("Alarme")), ANRUFE(N("Anrufe")), SMS(N("SMS")), MEDIKAMENTE(N("Medikamente")), SYSTEM(N("System"));

    val titel: String get() = T(name_)
}

/** Eine Zeile im Verlauf: entweder ein einzelnes Ereignis oder eine Gruppe (Verdacht/Alarm). */
sealed class VerlaufZeile {
    data class Einzel(val eintrag: Protokoll.Eintrag) : VerlaufZeile()

    /** @param alle alle Einträge der Gruppe; @param sichtbar die nach Filter angezeigten */
    data class Gruppe(
        val id: Long,
        val alle: List<Protokoll.Eintrag>,
        val sichtbar: List<Protokoll.Eintrag>
    ) : VerlaufZeile() {
        val start: Protokoll.Eintrag get() = alle.first()
        val istAlarm: Boolean get() = alle.any { it.art == Art.ALARM }
        val istSturz: Boolean get() = alle.any { it.code == Code.STURZ }
        val titel: String get() = when {
            istSturz -> T("STURZ")
            istAlarm -> T("ALARM")
            else -> T("Verdacht")
        }

        /** Kurze Zusammenfassung für die zugeklappte Karte. */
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

        /** Messwerte des Alarms (oder des Verdachts). */
        val messwerte: JSONObject?
            get() {
                val e = alle.lastOrNull { it.art == Art.ALARM && it.werte.isNotBlank() }
                    ?: alle.lastOrNull { it.werte.isNotBlank() }
                    ?: return null
                return try { JSONObject(e.werte) } catch (_: Exception) { null }
            }
    }
}

/** Baut aus dem Protokoll (älteste zuerst) die Zeilen für den Verlauf – chronologisch, gruppiert, gefiltert. */
fun verlaufAufbauen(eintraege: List<Protokoll.Eintrag>, filter: VerlaufFilter): List<VerlaufZeile> {
    // 1. Gruppieren: aufeinanderfolgende Einträge mit gleicher Gruppen-ID
    val zeilen = mutableListOf<VerlaufZeile>()
    var i = 0
    while (i < eintraege.size) {
        val e = eintraege[i]
        if (e.gruppe != 0L) {
            val g = mutableListOf<Protokoll.Eintrag>()
            while (i < eintraege.size && eintraege[i].gruppe == e.gruppe) g.add(eintraege[i++])
            zeilen.add(VerlaufZeile.Gruppe(e.gruppe, g, g))
        } else {
            zeilen.add(VerlaufZeile.Einzel(e))
            i++
        }
    }

    // 2. Filtern
    fun nurArten(arten: Set<Art>) = zeilen.mapNotNull { z ->
        when (z) {
            is VerlaufZeile.Einzel -> z.takeIf { it.eintrag.art in arten }
            is VerlaufZeile.Gruppe -> z.alle.filter { it.art in arten }
                .takeIf { it.isNotEmpty() }?.let { z.copy(sichtbar = it) }
        }
    }
    return when (filter) {
        VerlaufFilter.ALLE -> zeilen
        VerlaufFilter.ALARME -> zeilen.filterIsInstance<VerlaufZeile.Gruppe>()
        VerlaufFilter.ANRUFE -> nurArten(setOf(Art.ANRUF))
        VerlaufFilter.SMS -> nurArten(setOf(Art.SMS))
        VerlaufFilter.MEDIKAMENTE -> zeilen.filterIsInstance<VerlaufZeile.Einzel>()
            .filter { it.eintrag.art == Art.MEDIKAMENT }
        VerlaufFilter.SYSTEM -> zeilen.filterIsInstance<VerlaufZeile.Einzel>()
            .filter { it.eintrag.art in setOf(Art.UEBERWACHUNG, Art.SYSTEM, Art.NOTRUF) }
    }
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
