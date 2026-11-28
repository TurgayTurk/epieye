package com.example.epiwatch.presentation

/**
 * Gemeinsame "Adressen" für die Nachrichten zwischen Uhr und Handy.
 * Müssen in der Handy-App (mobile/…/Pfade.kt) genau gleich lauten!
 */
object Pfade {
    const val NOTRUF = "/epiwatch/notruf"           // Uhr → Handy: Notruf auslösen
    const val ENTWARNUNG = "/epiwatch/entwarnung"   // Uhr → Handy: Entwarnung
    const val OK = "/epiwatch/ok"                   // Handy → Uhr: "Ich übernehme"
    const val STATUS = "/epiwatch/status"           // Handy → Uhr: Fortschritt (Text)
    const val FAEHIGKEIT_HANDY = "epiwatch_handy"   // in der Handy-App: res/values/wear.xml
    const val FAEHIGKEIT_UHR = "epiwatch_uhr"       // in der Uhr-App: res/values/wear.xml
    /** Download beider APKs (gleicher Release = gleicher Signaturschlüssel). */
    const val DOWNLOAD = "https://github.com/turgayturk/epieye/releases"

    // Abgleich von Einstellungen und Verlauf zwischen Uhr und Handy
    const val EINSTELLUNGEN = "/epiwatch/einstellungen"                   // Uhr → Handy (Datenobjekt, JSON)
    const val EINSTELLUNGEN_VOM_HANDY = "/epiwatch/einstellungen_vom_handy" // Handy → Uhr (Datenobjekt, JSON)
    const val PROTOKOLL = "/epiwatch/protokoll"                           // Uhr → Handy (Datenobjekt, JSON)
    const val UEBERWACHUNG = "/epiwatch/ueberwachung"                     // Handy → Uhr: "an" / "aus"
    const val SYNC = "/epiwatch/sync"                                     // Handy → Uhr: bitte alles schicken
    const val PROTOKOLL_LEEREN = "/epiwatch/protokoll_leeren"             // Handy → Uhr: Verlauf löschen

    // Messdaten exportieren (ZIP über einen Wearable-Kanal)
    const val EXPORT = "/epiwatch/export"                   // Handy → Uhr: bitte Messdaten schicken
    const val EXPORT_DATEI = "/epiwatch/export_datei"       // Uhr → Handy: Kanal mit der ZIP-Datei
    const val EXPORT_FEHLER = "/epiwatch/export_fehler"     // Uhr → Handy: Fehlertext
    const val WIEDERHERSTELLEN = "/epiwatch/wiederherstellen" // Handy → Uhr: Sicherung (GZIP-JSON)

    // Medikamenten-Erinnerung auch am Handy
    const val MED_ERINNERUNG = "/epiwatch/med_erinnerung"   // Uhr → Handy: Erinnerung zeigen (JSON)
    const val MED_ERLEDIGT = "/epiwatch/med_erledigt"       // Uhr → Handy: Erinnerung entfernen ("id|geplant")
    const val MED_SMS = "/epiwatch/med_sms"                 // Uhr → Handy: SMS „Einnahme verpasst“ senden (JSON)
    const val MED_AKTION = "/epiwatch/med_aktion"           // Handy → Uhr: "genommen|id|geplant" / "spaeter|id|geplant"

    // Kalibrieren vom Handy aus (gemessen wird an der Uhr)
    const val KALIB = "/epiwatch/kalib"                 // Handy → Uhr: "oeffnen|ANFALL" / "start" / "abbrechen" / "weiter" / …
    const val KALIB_STATUS = "/epiwatch/kalib_status"   // Uhr → Handy: Zustand der Kalibrierung (JSON)

    // Aktivitäten-Bibliothek (Fehlalarme benennen, Lernen, Nachtragen)
    const val AKTIVITAETEN = "/epiwatch/aktivitaeten"   // Uhr → Handy (Datenobjekt, JSON)
    const val AKTIV = "/epiwatch/aktiv"                 // Handy → Uhr: "eigene|Name", "loeschen|id", "umbenennen|id|ART|Name", "nachtragen|ART|Name|von|bis" …

    // Uhr abgenommen → Erinnerung am Handy (auf der abgelegten Uhr sieht sie niemand)
    const val TRAGEN = "/epiwatch/tragen"               // Uhr → Handy: "erinnern|Minuten" / "getragen"
}

/**
 * Feste Kennungen für Ereignisse im Notruf-Ablauf – unabhängig von der Sprache.
 * Die Logik (Zusammenfassung im Verlauf, „wurde jemand erreicht?“) richtet sich nur nach diesen,
 * nie nach dem (übersetzten) Text. Muss in Uhr- und Handy-App gleich lauten!
 */
object Code {
    const val NOTRUF = "NOTRUF"                   // Notruf ausgelöst
    const val NOTRUF_INFO = "NOTRUF_INFO"         // Handy gesucht, Uhr übernimmt …
    const val ABGEBROCHEN = "ABGEBROCHEN"         // im Countdown abgebrochen
    const val ENTWARNUNG = "ENTWARNUNG"           // „Mir geht's gut“ nach dem Notruf
    const val STURZ = "STURZ"                     // Alarm wegen Sturz
    const val STANDORT = "STANDORT"
    const val SMS_SENDE = "SMS_SENDE"             // Alarm-SMS wird gesendet
    const val SMS_OK = "SMS_OK"                   // Alarm-SMS gesendet ✓ (= Kontakt benachrichtigt)
    const val SMS_ZUGESTELLT = "SMS_ZUGESTELLT"
    const val SMS_FEHLER = "SMS_FEHLER"
    const val SMS_NEBEN = "SMS_NEBEN"             // Karten-Link, Medikamentenliste, Entwarnung
    const val ANRUF = "ANRUF"                     // Rufe … an
    const val ANGENOMMEN = "ANGENOMMEN"
    const val NICHT_ERREICHT = "NICHT_ERREICHT"
    const val ANRUF_INFO = "ANRUF_INFO"           // auflegen, kam nicht zustande …
    const val ALLE_ANGERUFEN = "ALLE_ANGERUFEN"
    const val NIEMAND_ERREICHT = "NIEMAND_ERREICHT"
}
