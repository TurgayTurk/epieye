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
