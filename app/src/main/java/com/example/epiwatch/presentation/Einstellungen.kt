package com.example.epiwatch.presentation

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * Ein Notfallkontakt. Leere Nummer = nicht belegt.
 * @param sprache SMS-Sprache dieses Kontakts ("" = Systemsprache)
 */
data class Kontakt(val name: String = "", val nummer: String = "", val sprache: String = "") {
    val anzeige: String get() = name.ifBlank { nummer }

    /** In dieser Sprache bekommt der Kontakt seine SMS. */
    val smsSprache: Sprache get() = Sprache.von(sprache) ?: Sprache.system()

    fun alsJson(): JSONObject = JSONObject().put("name", name).put("nummer", nummer).put("sprache", sprache)

    companion object {
        fun ausJson(o: JSONObject) = Kontakt(o.optString("name"), o.optString("nummer"), o.optString("sprache"))
    }
}

/**
 * Alle Einstellungen der App.
 * Werden dauerhaft auf der Uhr gespeichert (SharedPreferences)
 * und bleiben auch nach einem Neustart erhalten.
 */
class Einstellungen(context: Context) {

    /** Version und Gerät der Uhr – gehen mit ans Handy (Anzeige, Fehlerberichte). */
    private val appVersion = Sicherheitshinweis.version(context)

    companion object {
        const val MAX_KONTAKTE = 10            // Obergrenze, damit die Liste auf der Uhr übersichtlich bleibt

        // Standardwerte (Empfehlungen)
        const val STANDARD_COUNTDOWN = 15        // Sekunden zum Abbrechen, bevor Hilfe gerufen wird
        const val STANDARD_STAERKE = 10f         // Ø-Stärke (Gehen ≈ 4, Zittern ≈ 31)
        const val STANDARD_HZ_MIN = 2f           // langsamer = z. B. Gehen (≈ 0,8 Hz)
        const val STANDARD_HZ_MAX = 8f
        // Zuck-Regel (v88): aus nachgestellten echten Anfällen (Ø 4–7, 1,2–2,2 Hz, Spitzigkeit 2,9–5,4) gegen
        // Alltag (Gehen/Tanzen/Zähneputzen Spitzigkeit 1,9–3,0) – siehe README „Seizure detection“
        const val STANDARD_ZUCK_STAERKE = 4f
        const val STANDARD_ZUCK_HZ_MIN = 1f
        const val STANDARD_ZUCK_HZ_MAX = 3f
        const val STANDARD_ZUCK_SPITZ = 3.2f
        const val STANDARD_SMS_WARTEN = 10       // vor dem Anruf höchstens so lange auf SMS-Zustellung warten
        const val STANDARD_KLINGELN = 20         // Sekunden ab Wählen, dann auflegen und nächsten anrufen
        const val STANDARD_ALARM_NACH = 5        // Sekunden Verdacht am Stück bis zum Alarm
        const val STANDARD_STURZ_RUHE = 5        // Sekunden still liegen nach dem Aufprall
        const val STANDARD_KALIB_DURCHLAEUFE = 3 // Durchläufe je Kalibrier-Schritt, jeder einzeln gemessen
        const val STANDARD_KALIB_DAUER = 10      // Sekunden Aufnahme je Durchlauf
        const val STANDARD_KALIB_PAUSE = 8       // Sekunden Pause zwischen den Durchläufen (z. B. nach einem Sturz aufstehen)
        const val STANDARD_AUFZEICHNUNG_STUNDEN = 48 // so lange bleiben die Messwerte je Sekunde gespeichert
        const val STANDARD_ANRUF_RUNDEN = 1      // jeder Kontakt einmal; mehr Runden, wenn niemand abnimmt
        const val STANDARD_NACH_STURZ_PROZENT = 60 // nach einem Aufprall: Stärke-Grenze 60 % der normalen
        const val STANDARD_NACH_STURZ_SEKUNDEN = 60 // so lange nach dem Aufprall
        const val STANDARD_LERNEN_MIN = 3        // Beispiele je Aktivität, bevor sie beim Vergleich zählt
        const val STANDARD_UNREGEL = 42          // ×0,01: ab so unregelmäßiger Bewegung hält Lernen nie zurück (Anfälle 0,43–1,04)
        const val STANDARD_PULS_ANSTIEG = 30     // Puls-Alarm (fokal mit Bewusstseinsstörung): bpm über Ruhepuls
        const val STANDARD_PULS_PROZENT = 20     // Puls bestätigt Anfall: % über Ruhepuls oder > 100 bpm (Studien: Anfall-Tachykardie)
        const val STANDARD_PULS_STICHPROBE = 10  // Ruhepuls: Kurzmessung alle 10 min in Ruhe (spart Akku gegenüber dauerhaft)
        const val PULS_TEST_MIN = 60             // „Erkennung ohne Puls testen“: so lange, dann automatisch zurück
        const val STANDARD_PULS_ALARM = 20       // Sekunden erhöhter Puls bei kaum Bewegung → Puls-Alarm
        const val STANDARD_PULS_OHNE_SCHRITTE = 5 // Minuten ohne Schritte davor (sonst Anstrengung)
        const val STANDARD_ANSPRECH = 15         // Sekunden „Alles ok?“ bis zum Countdown
        const val STANDARD_STILLE = 20           // Sekunden Stille nach zurückgehaltenem Verdacht → Ansprech-Test
        const val STANDARD_ERINNERN = 30         // Minuten abgenommen → „Uhr wieder anlegen?“
        const val STANDARD_NACHT_VON = 22
        const val STANDARD_NACHT_BIS = 7
        const val STANDARD_IMMER_ALARM = 30      // Sekunden Verdacht → immer Alarm, auch wenn es einer Aktivität ähnelt

        // Energiesparen
        const val STANDARD_WACH_HALTEN = false   // „Schlafen + Wecken“ (Akku-Test 05.11.: ~0,5 %/h statt ~3 %/h); an nur zur Fehlersuche
        const val STANDARD_ABHOLEN = 5           // Sekunden: so oft die gesammelten Messwerte abholen
        const val STANDARD_ERREICHBAR = 5        // Minuten: so oft prüfen, ob Handy oder Mobilfunk erreichbar ist
        const val STANDARD_STURZ_RATE = 50       // Messungen pro Sekunde für die Sturzerkennung (25 oder 50)
        const val STANDARD_WECKER = 20           // Sekunden: Zeit-Wecker im Modus „Schlafen + Wecken“

        /** Empfindlichkeit der Sturzerkennung. */
        val STURZ_STUFEN = listOf(N("Niedrig"), N("Mittel"), N("Hoch"))
        /** Ohne Kalibrierung: Aufprall-Grenze in g je Stufe (lineare Beschleunigung, Schätzwerte). */
        private val STURZ_STANDARD_G = floatArrayOf(5.0f, 3.5f, 2.5f)
        /**
         * Mit Kalibrierung: Grenze = dieser Anteil vom gemessenen Sturz-Aufprall.
         * (Alltagsstöße dürfen darüber liegen – sie fallen durch die Ruhe-/Lage-Prüfung heraus.)
         */
        private val STURZ_ANTEIL = floatArrayOf(0.8f, 0.6f, 0.45f)
        /** Version der Sturz-Kalibrierung – ältere Messungen (anderer Sensor) werden verworfen. */
        private const val STURZ_KALIB_VERSION = 2

        /** Version der gespeicherten Einstellungen – für Umstellungen bei neuen Standardwerten. */
        private const val VERSION = 2

        @Volatile
        private var instanz: Einstellungen? = null

        /**
         * Immer dieselben Einstellungen für Bildschirm UND Hintergrunddienst –
         * so wirkt eine Änderung sofort auch in der laufenden Überwachung.
         */
        fun holen(context: Context): Einstellungen =
            instanz ?: synchronized(this) {
                instanz ?: Einstellungen(context.applicationContext).also { instanz = it }
            }
    }

    // Geräteverschlüsselt: schon vor der ersten PIN-Eingabe nach einem Neustart lesbar (siehe Speicher)
    private val prefs = Speicher.prefs(context, "einstellungen")

    init {
        // Version 2: neue Standardwerte (Countdown 15 s, Alarm nach 5 s).
        // Alte gespeicherte Werte dafür einmalig verwerfen.
        if (prefs.getInt("version", 1) < VERSION) {
            prefs.edit()
                .remove("countdown")
                .remove("alarm_nach")
                .putInt("version", VERSION)
                .apply()
        }
    }

    // ---------- Notfallkontakte ----------

    /** Beliebig viele Kontakte, gespeichert als JSON-Liste. Reihenfolge = Anrufreihenfolge. */
    val kontakte = mutableStateListOf<Kontakt>().apply { addAll(kontakteLaden()) }

    private fun kontakteLaden(): List<Kontakt> {
        val json = prefs.getString("kontakte_json", null)
        if (json != null) {
            return try {
                val liste = JSONArray(json)
                (0 until liste.length()).map {
                    val o = liste.getJSONObject(it)
                    Kontakt.ausJson(o)
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
        // Umstellung von der alten Version mit 3 festen Plätzen
        return (0 until 3).map {
            Kontakt(
                name = prefs.getString("kontakt${it}_name", "") ?: "",
                nummer = prefs.getString("kontakt${it}_nummer", "") ?: ""
            )
        }.filter { it.nummer.isNotBlank() || it.name.isNotBlank() }
    }

    private fun kontakteSpeichern() {
        val liste = JSONArray()
        for (k in kontakte) liste.put(k.alsJson())
        prefs.edit().putString("kontakte_json", liste.toString()).apply()
    }

    fun kontaktSetzen(index: Int, kontakt: Kontakt) {
        kontakte[index] = kontakt
        kontakteSpeichern()
    }

    fun kontaktHinzufuegen(kontakt: Kontakt = Kontakt()) {
        if (kontakte.size >= MAX_KONTAKTE) return
        kontakte.add(kontakt)
        kontakteSpeichern()
    }

    fun kontaktEntfernen(index: Int) {
        kontakte.removeAt(index)
        kontakteSpeichern()
    }

    /** Kontakt in der Anrufreihenfolge eins nach vorne schieben. */
    fun kontaktNachVorne(index: Int) {
        if (index <= 0) return
        val k = kontakte.removeAt(index)
        kontakte.add(index - 1, k)
        kontakteSpeichern()
    }

    /** Kontakt in der Anrufreihenfolge eins nach hinten schieben. */
    fun kontaktNachHinten(index: Int) {
        if (index >= kontakte.size - 1) return
        val k = kontakte.removeAt(index)
        kontakte.add(index + 1, k)
        kontakteSpeichern()
    }

    /** Nur Kontakte mit eingetragener Nummer, in der eingestellten Reihenfolge. */
    fun aktiveKontakte(): List<Kontakt> = kontakte.filter { it.nummer.isNotBlank() }

    // ---------- Allgemein ----------

    /** War die Überwachung eingeschaltet? (→ nach Neustart der Uhr automatisch wieder starten) */
    var ueberwachungAn: Boolean
        get() = prefs.getBoolean("ueberwachung_an", false)
        set(wert) { prefs.edit().putBoolean("ueberwachung_an", wert).apply() }

    /** Pause-Grund für die Anzeige am Handy: "" = läuft, "laden", "abgenommen", "keinpuls" (setzt nur der Dienst). */
    var pausiertCode: String
        get() = prefs.getString("pausiert_grund", "") ?: ""
        set(wert) { if (wert != pausiertCode) prefs.edit().putString("pausiert_grund", wert).apply() }

    private var _sprache by mutableStateOf(prefs.getString("sprache", "") ?: "")
    /** App-Sprache: "" = wie System, sonst Sprachcode (z. B. "tr"). Gilt für Uhr und Handy. */
    var sprache: String
        get() = _sprache
        set(wert) { _sprache = wert; prefs.edit().putString("sprache", wert).apply(); I18n.setzen(wert) }

    init {
        I18n.setzen(_sprache)
    }

    private var _name by mutableStateOf(prefs.getString("name", "") ?: "")
    /** Dein Name, erscheint in der SMS. */
    var name: String
        get() = _name
        set(wert) { _name = wert; prefs.edit().putString("name", wert).apply() }

    // ---------- Alarm ----------

    private var _countdown by mutableIntStateOf(prefs.getInt("countdown", STANDARD_COUNTDOWN))
    var countdownSekunden: Int
        get() = _countdown
        set(wert) { _countdown = wert; prefs.edit().putInt("countdown", wert).apply() }

    private var _sms by mutableStateOf(prefs.getBoolean("sms", true))
    var smsSenden: Boolean
        get() = _sms
        set(wert) { _sms = wert; prefs.edit().putBoolean("sms", wert).apply() }

    private var _anrufen by mutableStateOf(prefs.getBoolean("anrufen", true))
    var anrufen: Boolean
        get() = _anrufen
        set(wert) { _anrufen = wert; prefs.edit().putBoolean("anrufen", wert).apply() }

    private var _ueberHandy by mutableStateOf(prefs.getBoolean("ueber_handy", true))
    /** Notruf bevorzugt über das Handy schicken (besserer Empfang), wenn es erreichbar ist. */
    var ueberHandy: Boolean
        get() = _ueberHandy
        set(wert) { _ueberHandy = wert; prefs.edit().putBoolean("ueber_handy", wert).apply() }

    private var _smsWarten by mutableIntStateOf(prefs.getInt("sms_warten", STANDARD_SMS_WARTEN))
    /** Vor dem Anruf warten, bis die SMS zugestellt ist – höchstens so viele Sekunden (0 = sofort anrufen). */
    var smsWarteSekunden: Int
        get() = _smsWarten
        set(wert) { _smsWarten = wert; prefs.edit().putInt("sms_warten", wert).apply() }

    /** So viele Anrufrunden, wenn niemand abnimmt (1 = jeder Kontakt einmal). */
    private var _anrufRunden by mutableIntStateOf(prefs.getInt("anruf_runden", STANDARD_ANRUF_RUNDEN))
    var anrufRunden: Int
        get() = _anrufRunden
        set(wert) { _anrufRunden = wert; prefs.edit().putInt("anruf_runden", wert).apply() }

    /** Nach einem Aufprall eine Weile empfindlicher auf Zucken reagieren (Sturz, danach Anfall). */
    private var _nachSturzAn by mutableStateOf(prefs.getBoolean("nach_sturz_an", true))
    var nachSturzEmpfindlich: Boolean
        get() = _nachSturzAn
        set(wert) { _nachSturzAn = wert; prefs.edit().putBoolean("nach_sturz_an", wert).apply() }

    /** Stärke-Grenze nach einem Aufprall in Prozent der normalen Grenze. */
    private var _nachSturzProzent by mutableIntStateOf(prefs.getInt("nach_sturz_prozent", STANDARD_NACH_STURZ_PROZENT))
    var nachSturzProzent: Int
        get() = _nachSturzProzent
        set(wert) { _nachSturzProzent = wert; prefs.edit().putInt("nach_sturz_prozent", wert).apply() }

    /** So lange (s) nach einem Aufprall gilt die niedrigere Grenze. */
    private var _nachSturzSekunden by mutableIntStateOf(prefs.getInt("nach_sturz_sekunden", STANDARD_NACH_STURZ_SEKUNDEN))
    var nachSturzSekunden: Int
        get() = _nachSturzSekunden
        set(wert) { _nachSturzSekunden = wert; prefs.edit().putInt("nach_sturz_sekunden", wert).apply() }

    private var _klingeln by mutableIntStateOf(prefs.getInt("klingeln", STANDARD_KLINGELN))
    /** Nach so vielen Sekunden ab Wählen auflegen, wenn niemand abnimmt (vor der Mailbox). */
    var klingelSekunden: Int
        get() = _klingeln
        set(wert) { _klingeln = wert; prefs.edit().putInt("klingeln", wert).apply() }

    private var _alleBenachrichtigen by mutableStateOf(prefs.getBoolean("alle_benachrichtigen", false))
    /**
     * Wer wird benachrichtigt?
     *  false = "Bis jemand abnimmt": Kontakt für Kontakt erst SMS, dann Anruf – Schluss, sobald jemand abnimmt.
     *  true  = "Alle Kontakte": alle bekommen sofort die SMS und werden nacheinander angerufen.
     */
    var alleBenachrichtigen: Boolean
        get() = _alleBenachrichtigen
        set(wert) { _alleBenachrichtigen = wert; prefs.edit().putBoolean("alle_benachrichtigen", wert).apply() }

    private var _pulsInSms by mutableStateOf(prefs.getBoolean("puls_in_sms", false))
    /** Letzten gemessenen Puls in die Alarm-SMS schreiben (Standard aus – bei starkem Zittern oft ungenau). */
    var pulsInSms: Boolean
        get() = _pulsInSms
        set(wert) { _pulsInSms = wert; prefs.edit().putBoolean("puls_in_sms", wert).apply() }

    private var _alarmTon by mutableStateOf(prefs.getBoolean("alarm_ton", true))
    /** Wird niemand erreicht (keine SMS raus, niemand abgenommen): lauter Alarmton auf der Uhr, bis „Mir geht's gut“. */
    var alarmTon: Boolean
        get() = _alarmTon
        set(wert) { _alarmTon = wert; prefs.edit().putBoolean("alarm_ton", wert).apply() }

    // ---------- Medikamente ----------

    /** Medikamente mit Einnahmezeiten – gespeichert als JSON-Liste. */
    val medikamente = mutableStateListOf<Medikament>().apply {
        try {
            val liste = JSONArray(prefs.getString("medikamente_json", "[]"))
            for (i in 0 until liste.length()) add(Medikament.ausJson(liste.getJSONObject(i)))
        } catch (_: Exception) {
        }
    }

    private fun medikamenteSpeichern() {
        val liste = JSONArray()
        for (m in medikamente) liste.put(m.alsJson())
        prefs.edit().putString("medikamente_json", liste.toString()).apply()
        MedPlaner.planen(appKontextMed)
    }

    private val appKontextMed = context.applicationContext

    fun medikamentSetzen(m: Medikament) {
        val i = medikamente.indexOfFirst { it.id == m.id }
        if (i >= 0) medikamente[i] = m.copy(zeiten = m.zeiten.distinct().sorted()) else medikamente.add(m)
        medikamenteSpeichern()
    }

    fun medikamentEntfernen(id: Long) {
        medikamente.removeAll { it.id == id }
        medikamenteSpeichern()
    }

    private fun medikamenteErsetzen(neu: List<Medikament>) {
        medikamente.clear()
        medikamente.addAll(neu)
        medikamenteSpeichern()
    }

    private var _medInSms by mutableStateOf(prefs.getBoolean("med_in_sms", true))
    /** Medikamentenliste als eigene SMS beim Notruf mitschicken (Info für Helfer). */
    var medikamenteInSms: Boolean
        get() = _medInSms
        set(wert) { _medInSms = wert; prefs.edit().putBoolean("med_in_sms", wert).apply() }

    /** Text der Medikamenten-SMS – leer, wenn ausgeschaltet oder keine Medikamente. */
    fun medikamenteSmsText(s: Sprache): String {
        val liste = medikamente.filter { it.name.isNotBlank() }
        if (!medikamenteInSms || liste.isEmpty()) return ""
        return if (name.isBlank()) TIn(s, "EpiEye – Medikamente: {0}", liste.joinToString("; ") { it.smsText(s) })
        else TIn(s, "EpiEye – Medikamente von {0}: {1}", name, liste.joinToString("; ") { it.smsText(s) })
    }

    private var _medVerpasstSms by mutableStateOf(prefs.getBoolean("med_verpasst_sms", false))
    /** Einnahme verpasst → SMS an den ersten Notfallkontakt (Standard aus). */
    var medVerpasstSms: Boolean
        get() = _medVerpasstSms
        set(wert) { _medVerpasstSms = wert; prefs.edit().putBoolean("med_verpasst_sms", wert).apply() }

    private var _medKlang by mutableIntStateOf(prefs.getInt("med_klang", 3))
    /** Ton zur Medikamenten-Erinnerung (siehe Klang.NAMEN), Standard Glocke. */
    var medKlang: Int
        get() = _medKlang
        set(wert) { _medKlang = wert; prefs.edit().putInt("med_klang", wert).apply() }

    private var _countdownKlang by mutableIntStateOf(prefs.getInt("countdown_klang", 2))
    /** Ton im Alarm-Countdown (Anfall/Sturz), Standard Doppelton – macht auch Menschen in der Nähe aufmerksam. */
    var countdownKlang: Int
        get() = _countdownKlang
        set(wert) { _countdownKlang = wert; prefs.edit().putInt("countdown_klang", wert).apply() }

    private var _medSpaeter by mutableIntStateOf(prefs.getInt("med_spaeter", 10))
    /** „Später“: in so vielen Minuten erneut erinnern. */
    var medSpaeterMinuten: Int
        get() = _medSpaeter
        set(wert) { _medSpaeter = wert; prefs.edit().putInt("med_spaeter", wert).apply() }

    private var _medNachhaken by mutableIntStateOf(prefs.getInt("med_nachhaken", 30))
    /** Keine Reaktion: nach so vielen Minuten erneut erinnern. */
    var medNachhakenMinuten: Int
        get() = _medNachhaken
        set(wert) { _medNachhaken = wert; prefs.edit().putInt("med_nachhaken", wert).apply() }

    private var _medNachhakenAnzahl by mutableIntStateOf(prefs.getInt("med_nachhaken_anzahl", 2))
    /** So oft wird nachgehakt, danach gilt die Einnahme als verpasst. */
    var medNachhakenAnzahl: Int
        get() = _medNachhakenAnzahl
        set(wert) { _medNachhakenAnzahl = wert; prefs.edit().putInt("med_nachhaken_anzahl", wert).apply() }

    // ---------- Sturzerkennung ----------

    /** Schritte als Filter: Zählt die Uhr gerade Schritte (Gehen, Laufen), ist ein langsamer Rhythmus kein Anfall. */
    private var _schritteFiltern by mutableStateOf(prefs.getBoolean("schritte_filtern", true))
    var schritteFiltern: Boolean
        get() = _schritteFiltern
        set(wert) { _schritteFiltern = wert; prefs.edit().putBoolean("schritte_filtern", wert).apply() }

    /** So viele Stunden Messwerte (je Sekunde) bleiben auf der Uhr gespeichert – zum Nachtragen und Lernen. */
    private var _aufzeichnungStunden by mutableIntStateOf(prefs.getInt("aufzeichnung_stunden", STANDARD_AUFZEICHNUNG_STUNDEN))
    var aufzeichnungStunden: Int
        get() = _aufzeichnungStunden
        set(wert) { _aufzeichnungStunden = wert; prefs.edit().putInt("aufzeichnung_stunden", wert).apply() }

    /** Aus Beispielen lernen: ähnelt ein Verdacht klar einer benannten Alltags-Aktivität, wird (noch) nicht alarmiert. */
    private var _lernenAn by mutableStateOf(prefs.getBoolean("lernen_an", true))
    var lernenAn: Boolean
        get() = _lernenAn
        set(wert) { _lernenAn = wert; prefs.edit().putBoolean("lernen_an", wert).apply() }

    /** So viele Beispiele braucht eine Aktivität, bevor sie zählt. */
    private var _lernenMin by mutableIntStateOf(prefs.getInt("lernen_min", STANDARD_LERNEN_MIN))
    var lernenMinBeispiele: Int
        get() = _lernenMin
        set(wert) { _lernenMin = wert; prefs.edit().putInt("lernen_min", wert).apply() }

    private var _lernUnregel by mutableIntStateOf(prefs.getInt("lern_unregel", STANDARD_UNREGEL))
    /** Unregelmäßigkeit ×100, ab der das Lernen nie zurückhält (wie beim Anfall: Stöße schwanken stark). */
    var lernUnregel: Int
        get() = _lernUnregel
        set(wert) { _lernUnregel = wert; prefs.edit().putInt("lern_unregel", wert).apply() }

    /** Hält der Verdacht so lange an, gibt es immer Alarm – egal, wem die Bewegung ähnelt. */
    private var _immerAlarm by mutableIntStateOf(prefs.getInt("immer_alarm", STANDARD_IMMER_ALARM))
    var immerAlarmNachSekunden: Int
        get() = _immerAlarm
        set(wert) { _immerAlarm = wert; prefs.edit().putInt("immer_alarm", wert).apply() }

    /** Kurz kalibrieren: Gehen/Zähneputzen weglassen, wenn die Aktivitäten-Bibliothek genug Beispiele hat. */
    private var _kalibKurz by mutableStateOf(prefs.getBoolean("kalib_kurz", true))
    var kalibKurz: Boolean
        get() = _kalibKurz
        set(wert) { _kalibKurz = wert; prefs.edit().putBoolean("kalib_kurz", wert).apply() }

    /** An welchem Arm die Uhr getragen wird: "L", "R" oder "" – nur zur Information (wird bei Beispielen mitgespeichert). */
    private var _uhrArm by mutableStateOf(prefs.getString("uhr_arm", "") ?: "")
    var uhrArm: String
        get() = _uhrArm
        set(wert) { _uhrArm = wert; prefs.edit().putString("uhr_arm", wert).apply() }

    private var _sturzAn by mutableStateOf(prefs.getBoolean("sturz_an", true))
    var sturzAn: Boolean
        get() = _sturzAn
        set(wert) { _sturzAn = wert; prefs.edit().putBoolean("sturz_an", wert).apply() }

    private var _sturzStufe by mutableIntStateOf(prefs.getInt("sturz_stufe", 1))
    /** 0 Niedrig (weniger Fehlalarme), 1 Mittel, 2 Hoch (übersieht weniger). */
    var sturzStufe: Int
        get() = _sturzStufe
        set(wert) { _sturzStufe = wert; prefs.edit().putInt("sturz_stufe", wert).apply() }

    private var _sturzRuhe by mutableIntStateOf(prefs.getInt("sturz_ruhe", STANDARD_STURZ_RUHE))
    var sturzRuheSekunden: Int
        get() = _sturzRuhe
        set(wert) { _sturzRuhe = wert; prefs.edit().putInt("sturz_ruhe", wert).apply() }

    private var _sturzAlltag by mutableFloatStateOf(prefs.getFloat("sturz_alltag", 0f))
    /** Kalibrierung: stärkster Alltagsstoß in g (darf nicht auslösen). 0 = nicht kalibriert. */
    var sturzAlltagG: Float
        get() = _sturzAlltag
        set(wert) { _sturzAlltag = wert; prefs.edit().putFloat("sturz_alltag", wert).apply() }

    private var _sturzFall by mutableFloatStateOf(prefs.getFloat("sturz_fall", 0f))
    /** Kalibrierung: Aufprall beim simulierten Sturz in g (soll auslösen). */
    var sturzFallG: Float
        get() = _sturzFall
        set(wert) { _sturzFall = wert; prefs.edit().putFloat("sturz_fall", wert).apply() }

    init {
        // Kalibrierung mit dem alten Sensor (inkl. Schwerkraft) passt nicht mehr → neu kalibrieren
        if (prefs.getInt("sturz_kalib_version", 1) < STURZ_KALIB_VERSION) {
            sturzAlltagG = 0f
            sturzFallG = 0f
            prefs.edit().putInt("sturz_kalib_version", STURZ_KALIB_VERSION).apply()
        }
    }

    val sturzKalibriert: Boolean get() = sturzFallG > 0f

    fun sturzStufeName(): String = T(STURZ_STUFEN[sturzStufe.coerceIn(0, 2)])

    /** Aufprall-Grenze in g: Anteil vom kalibrierten Sturz (je nach Empfindlichkeit) – sonst Standardwert. */
    fun sturzSchwelleG(): Float = sturzSchwelleG(sturzStufe, sturzFallG)

    fun sturzSchwelleG(stufe: Int, fallG: Float): Float {
        val s = stufe.coerceIn(0, 2)
        return if (fallG > 0f) STURZ_ANTEIL[s] * fallG else STURZ_STANDARD_G[s]
    }

    /** Abgeleitet aus "alleBenachrichtigen" – werden vom Notruf verwendet. */
    val smsSofortAnAlle: Boolean get() = alleBenachrichtigen
    val weiterNachAnnahme: Boolean get() = alleBenachrichtigen

    // ---------- Erkennung ----------

    private var _staerke by mutableFloatStateOf(prefs.getFloat("staerke", STANDARD_STAERKE))
    var schwelleStaerke: Float
        get() = _staerke
        set(wert) { _staerke = wert; prefs.edit().putFloat("staerke", wert).apply() }

    private var _hzMin by mutableFloatStateOf(prefs.getFloat("hz_min", STANDARD_HZ_MIN))
    var rhythmusMinHz: Float
        get() = _hzMin
        set(wert) { _hzMin = wert; prefs.edit().putFloat("hz_min", wert).apply() }

    private var _hzMax by mutableFloatStateOf(prefs.getFloat("hz_max", STANDARD_HZ_MAX))
    var rhythmusMaxHz: Float
        get() = _hzMax
        set(wert) { _hzMax = wert; prefs.edit().putFloat("hz_max", wert).apply() }

    private var _alarmNach by mutableIntStateOf(prefs.getInt("alarm_nach", STANDARD_ALARM_NACH))
    var alarmNachSekunden: Int
        get() = _alarmNach
        set(wert) { _alarmNach = wert; prefs.edit().putInt("alarm_nach", wert).apply() }

    // ---------- Zuck-Regel: schwächer als die Grenze, aber harte Einzelstöße mit Pausen ----------

    private var _zuckenAn by mutableStateOf(prefs.getBoolean("zucken_an", true))
    var zuckenAn: Boolean
        get() = _zuckenAn
        set(wert) { _zuckenAn = wert; prefs.edit().putBoolean("zucken_an", wert).apply() }

    private var _zuckStaerke by mutableFloatStateOf(prefs.getFloat("zuck_staerke", STANDARD_ZUCK_STAERKE))
    var zuckStaerke: Float
        get() = _zuckStaerke
        set(wert) { _zuckStaerke = wert; prefs.edit().putFloat("zuck_staerke", wert).apply() }

    private var _zuckHzMin by mutableFloatStateOf(prefs.getFloat("zuck_hz_min", STANDARD_ZUCK_HZ_MIN))
    var zuckHzMin: Float
        get() = _zuckHzMin
        set(wert) { _zuckHzMin = wert; prefs.edit().putFloat("zuck_hz_min", wert).apply() }

    private var _zuckHzMax by mutableFloatStateOf(prefs.getFloat("zuck_hz_max", STANDARD_ZUCK_HZ_MAX))
    var zuckHzMax: Float
        get() = _zuckHzMax
        set(wert) { _zuckHzMax = wert; prefs.edit().putFloat("zuck_hz_max", wert).apply() }

    private var _zuckSpitz by mutableFloatStateOf(prefs.getFloat("zuck_spitz", STANDARD_ZUCK_SPITZ))
    /** Spitzigkeit = Σ stärkster Wert je Sekunde / Σ Ø je Sekunde (letzte 5 s): harte Einzelstöße → hoch. */
    var zuckSpitz: Float
        get() = _zuckSpitz
        set(wert) { _zuckSpitz = wert; prefs.edit().putFloat("zuck_spitz", wert).apply() }

    /** Setzt Erkennung und Countdown auf die Empfehlung zurück (Kontakte bleiben). */
    fun erkennungZuruecksetzen() {
        countdownSekunden = STANDARD_COUNTDOWN
        schwelleStaerke = STANDARD_STAERKE
        rhythmusMinHz = STANDARD_HZ_MIN
        rhythmusMaxHz = STANDARD_HZ_MAX
        alarmNachSekunden = STANDARD_ALARM_NACH
        zuckenAn = true
        zuckStaerke = STANDARD_ZUCK_STAERKE
        zuckHzMin = STANDARD_ZUCK_HZ_MIN
        zuckHzMax = STANDARD_ZUCK_HZ_MAX
        zuckSpitz = STANDARD_ZUCK_SPITZ
        schritteFiltern = true
        lernenAn = true
        lernenMinBeispiele = STANDARD_LERNEN_MIN
        lernUnregel = STANDARD_UNREGEL
        immerAlarmNachSekunden = STANDARD_IMMER_ALARM
        pulsBestaetigt = true
        schritteNachts = true
        ansprechTest = true
        ansprechSekunden = STANDARD_ANSPRECH
        stilleDanach = true
        stilleSekunden = STANDARD_STILLE
        nachtVon = STANDARD_NACHT_VON
        nachtBis = STANDARD_NACHT_BIS
    }

    // ---------- Erkenner je Anfallsart ----------

    /** Eigene Werte der zusätzlichen Erkenner (fm, hk); „Allgemein“ (tk) = die Einstellungen oben. */
    private val _erkenner = mutableStateMapOf<String, ErkennerWerte>().apply {
        for (id in Anfallsarten.MIT_ERKENNER) {
            val std = Anfallsarten.standard(id)
            put(id, prefs.getString("erkenner_$id", null)?.let {
                try { ErkennerWerte.aus(JSONObject(it), std) } catch (e: Exception) { null }
            } ?: std)
        }
    }

    /** Werte eines Erkenners; „tk“ (Allgemein) liest die Einstellungen der Seite „Erkennung“. */
    fun erkenner(id: String): ErkennerWerte =
        if (id == Anfallsarten.ALLGEMEIN)
            ErkennerWerte(schwelleStaerke, rhythmusMinHz, rhythmusMaxHz, alarmNachSekunden, schritteFiltern, lernenAn, pulsBestaetigt, schritteNachts)
        else _erkenner[id] ?: Anfallsarten.standard(id)

    fun erkennerSetzen(id: String, w: ErkennerWerte) {
        val b = w.begrenzt()
        if (id == Anfallsarten.ALLGEMEIN) {
            schwelleStaerke = b.staerke; rhythmusMinHz = b.hzMin; rhythmusMaxHz = b.hzMax; alarmNachSekunden = b.alarmNach
            schritteFiltern = b.schritte; lernenAn = b.lernen; pulsBestaetigt = b.puls; schritteNachts = b.schritteNachts
        } else if (id in Anfallsarten.MIT_ERKENNER && _erkenner[id] != b) {
            _erkenner[id] = b
            prefs.edit().putString("erkenner_$id", b.alsJson().toString()).apply()
        }
    }

    // ---------- Puls in der Erkennung ----------

    private var _pulsDauerhaft by mutableStateOf(prefs.getBoolean("puls_dauerhaft", false))
    /** Puls ständig messen (Ruhepuls, Puls-Alarm bei „fokal mit Bewusstseinsstörung“). Kostet Akku – Test nötig. */
    var pulsDauerhaft: Boolean
        get() = _pulsDauerhaft
        set(wert) { _pulsDauerhaft = wert; prefs.edit().putBoolean("puls_dauerhaft", wert).apply() }

    private var _pulsBestaetigt by mutableStateOf(prefs.getBoolean("puls_bestaetigt", true))
    /** Erkenner „Allgemein“: Pulsanstieg bestätigt den Anfall (Lernen unterdrückt dann nicht). */
    var pulsBestaetigt: Boolean
        get() = _pulsBestaetigt
        set(wert) { _pulsBestaetigt = wert; prefs.edit().putBoolean("puls_bestaetigt", wert).apply() }

    private var _pulsAnstieg by mutableIntStateOf(prefs.getInt("puls_anstieg", STANDARD_PULS_ANSTIEG))
    /** So viele Schläge pro Minute über dem Ruhepuls gelten als Anstieg (Studien: ≥ 30 bpm). */
    var pulsAnstieg: Int
        get() = _pulsAnstieg
        set(wert) { _pulsAnstieg = wert; prefs.edit().putInt("puls_anstieg", wert).apply() }

    private var _pulsProzent by mutableIntStateOf(prefs.getInt("puls_prozent", STANDARD_PULS_PROZENT))
    /** „Puls bestätigt Anfall“: so viel Prozent über dem Ruhepuls (oder über 100 bpm) gilt als erhöht. */
    var pulsProzent: Int
        get() = _pulsProzent
        set(wert) { _pulsProzent = wert; prefs.edit().putInt("puls_prozent", wert).apply() }

    private var _pulsStichprobe by mutableIntStateOf(prefs.getInt("puls_stichprobe", STANDARD_PULS_STICHPROBE))
    /** Ruhepuls per Kurzmessung (ca. 40 s) alle so viele Minuten, wenn die Uhr ruhig ist. 0 = aus. */
    var pulsStichprobeMin: Int
        get() = _pulsStichprobe
        set(wert) { _pulsStichprobe = wert; prefs.edit().putInt("puls_stichprobe", wert).apply() }

    private var _pulsTestBis by mutableStateOf(prefs.getLong("puls_test_bis", 0L).also { Waechter.pulsTestBis = it })
    /** „Erkennung ohne Puls testen“ bis zu dieser Uhrzeit (ms), 0 = aus. */
    var pulsTestBis: Long
        get() = _pulsTestBis
        set(wert) { _pulsTestBis = wert; Waechter.pulsTestBis = wert; prefs.edit().putLong("puls_test_bis", wert).apply() }

    private var _pulsAlarmSek by mutableIntStateOf(prefs.getInt("puls_alarm_sek", STANDARD_PULS_ALARM))
    /** Puls-Alarm: so lange muss der Puls erhöht sein (bei kaum Bewegung). */
    var pulsAlarmSekunden: Int
        get() = _pulsAlarmSek
        set(wert) { _pulsAlarmSek = wert; prefs.edit().putInt("puls_alarm_sek", wert).apply() }

    private var _pulsOhneSchritte by mutableIntStateOf(prefs.getInt("puls_ohne_schritte", STANDARD_PULS_OHNE_SCHRITTE))
    /** Puls-Alarm nur, wenn so viele Minuten vorher keine Schritte gezählt wurden (sonst ist es Anstrengung). */
    var pulsOhneSchritteMinuten: Int
        get() = _pulsOhneSchritte
        set(wert) { _pulsOhneSchritte = wert; prefs.edit().putInt("puls_ohne_schritte", wert).apply() }

    // ---------- Ansprech-Test, Stille danach, Nacht ----------

    private var _ansprechTest by mutableStateOf(prefs.getBoolean("ansprech_test", true))
    /** Vor Alarmen ohne eindeutige Bewegung (Puls-Alarm, Stille danach) erst sanft „Alles ok?“ fragen. */
    var ansprechTest: Boolean
        get() = _ansprechTest
        set(wert) { _ansprechTest = wert; prefs.edit().putBoolean("ansprech_test", wert).apply() }

    private var _ansprechSek by mutableIntStateOf(prefs.getInt("ansprech_sek", STANDARD_ANSPRECH))
    var ansprechSekunden: Int
        get() = _ansprechSek
        set(wert) { _ansprechSek = wert; prefs.edit().putInt("ansprech_sek", wert).apply() }

    private var _stilleDanach by mutableStateOf(prefs.getBoolean("stille_danach", true))
    /** Wurde ein Verdacht vom Lernen zurückgehalten und folgt Stille → Ansprech-Test (Stille nach dem Anfall). */
    var stilleDanach: Boolean
        get() = _stilleDanach
        set(wert) { _stilleDanach = wert; prefs.edit().putBoolean("stille_danach", wert).apply() }

    private var _stilleSek by mutableIntStateOf(prefs.getInt("stille_sek", STANDARD_STILLE))
    var stilleSekunden: Int
        get() = _stilleSek
        set(wert) { _stilleSek = wert; prefs.edit().putInt("stille_sek", wert).apply() }

    private var _schritteNachts by mutableStateOf(prefs.getBoolean("schritte_nachts", true))
    /** Allgemein: Schritt-Filter auch nachts. */
    var schritteNachts: Boolean
        get() = _schritteNachts
        set(wert) { _schritteNachts = wert; prefs.edit().putBoolean("schritte_nachts", wert).apply() }

    private var _nachtVon by mutableIntStateOf(prefs.getInt("nacht_von", STANDARD_NACHT_VON))
    var nachtVon: Int
        get() = _nachtVon
        set(wert) { _nachtVon = wert; prefs.edit().putInt("nacht_von", wert).apply() }

    private var _nachtBis by mutableIntStateOf(prefs.getInt("nacht_bis", STANDARD_NACHT_BIS))
    var nachtBis: Int
        get() = _nachtBis
        set(wert) { _nachtBis = wert; prefs.edit().putInt("nacht_bis", wert).apply() }

    // ---------- Pause, wenn nicht getragen / beim Laden ----------

    private var _pauseAbgenommen by mutableStateOf(prefs.getBoolean("pause_abgenommen", true))
    /** Überwachung pausieren, solange die Uhr nicht am Handgelenk ist (Sensor „nicht getragen“, nach 30 s). */
    var pauseAbgenommen: Boolean
        get() = _pauseAbgenommen
        set(wert) { _pauseAbgenommen = wert; prefs.edit().putBoolean("pause_abgenommen", wert).apply() }

    private var _pauseLaden by mutableStateOf(prefs.getBoolean("pause_laden", true))
    /** Überwachung pausieren, solange die Uhr am Ladegerät ist. */
    var pauseLaden: Boolean
        get() = _pauseLaden
        set(wert) { _pauseLaden = wert; prefs.edit().putBoolean("pause_laden", wert).apply() }

    private var _erinnernMin by mutableIntStateOf(prefs.getInt("erinnern_min", STANDARD_ERINNERN))
    /** Abgenommen (nicht am Ladegerät) so viele Minuten → einmal erinnern „Uhr wieder anlegen?“; 0 = nie. */
    var erinnernMinuten: Int
        get() = _erinnernMin
        set(wert) { _erinnernMin = wert; prefs.edit().putInt("erinnern_min", wert).apply() }

    /** Ist gerade Nacht (Stunde von „Nacht von“ bis vor „Nacht bis“, auch über Mitternacht)? */
    fun istNacht(stunde: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)): Boolean =
        if (nachtVon == nachtBis) false
        else if (nachtVon < nachtBis) stunde in nachtVon until nachtBis
        else stunde >= nachtVon || stunde < nachtBis

    fun pulsZuruecksetzen() {
        pulsAnstieg = STANDARD_PULS_ANSTIEG
        pulsProzent = STANDARD_PULS_PROZENT
        pulsStichprobeMin = STANDARD_PULS_STICHPROBE
        pulsAlarmSekunden = STANDARD_PULS_ALARM
        pulsOhneSchritteMinuten = STANDARD_PULS_OHNE_SCHRITTE
    }

    // ---------- Kalibrierung ----------

    private var _kalibDurchlaeufe by mutableIntStateOf(prefs.getInt("kalib_durchlaeufe", STANDARD_KALIB_DURCHLAEUFE))
    /** Wie oft jeder Kalibrier-Schritt wiederholt wird (jeder Durchlauf einzeln gemessen). */
    var kalibDurchlaeufe: Int
        get() = _kalibDurchlaeufe
        set(wert) { _kalibDurchlaeufe = wert; prefs.edit().putInt("kalib_durchlaeufe", wert).apply() }

    private var _kalibDauer by mutableIntStateOf(prefs.getInt("kalib_dauer", STANDARD_KALIB_DAUER))
    /** Aufnahme je Durchlauf in Sekunden. */
    var kalibDauerSekunden: Int
        get() = _kalibDauer
        set(wert) { _kalibDauer = wert; prefs.edit().putInt("kalib_dauer", wert).apply() }

    private var _kalibPause by mutableIntStateOf(prefs.getInt("kalib_pause", STANDARD_KALIB_PAUSE))
    /** Pause zwischen zwei Durchläufen in Sekunden. */
    var kalibPauseSekunden: Int
        get() = _kalibPause
        set(wert) { _kalibPause = wert; prefs.edit().putInt("kalib_pause", wert).apply() }

    private var _kalibAnfall by mutableStateOf(prefs.getString("kalib_anfall", "") ?: "")
    /**
     * Ergebnis der letzten Anfall-Kalibrierung als JSON-Liste, je Schritt:
     * {"name": deutscher Schlüssel, "mittel", "streuung", "max", "hz", "hzStreuung", "laeufe": [[Ø, Max, Hz], …]}
     */
    var kalibAnfallJson: String
        get() = _kalibAnfall
        set(wert) { _kalibAnfall = wert; prefs.edit().putString("kalib_anfall", wert).apply() }

    /** Zeitpunkt der letzten Anfall-Kalibrierung (ms), 0 = noch nie. */
    var kalibAnfallZeit: Long
        get() = prefs.getLong("kalib_anfall_zeit", 0L)
        set(wert) { prefs.edit().putLong("kalib_anfall_zeit", wert).apply() }

    // ---------- Energiesparen ----------

    private var _wachHalten by mutableStateOf(prefs.getBoolean("akku_wach", STANDARD_WACH_HALTEN))
    /** Prozessor dauerhaft wach halten (Wake-Lock). Aus = Uhr darf schlafen; bei Verdacht/Alarm/Kalibrierung immer wach. */
    var akkuWachHalten: Boolean
        get() = _wachHalten
        set(wert) { _wachHalten = wert; prefs.edit().putBoolean("akku_wach", wert).apply() }

    private var _abholen by mutableIntStateOf(prefs.getInt("akku_abholen", STANDARD_ABHOLEN))
    /** So viele Sekunden darf der Sensor Werte sammeln, bevor sie abgeholt werden (bei Verdacht/Alarm: jede Sekunde). */
    var akkuAbholenSekunden: Int
        get() = _abholen
        set(wert) { _abholen = wert; prefs.edit().putInt("akku_abholen", wert).apply() }

    private var _erreichbar by mutableIntStateOf(prefs.getInt("akku_erreichbar", STANDARD_ERREICHBAR))
    /** Alle wie viele Minuten geprüft wird, ob Handy oder Mobilfunk erreichbar ist. */
    var akkuErreichbarMinuten: Int
        get() = _erreichbar
        set(wert) { _erreichbar = wert; prefs.edit().putInt("akku_erreichbar", wert).apply() }

    private var _sturzRate by mutableIntStateOf(prefs.getInt("akku_sturz_rate", STANDARD_STURZ_RATE))
    /** Messungen pro Sekunde für die Sturzerkennung: 25 oder 50. */
    var akkuSturzRate: Int
        get() = _sturzRate
        set(wert) { _sturzRate = wert; prefs.edit().putInt("akku_sturz_rate", wert).apply() }

    private var _wecker by mutableIntStateOf(prefs.getInt("akku_wecker", STANDARD_WECKER))
    /** „Schlafen + Wecken“: spätestens nach so vielen Sekunden wird die Uhr geweckt und der Sensor-Puffer ausgewertet. */
    var akkuWeckerSekunden: Int
        get() = _wecker
        set(wert) { _wecker = wert; prefs.edit().putInt("akku_wecker", wert).apply() }

    // ---------- Meine Anfallsarten ----------

    private var _anfallsarten by mutableStateOf(prefs.getString("anfallsarten", "") ?: "")
    /** Gewählte Anfallsarten (Kennungen aus Anfallsarten.ALLE), leer = noch nicht gewählt. */
    var anfallsarten: Set<String>
        get() = _anfallsarten.split(',').filter { it.isNotBlank() }.toSet()
        set(wert) {
            val s = wert.filter { Anfallsarten.art(it) != null }.sorted().joinToString(",")
            _anfallsarten = s; prefs.edit().putString("anfallsarten", s).apply()
        }

    private var _anfallsartGefragt by mutableStateOf(prefs.getBoolean("anfallsart_gefragt", false))
    /** Wurde schon nach den Anfallsarten gefragt (Uhr oder Handy)? Sonst Hinweis im Menü. */
    var anfallsartGefragt: Boolean
        get() = _anfallsartGefragt
        set(wert) { _anfallsartGefragt = wert; prefs.edit().putBoolean("anfallsart_gefragt", wert).apply() }

    fun akkuZuruecksetzen() {
        pauseAbgenommen = true
        pauseLaden = true
        erinnernMinuten = STANDARD_ERINNERN
        akkuWachHalten = STANDARD_WACH_HALTEN
        akkuAbholenSekunden = STANDARD_ABHOLEN
        akkuErreichbarMinuten = STANDARD_ERREICHBAR
        akkuSturzRate = STANDARD_STURZ_RATE
        akkuWeckerSekunden = STANDARD_WECKER
    }

    fun kalibrierungZuruecksetzen() {
        kalibDurchlaeufe = STANDARD_KALIB_DURCHLAEUFE
        kalibDauerSekunden = STANDARD_KALIB_DAUER
        kalibPauseSekunden = STANDARD_KALIB_PAUSE
        kalibKurz = true
    }

    // ---------- Abgleich mit der Handy-App ----------

    private val appKontext = context.applicationContext

    /** Jede Änderung (egal ob auf der Uhr oder vom Handy) wird ans Handy gemeldet. */
    private val aenderungsHorcher =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> Sync.einstellungenSenden(appKontext) }

    init {
        prefs.registerOnSharedPreferenceChangeListener(aenderungsHorcher)
    }

    fun kontakteErsetzen(neu: List<Kontakt>) {
        kontakte.clear()
        kontakte.addAll(neu.take(MAX_KONTAKTE))
        kontakteSpeichern()
    }

    /** Alle Einstellungen als JSON – so werden sie zum Handy geschickt. */
    fun alsJson(): String = JSONObject()
        .put("name", name)
        .put("sprache", sprache)
        .put("kontakte", JSONArray().apply {
            for (k in kontakte) put(k.alsJson())
        })
        .put("alle", alleBenachrichtigen)
        .put("sms", smsSenden)
        .put("anrufen", anrufen)
        .put("ueberHandy", ueberHandy)
        .put("alarmTon", alarmTon)
        .put("pulsInSms", pulsInSms)
        .put("medikamente", JSONArray().apply { for (m in medikamente) put(m.alsJson()) })
        .put("medSpaeter", medSpaeterMinuten)
        .put("medInSms", medikamenteInSms)
        .put("medKlang", medKlang)
        .put("medVerpasstSms", medVerpasstSms)
        .put("countdownKlang", countdownKlang)
        .put("medNachhaken", medNachhakenMinuten)
        .put("medNachhakenAnzahl", medNachhakenAnzahl)
        .put("sturz", sturzAn)
        .put("schritte", schritteFiltern)
        .put("arm", uhrArm)
        .put("lernen", lernenAn)
        .put("lernenMin", lernenMinBeispiele)
        .put("lernUnregel", lernUnregel)
        .put("immerAlarm", immerAlarmNachSekunden)
        .put("aufzeichnung", aufzeichnungStunden)
        .put("sturzStufe", sturzStufe)
        .put("sturzRuhe", sturzRuheSekunden)
        .put("sturzAlltag", sturzAlltagG.toDouble())
        .put("sturzFall", sturzFallG.toDouble())
        .put("sturzGrenze", sturzSchwelleG().toDouble())
        .put("countdown", countdownSekunden)
        .put("klingeln", klingelSekunden)
        .put("runden", anrufRunden)
        .put("nachSturz", nachSturzEmpfindlich)
        .put("nachSturzProzent", nachSturzProzent)
        .put("nachSturzSekunden", nachSturzSekunden)
        .put("smsWarten", smsWarteSekunden)
        .put("staerke", schwelleStaerke.toDouble())
        .put("hzMin", rhythmusMinHz.toDouble())
        .put("hzMax", rhythmusMaxHz.toDouble())
        .put("alarmNach", alarmNachSekunden)
        .put("kalibDurchlaeufe", kalibDurchlaeufe)
        .put("kalibDauer", kalibDauerSekunden)
        .put("kalibPause", kalibPauseSekunden)
        .put("kalibKurz", kalibKurz)
        .put("wachHalten", akkuWachHalten)
        .put("abholen", akkuAbholenSekunden)
        .put("erreichbar", akkuErreichbarMinuten)
        .put("sturzRate", akkuSturzRate)
        .put("wecker", akkuWeckerSekunden)
        .put("kalibAnfall", try { JSONArray(kalibAnfallJson) } catch (_: Exception) { JSONArray() })
        .put("kalibAnfallZeit", kalibAnfallZeit)
        .put("ueberwachung", ueberwachungAn)
        .put("pausiert", pausiertCode)
        .put("ruhePuls", Waechter.ruhePuls)
        .put("version", appVersion)
        .put("geraet", Sicherheitshinweis.geraet())
        .put("anfallsarten", JSONArray(anfallsarten.sorted()))
        .put("erkenner", JSONObject().apply { for (id in Anfallsarten.MIT_ERKENNER) put(id, erkenner(id).alsJson()) })
        .put("pulsDauerhaft", pulsDauerhaft)
        .put("pulsBestaetigt", pulsBestaetigt)
        .put("pulsAnstieg", pulsAnstieg)
        .put("pulsProzent", pulsProzent)
        .put("pulsStichprobe", pulsStichprobeMin)
        .put("pulsTestBis", pulsTestBis)
        .put("pulsAlarmSek", pulsAlarmSekunden)
        .put("pulsOhneSchritte", pulsOhneSchritteMinuten)
        .put("ansprechTest", ansprechTest)
        .put("ansprechSek", ansprechSekunden)
        .put("stilleDanach", stilleDanach)
        .put("stilleSek", stilleSekunden)
        .put("schritteNachts", schritteNachts)
        .put("hinweisImmer", Sicherheitshinweis.immerZeigen(appKontext))   // Uhr und Handy gleich
        .put("zucken", zuckenAn)
        .put("zuckStaerke", zuckStaerke.toDouble())
        .put("zuckHzMin", zuckHzMin.toDouble())
        .put("zuckHzMax", zuckHzMax.toDouble())
        .put("zuckSpitz", zuckSpitz.toDouble())
        .put("nachtVon", nachtVon)
        .put("pauseAbgenommen", pauseAbgenommen)
        .put("pauseLaden", pauseLaden)
        .put("erinnernMin", erinnernMinuten)
        .put("nachtBis", nachtBis)
        .put("anfallsartGefragt", anfallsartGefragt)
        .toString()

    /** Vom Handy geänderte Einstellungen übernehmen (Werte werden auf sinnvolle Bereiche begrenzt). */
    /** Sicherung vom Handy (z. B. nach Neuinstallation): alle Einstellungen + Kalibrier-Ergebnisse. */
    fun wiederherstellen(o: JSONObject) {
        uebernehmen(o.toString())
        o.optJSONArray("kalibAnfall")?.let { if (it.length() > 0) kalibAnfallJson = it.toString() }
        if (o.has("kalibAnfallZeit")) kalibAnfallZeit = o.getLong("kalibAnfallZeit")
        if (o.has("sturzAlltag")) sturzAlltagG = o.getDouble("sturzAlltag").toFloat()
        if (o.has("sturzFall")) sturzFallG = o.getDouble("sturzFall").toFloat()
    }

    fun uebernehmen(json: String) {
        val o = JSONObject(json)
        if (o.has("name")) name = o.getString("name")
        if (o.has("sprache")) o.getString("sprache").let { if (it != sprache) sprache = it }
        o.optJSONArray("kontakte")?.let { liste ->
            kontakteErsetzen((0 until liste.length()).map {
                val k = liste.getJSONObject(it)
                Kontakt.ausJson(k)
            })
        }
        if (o.has("alle")) alleBenachrichtigen = o.getBoolean("alle")
        if (o.has("alarmTon")) alarmTon = o.getBoolean("alarmTon")
        if (o.has("pulsInSms")) pulsInSms = o.getBoolean("pulsInSms")
        o.optJSONArray("medikamente")?.let { liste ->
            val neu = (0 until liste.length()).map { Medikament.ausJson(liste.getJSONObject(it)) }
            if (neu != medikamente.toList()) medikamenteErsetzen(neu)
        }
        if (o.has("medInSms")) medikamenteInSms = o.getBoolean("medInSms")
        if (o.has("medVerpasstSms")) medVerpasstSms = o.getBoolean("medVerpasstSms")
        // Ton am Handy geändert → auf der Uhr einmal vorspielen
        if (o.has("medKlang")) o.getInt("medKlang").coerceIn(0, Klang.NAMEN.size - 1).let {
            if (it != medKlang) { medKlang = it; Klang.spielen(appKontext, it) }
        }
        if (o.has("countdownKlang")) o.getInt("countdownKlang").coerceIn(0, Klang.NAMEN.size - 1).let {
            if (it != countdownKlang) { countdownKlang = it; Klang.spielen(appKontext, it) }
        }
        if (o.has("medSpaeter")) medSpaeterMinuten = o.getInt("medSpaeter").coerceIn(5, 60)
        if (o.has("medNachhaken")) medNachhakenMinuten = o.getInt("medNachhaken").coerceIn(10, 120)
        if (o.has("medNachhakenAnzahl")) medNachhakenAnzahl = o.getInt("medNachhakenAnzahl").coerceIn(0, 5)
        if (o.has("sturz")) sturzAn = o.getBoolean("sturz")
        if (o.has("schritte")) schritteFiltern = o.getBoolean("schritte")
        if (o.has("arm")) uhrArm = o.getString("arm").let { if (it == "L" || it == "R") it else "" }
        if (o.has("lernen")) lernenAn = o.getBoolean("lernen")
        if (o.has("lernenMin")) lernenMinBeispiele = o.getInt("lernenMin").coerceIn(1, 10)
        if (o.has("lernUnregel")) lernUnregel = o.getInt("lernUnregel").coerceIn(20, 100)
        if (o.has("immerAlarm")) immerAlarmNachSekunden = o.getInt("immerAlarm").coerceIn(10, 120)
        if (o.has("aufzeichnung")) aufzeichnungStunden = o.getInt("aufzeichnung").coerceIn(6, 168)
        if (o.has("sturzStufe")) sturzStufe = o.getInt("sturzStufe").coerceIn(0, 2)
        if (o.has("sturzRuhe")) sturzRuheSekunden = o.getInt("sturzRuhe").coerceIn(5, 30)
        if (o.has("sms")) smsSenden = o.getBoolean("sms")
        if (o.has("anrufen")) anrufen = o.getBoolean("anrufen")
        if (o.has("ueberHandy")) ueberHandy = o.getBoolean("ueberHandy")
        if (o.has("countdown")) countdownSekunden = o.getInt("countdown").coerceIn(5, 120)
        if (o.has("klingeln")) klingelSekunden = o.getInt("klingeln").coerceIn(10, 60)
        if (o.has("runden")) anrufRunden = o.getInt("runden").coerceIn(1, 5)
        if (o.has("nachSturz")) nachSturzEmpfindlich = o.getBoolean("nachSturz")
        if (o.has("nachSturzProzent")) nachSturzProzent = o.getInt("nachSturzProzent").coerceIn(30, 100)
        if (o.has("nachSturzSekunden")) nachSturzSekunden = o.getInt("nachSturzSekunden").coerceIn(10, 300)
        if (o.has("smsWarten")) smsWarteSekunden = o.getInt("smsWarten").coerceIn(0, 30)
        if (o.has("staerke")) schwelleStaerke = o.getDouble("staerke").toFloat().coerceIn(1f, 60f)
        if (o.has("hzMin")) rhythmusMinHz = o.getDouble("hzMin").toFloat().coerceIn(0.5f, 14.5f)
        if (o.has("hzMax")) rhythmusMaxHz = o.getDouble("hzMax").toFloat().coerceIn(rhythmusMinHz + 0.5f, 15f)
        if (o.has("alarmNach")) alarmNachSekunden = o.getInt("alarmNach").coerceIn(3, 60)
        if (o.has("kalibDurchlaeufe")) kalibDurchlaeufe = o.getInt("kalibDurchlaeufe").coerceIn(1, 5)
        if (o.has("kalibDauer")) kalibDauerSekunden = o.getInt("kalibDauer").coerceIn(5, 180)
        if (o.has("kalibPause")) kalibPauseSekunden = o.getInt("kalibPause").coerceIn(3, 30)
        if (o.has("kalibKurz")) kalibKurz = o.getBoolean("kalibKurz")
        if (o.has("wachHalten")) akkuWachHalten = o.getBoolean("wachHalten")
        if (o.has("abholen")) akkuAbholenSekunden = o.getInt("abholen").coerceIn(1, 10)
        if (o.has("erreichbar")) akkuErreichbarMinuten = o.getInt("erreichbar").coerceIn(1, 15)
        if (o.has("sturzRate")) akkuSturzRate = if (o.getInt("sturzRate") <= 25) 25 else 50
        if (o.has("wecker")) akkuWeckerSekunden = o.getInt("wecker").coerceIn(10, 60)
        o.optJSONArray("anfallsarten")?.let { l ->
            val neu = (0 until l.length()).map { l.getString(it) }.toSet()
            if (neu != anfallsarten) anfallsarten = neu
        }
        if (o.has("anfallsartGefragt")) o.getBoolean("anfallsartGefragt").let { if (it) anfallsartGefragt = true }
        o.optJSONObject("erkenner")?.let { er ->
            for (id in Anfallsarten.MIT_ERKENNER) er.optJSONObject(id)?.let { erkennerSetzen(id, ErkennerWerte.aus(it, Anfallsarten.standard(id))) }
        }
        if (o.has("pulsDauerhaft")) pulsDauerhaft = o.getBoolean("pulsDauerhaft")
        if (o.has("pulsBestaetigt")) pulsBestaetigt = o.getBoolean("pulsBestaetigt")
        if (o.has("pulsAnstieg")) pulsAnstieg = o.getInt("pulsAnstieg").coerceIn(10, 60)
        if (o.has("pulsProzent")) pulsProzent = o.getInt("pulsProzent").coerceIn(10, 50)
        if (o.has("pulsStichprobe")) pulsStichprobeMin = o.getInt("pulsStichprobe").coerceIn(0, 60)
        if (o.has("pulsTestBis")) pulsTestBis = o.getLong("pulsTestBis")
        if (o.has("pulsAlarmSek")) pulsAlarmSekunden = o.getInt("pulsAlarmSek").coerceIn(10, 120)
        if (o.has("pulsOhneSchritte")) pulsOhneSchritteMinuten = o.getInt("pulsOhneSchritte").coerceIn(1, 15)
        if (o.has("ansprechTest")) ansprechTest = o.getBoolean("ansprechTest")
        if (o.has("ansprechSek")) ansprechSekunden = o.getInt("ansprechSek").coerceIn(5, 60)
        if (o.has("stilleDanach")) stilleDanach = o.getBoolean("stilleDanach")
        if (o.has("stilleSek")) stilleSekunden = o.getInt("stilleSek").coerceIn(10, 60)
        if (o.has("schritteNachts")) schritteNachts = o.getBoolean("schritteNachts")
        if (o.has("hinweisImmer")) Sicherheitshinweis.immerZeigenSetzen(appKontext, o.getBoolean("hinweisImmer"))
        if (o.has("zucken")) zuckenAn = o.getBoolean("zucken")
        if (o.has("zuckStaerke")) zuckStaerke = o.getDouble("zuckStaerke").toFloat().coerceIn(1f, 30f)
        if (o.has("zuckHzMin")) zuckHzMin = o.getDouble("zuckHzMin").toFloat().coerceIn(0.5f, 10f)
        if (o.has("zuckHzMax")) zuckHzMax = o.getDouble("zuckHzMax").toFloat().coerceIn(zuckHzMin + 0.5f, 12f)
        if (o.has("zuckSpitz")) zuckSpitz = o.getDouble("zuckSpitz").toFloat().coerceIn(1.5f, 8f)
        if (o.has("nachtVon")) nachtVon = o.getInt("nachtVon").coerceIn(0, 23)
        if (o.has("pauseAbgenommen")) pauseAbgenommen = o.getBoolean("pauseAbgenommen")
        if (o.has("pauseLaden")) pauseLaden = o.getBoolean("pauseLaden")
        if (o.has("erinnernMin")) erinnernMinuten = o.getInt("erinnernMin").coerceIn(0, 120)
        if (o.has("nachtBis")) nachtBis = o.getInt("nachtBis").coerceIn(0, 23)
    }
}
