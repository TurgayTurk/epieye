@file:Suppress("DEPRECATION") // PhoneStateListener nur als Rückfall für Android 11 (minSdk 30)

package com.example.epiwatch.mobile

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import androidx.core.content.ContextCompat
import com.google.android.gms.wearable.Wearable
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** @param sprache SMS-Sprache dieses Kontakts ("" = Systemsprache) */
data class Kontakt(val name: String, val nummer: String, val sprache: String = "") {
    val anzeige: String get() = name.ifBlank { nummer }
    val smsSprache: Sprache get() = Sprache.von(sprache) ?: Sprache.system()
}

/**
 * Führt den Notruf auf dem Handy aus:
 * SMS an alle Kontakte, dann Anrufe nacheinander.
 * Nach einem angenommenen Anruf werden (Standard) keine weiteren Kontakte angerufen.
 * Jeder Schritt wird an die Uhr zurückgemeldet.
 */
object NotrufAblauf {
    const val AKTION_NOTRUF = "notruf"
    const val AKTION_ENTWARNUNG = "entwarnung"
    private const val AKTION_SMS_GESENDET = "com.example.epiwatch.SMS_GESENDET_HANDY"
    private const val AKTION_SMS_ZUGESTELLT = "com.example.epiwatch.SMS_ZUGESTELLT_HANDY"
    private const val TAG = "EpiEye"

    /** Für die Anzeige in der Handy-App. */
    val protokoll = mutableStateListOf<String>()
    private var protokollGeladen = false

    /** Gespeichertes Handy-Protokoll laden (einmal beim Start). */
    fun protokollVorbereiten(context: Context) {
        if (protokollGeladen) return
        protokollGeladen = true
        try {
            val liste = org.json.JSONArray(
                context.applicationContext.getSharedPreferences("notruf", Context.MODE_PRIVATE)
                    .getString("protokoll", "[]")
            )
            for (i in 0 until liste.length()) protokoll.add(liste.getString(i))
        } catch (_: Exception) {
        }
    }

    /** Eintrag ins Handy-Protokoll ohne laufenden Notruf. */
    fun protokollEintrag(context: Context, text: String) {
        val c = context.applicationContext
        protokollVorbereiten(c)
        protokoll.add(SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.GERMANY).format(Date()) + "  " + text)
        while (protokoll.size > 300) protokoll.removeAt(0)
        protokollSpeichern(c)
    }

    /** Einzelne SMS außerhalb eines Notrufs (z. B. „Einnahme verpasst“). */
    fun einzelSms(context: Context, nummer: String, text: String, wer: String) {
        val c = context.applicationContext
        if (!hatRecht(c, Manifest.permission.SEND_SMS)) {
            protokollEintrag(c, T("💊 SMS „verpasst“ an {0} nicht möglich – SMS-Berechtigung fehlt", wer))
            return
        }
        try {
            val sm = smsManager(c)
            sm.sendMultipartTextMessage(nummer, null, sm.divideMessage(text), null, null)
            protokollEintrag(c, T("💊 SMS „verpasst“ an {0} gesendet", wer))
        } catch (e: Exception) {
            protokollEintrag(c, T("💊 SMS „verpasst“ an {0} fehlgeschlagen: {1}", wer, e.message))
        }
    }

    fun protokollLeeren(context: Context) {
        protokoll.clear()
        protokollSpeichern(context)
    }

    private fun protokollSpeichern(context: Context) {
        val liste = org.json.JSONArray()
        for (z in protokoll) liste.put(z)
        context.applicationContext.getSharedPreferences("notruf", Context.MODE_PRIVATE)
            .edit().putString("protokoll", liste.toString()).apply()
    }

    private val handler = Handler(Looper.getMainLooper())
    private var ctx: Context? = null
    private var uhrKnoten: String? = null

    private var aktiv = false
    private var notrufStart = 0L
    private var weiterNachAnnahme = false
    // Texte je Sprache {"de": "…", "tr": "…"} – jeder Kontakt bekommt seine SMS-Sprache
    private var smsText = JSONObject()        // Alarm-SMS (leer = keine SMS)
    private var smsKarte = JSONObject()       // zweite SMS mit Karten-Link (kann leer sein)
    private var smsMedikamente = JSONObject() // dritte SMS: Medikamentenliste (kann leer sein)
    private var smsSofortAnAlle = false       // false = SMS jeweils direkt vor dem Anruf
    private var anrufListe: List<Kontakt> = emptyList()
    private var anrufIndex = 0
    /** Anrufrunden (von der Uhr), aktuelle Runde, hat jemand abgenommen? */
    private var runden = 1
    private var runde = 1
    private var angenommenIrgendwer = false
    private var anrufLaeuft = false
    private var anrufStartMs = 0L
    private var klingelSekunden = 20          // nach so vielen Sekunden ab Wählen auflegen (0 = nie)
    private var aktuellerKontakt: Kontakt? = null
    private var smsWarteSekunden = 10         // vor dem Anruf höchstens so lange auf die SMS-Zustellung warten
    private var wartenderKontakt: Kontakt? = null
    private val anrufNachSms = Runnable { wartenderKontakt?.let { wartenderKontakt = null; anrufen(it) } }
    private var vonUnsAufgelegt = false       // hat die App selbst wegen Zeitablauf aufgelegt?
    private var gespraechLaeuft = false       // Anruf-Erkennung: Kontakt hat abgenommen (siehe AnrufErkennung)
    private var beobachter: Any? = null
    private var smsZaehler = 0
    private var empfaengerRegistriert = false
    private val fertigMelder = mutableListOf<() -> Unit>()

    private val nachAnruf = Runnable { nachAnrufEntscheiden() }
    private val zeitAbgelaufen = Runnable { auflegenWeilNiemandAbnimmt() }

    /** Einstieg: wird vom NotrufDienst (oder direkt) aufgerufen. */
    fun ausfuehren(
        context: Context,
        aktion: String?,
        json: String?,
        uhr: String?,
        fertig: (() -> Unit)? = null
    ) {
        val app = context.applicationContext
        I18n.laden(app)       // Meldungen in der Sprache der App (auch wenn sie geschlossen ist)
        // Alles auf dem Haupt-Thread erledigen
        handler.post {
            ctx = app
            if (uhr != null) uhrKnoten = uhr
            if (fertig != null) fertigMelder.add(fertig)
            smsRueckmeldungAnmelden(app)
            try {
                val daten = JSONObject(json ?: "{}")
                val kontakte = kontakteLesen(daten)
                when (aktion) {
                    AKTION_NOTRUF -> notruf(daten, kontakte)
                    AKTION_ENTWARNUNG -> entwarnung(daten, kontakte)
                    else -> beenden()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Notruf fehlgeschlagen", e)
                melden(Code.NOTRUF_INFO, T("Fehler auf dem Handy: {0}", e.message))
                beenden()
            }
        }
    }

    private fun kontakteLesen(daten: JSONObject): List<Kontakt> {
        val liste = daten.optJSONArray("kontakte") ?: return emptyList()
        return (0 until liste.length()).map {
            val k = liste.getJSONObject(it)
            Kontakt(k.optString("name"), k.optString("nummer"), k.optString("sprache"))
        }.filter { it.nummer.isNotBlank() }
    }

    // ---------- Ablauf ----------

    private fun notruf(daten: JSONObject, kontakte: List<Kontakt>) {
        // Läuft schon ein Notruf (z. B. Nachricht doppelt angekommen)? Dann nicht noch einmal starten.
        if (aktiv && System.currentTimeMillis() - notrufStart < 5 * 60 * 1000L) {
            melden(Code.NOTRUF_INFO, T("Notruf läuft bereits – doppelte Anfrage ignoriert"))
            return
        }
        aktiv = true
        notrufStart = System.currentTimeMillis()
        alarmSmsGesendet.clear()
        benachrichtigtLeeren()
        bestaetigen()
        melden(Code.NOTRUF_INFO, T("Handy übernimmt den Notruf ✓"))
        ctx?.let {
            if (AnrufErkennung.moeglich() && !AnrufErkennung.gekoppelt(it))
                melden(Code.NOTRUF_INFO, T("Anruf-Erkennung aus – ein Gespräch kann nach der Klingeldauer getrennt werden (Status-Seite › Koppeln)"))
        }

        smsText = texte(daten, "sms")
        smsKarte = texte(daten, "smsKarte")
        smsMedikamente = texte(daten, "smsMedikamente")
        smsSofortAnAlle = daten.optBoolean("smsSofortAnAlle", false)
        val anrufen = daten.optBoolean("anrufen", true)

        // SMS sofort an alle – oder (Standard) jeweils direkt vor dem Anruf, siehe naechsterAnruf()
        if (smsText.length() > 0 && (smsSofortAnAlle || !anrufen)) alarmSmsSenden(kontakte)

        if (anrufen && kontakte.isNotEmpty()) {
            weiterNachAnnahme = daten.optBoolean("weiterNachAnnahme", false)
            klingelSekunden = daten.optInt("klingelSekunden", 20)
            smsWarteSekunden = daten.optInt("smsWarteSekunden", 10)
            runden = daten.optInt("runden", 1).coerceIn(1, 5)
            runde = 1
            angenommenIrgendwer = false
            anrufListe = kontakte
            anrufIndex = 0
            anrufBeobachtungStarten()
            naechsterAnruf()
        } else {
            beenden()
        }
    }

    private fun entwarnung(daten: JSONObject, @Suppress("UNUSED_PARAMETER") kontakte: List<Kontakt>) {
        aktiv = false
        handler.removeCallbacksAndMessages(null)
        wartenderKontakt = null
        anrufBeobachtungStoppen()
        // Entwarnung nur an die, die auch eine Alarm-SMS bekommen haben
        val empfaenger = benachrichtigtLesen()
        val text = texte(daten, "sms")
        if (text.length() > 0 && empfaenger.isNotEmpty()) {
            smsAnAlle(empfaenger, text, art = "entwarnung")
            melden(Code.ENTWARNUNG, T("Entwarnung an {0} Kontakt(e) verschickt", empfaenger.size))
        } else {
            melden(Code.ENTWARNUNG, T("Alarm aufgehoben"))
        }
        benachrichtigtLeeren()
        beenden()
    }

    /** SMS-Texte je Sprache aus der Nachricht der Uhr (leere Texte weglassen). */
    private fun texte(daten: JSONObject, feld: String): JSONObject {
        val o = daten.optJSONObject(feld) ?: return JSONObject()
        val ergebnis = JSONObject()
        for (k in o.keys()) o.optString(k).takeIf { it.isNotBlank() }?.let { ergebnis.put(k, it) }
        return ergebnis
    }

    /** Text in der SMS-Sprache des Kontakts – sonst Englisch, sonst irgendeine vorhandene Sprache. */
    private fun textFuer(texte: JSONObject, k: Kontakt): String =
        texte.optString(k.smsSprache.code).ifBlank { texte.optString("en") }.ifBlank {
            texte.keys().asSequence().firstOrNull()?.let { texte.optString(it) } ?: ""
        }

    // ---------- Wer hat eine Alarm-SMS bekommen? (dauerhaft gespeichert) ----------

    private fun prefs() = ctx?.getSharedPreferences("notruf", Context.MODE_PRIVATE)

    private fun benachrichtigtMerken(k: Kontakt) {
        val p = prefs() ?: return
        val liste = p.getStringSet("benachrichtigt", emptySet())!!.toMutableSet()
        liste.add("${k.name}|${k.nummer}|${k.sprache}")
        p.edit().putStringSet("benachrichtigt", liste).apply()
    }

    private fun benachrichtigtLesen(): List<Kontakt> =
        prefs()?.getStringSet("benachrichtigt", emptySet())!!.map {
            val teile = it.split("|")
            Kontakt(teile[0], teile.getOrElse(1) { "" }, teile.getOrElse(2) { "" })
        }.filter { it.nummer.isNotBlank() }

    private fun benachrichtigtLeeren() {
        prefs()?.edit()?.remove("benachrichtigt")?.apply()
    }

    /** Ablauf fertig → Vordergrund-Dienst darf sich beenden. */
    private fun beenden() {
        aktiv = false          // Anrufe sind fertig – ein neuer Alarm darf wieder starten
        anrufBeobachtungStoppen()
        val liste = fertigMelder.toList()
        fertigMelder.clear()
        liste.forEach { it() }
    }

    // ---------- Rückmeldung an die Uhr ----------

    /** @param code Kennung für die Uhr (Code.*) – die Uhr wertet nur die Kennung aus, nie den Text. */
    private fun melden(code: String, text: String) {
        Log.i(TAG, "$code $text")
        val zeit = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.GERMANY).format(Date())
        val c = ctx ?: return
        protokollVorbereiten(c)
        protokoll.add("$zeit  $text")
        while (protokoll.size > 300) protokoll.removeAt(0)
        protokollSpeichern(c)

        val uhr = uhrKnoten ?: return
        Wearable.getMessageClient(c).sendMessage(uhr, Pfade.STATUS, "$code|$text".toByteArray(Charsets.UTF_8))
    }

    private fun bestaetigen() {
        val c = ctx ?: return
        val uhr = uhrKnoten ?: return
        Wearable.getMessageClient(c).sendMessage(uhr, Pfade.OK, ByteArray(0))
    }

    // ---------- SMS ----------

    /**
     * Rückmeldungen zu jeder SMS:
     *  - GESENDET: das Netz hat die SMS angenommen → erst DANN gilt der Kontakt als benachrichtigt
     *  - ZUGESTELLT: die SMS ist auf dem Handy des Kontakts angekommen (wenn das Netz das meldet)
     */
    private val smsErgebnis = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val wer = intent.getStringExtra("kontakt") ?: "?"
            val art = intent.getStringExtra("art") ?: "alarm"
            val letzterTeil = intent.getIntExtra("teil", 0) == intent.getIntExtra("teile", 1) - 1
            val was = smsBezeichnung(art)

            when (intent.action) {
                AKTION_SMS_GESENDET -> if (resultCode == Activity.RESULT_OK) {
                    if (letzterTeil) {
                        melden(if (art == "alarm") Code.SMS_OK else Code.SMS_NEBEN, T("{0} an {1} gesendet ✓", was, wer))
                        if (art == "alarm") {
                            benachrichtigtMerken(
                                Kontakt(intent.getStringExtra("name") ?: "", intent.getStringExtra("nummer") ?: "",
                                    intent.getStringExtra("sprache") ?: "")
                            )
                        }
                    }
                } else {
                    melden(Code.SMS_FEHLER, T("{0} an {1} fehlgeschlagen ({2})", was, wer, smsFehlerText(resultCode)))
                    if (art == "alarm") smsFuerWartendenErledigt(intent.getStringExtra("nummer"))
                }
                AKTION_SMS_ZUGESTELLT -> if (letzterTeil) {
                    melden(Code.SMS_ZUGESTELLT, T("{0} an {1} zugestellt ✓", was, wer))
                    if (art == "alarm") smsFuerWartendenErledigt(intent.getStringExtra("nummer"))
                }
            }
        }
    }

    private fun smsBezeichnung(art: String) = when (art) {
        "karte" -> T("Karten-Link")
        "medikamente" -> T("Medikamentenliste")
        "entwarnung" -> T("Entwarnung")
        else -> T("SMS")
    }

    private fun smsRueckmeldungAnmelden(c: Context) {
        if (empfaengerRegistriert) return
        ContextCompat.registerReceiver(
            c, smsErgebnis,
            IntentFilter().apply { addAction(AKTION_SMS_GESENDET); addAction(AKTION_SMS_ZUGESTELLT) },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        empfaengerRegistriert = true
    }

    @SuppressLint("MissingPermission")
    private fun smsManager(c: Context): SmsManager {
        var subId = SmsManager.getDefaultSmsSubscriptionId()
        if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID &&
            hatRecht(c, Manifest.permission.READ_PHONE_STATE)
        ) {
            subId = c.getSystemService(SubscriptionManager::class.java)
                ?.activeSubscriptionInfoList?.firstOrNull()?.subscriptionId
                ?: SubscriptionManager.INVALID_SUBSCRIPTION_ID
        }
        val gueltig = subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID
        return if (Build.VERSION.SDK_INT >= 31) {
            val basis = c.getSystemService(SmsManager::class.java)
            if (gueltig) basis.createForSubscriptionId(subId) else basis
        } else {
            @Suppress("DEPRECATION")
            if (gueltig) SmsManager.getSmsManagerForSubscriptionId(subId) else SmsManager.getDefault()
        }
    }

    /**
     * @param texte Text je Sprache – jeder Kontakt bekommt seine SMS-Sprache
     * @param art "alarm" (zählt als benachrichtigt), "karte", "medikamente" oder "entwarnung"
     */
    private fun smsAnAlle(kontakte: List<Kontakt>, texte: JSONObject, art: String = "alarm") {
        val c = ctx ?: return
        if (!hatRecht(c, Manifest.permission.SEND_SMS)) {
            melden(Code.SMS_FEHLER, T("SMS nicht erlaubt – Berechtigung in der Handy-App erteilen"))
            return
        }
        val sms = try {
            smsManager(c)
        } catch (e: Exception) {
            melden(Code.SMS_FEHLER, T("SMS nicht möglich: {0}", e.message))
            return
        }
        for (k in kontakte) {
            val text = textFuer(texte, k)
            if (text.isBlank()) continue
            try {
                val teile = sms.divideMessage(text)
                val gesendet = rueckmeldungen(c, AKTION_SMS_GESENDET, k, art, teile.size)
                val zugestellt = rueckmeldungen(c, AKTION_SMS_ZUGESTELLT, k, art, teile.size)
                sms.sendMultipartTextMessage(k.nummer, null, teile, gesendet, zugestellt)
            } catch (e: Exception) {
                Log.e(TAG, "SMS an ${k.anzeige} fehlgeschlagen", e)
                melden(Code.SMS_FEHLER, T("{0} an {1} fehlgeschlagen: {2}", smsBezeichnung(art), k.anzeige, e.message))
            }
        }
    }

    /** Für jeden SMS-Teil eine Rückmeldung (gesendet bzw. zugestellt) anfordern. */
    private fun rueckmeldungen(c: Context, aktion: String, k: Kontakt, art: String, anzahl: Int): ArrayList<PendingIntent> {
        val liste = ArrayList<PendingIntent>()
        for (i in 0 until anzahl) {
            val intent = Intent(aktion)
                .setPackage(c.packageName)
                .putExtra("kontakt", k.anzeige)
                .putExtra("name", k.name)
                .putExtra("nummer", k.nummer)
                .putExtra("sprache", k.sprache)
                .putExtra("art", art)
                .putExtra("teil", i)
                .putExtra("teile", anzahl)
            liste.add(
                PendingIntent.getBroadcast(
                    c, smsZaehler++, intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
        }
        return liste
    }

    /** Alarm-SMS (ohne Link) und danach separat den Karten-Link. */
    /** Nummern, die bei diesem Alarm schon ihre Alarm-SMS bekommen haben – niemand bekommt sie doppelt. */
    private val alarmSmsGesendet = mutableSetOf<String>()

    private fun alarmSmsSenden(kontakte: List<Kontakt>) {
        val neu = kontakte.filter { alarmSmsGesendet.add(it.nummer) }
        if (neu.isEmpty()) return
        smsAnAlle(neu, smsText)
        if (smsKarte.length() > 0) smsAnAlle(neu, smsKarte, art = "karte")
        if (smsMedikamente.length() > 0) smsAnAlle(neu, smsMedikamente, art = "medikamente")
    }

    private fun smsFehlerText(code: Int) = when (code) {
        SmsManager.RESULT_ERROR_NO_SERVICE -> T("kein Netz")
        SmsManager.RESULT_ERROR_RADIO_OFF -> T("Mobilfunk aus")
        SmsManager.RESULT_ERROR_NULL_PDU -> T("Nachricht ungültig")
        SmsManager.RESULT_ERROR_GENERIC_FAILURE -> T("allgemeiner Fehler")
        else -> T("Code {0}", code)
    }

    // ---------- Anrufe ----------

    @SuppressLint("MissingPermission")
    private fun naechsterAnruf() {
        val c = ctx ?: return
        if (!aktiv) return
        if (anrufIndex >= anrufListe.size) {
            // Niemand hat abgenommen → weitere Runde (Einstellung „Anrufrunden“ der Uhr), SMS nicht noch einmal
            if (!angenommenIrgendwer && runde < runden) {
                runde++
                anrufIndex = 0
                melden(Code.ANRUF_INFO, T("Niemand hat abgenommen – Anrufrunde {0} von {1}", runde, runden))
                handler.postDelayed({ naechsterAnruf() }, 5_000L)
                return
            }
            melden(Code.ALLE_ANGERUFEN, T("Alle Kontakte wurden angerufen"))
            beenden()
            return
        }
        if (!hatRecht(c, Manifest.permission.CALL_PHONE)) {
            melden(Code.ANRUF_INFO, T("Anrufen nicht erlaubt – Berechtigung in der Handy-App erteilen"))
            beenden()
            return
        }

        val kontakt = anrufListe[anrufIndex]
        anrufIndex++

        // Standard: Dieser Kontakt bekommt die SMS jetzt – direkt vor seinem Anruf
        val smsVorher = smsText.length() > 0 && !smsSofortAnAlle && runde == 1
        if (smsVorher) alarmSmsSenden(listOf(kontakt))

        if (smsVorher && smsWarteSekunden > 0) {
            // Erst anrufen, wenn die SMS zugestellt ist – aber höchstens so lange warten wie eingestellt
            wartenderKontakt = kontakt
            handler.postDelayed(anrufNachSms, smsWarteSekunden * 1000L)
        } else {
            anrufen(kontakt)
        }
    }

    /** Die SMS des wartenden Kontakts ist zugestellt (oder gescheitert) → jetzt sofort anrufen. */
    private fun smsFuerWartendenErledigt(nummer: String?) {
        if (nummer != null && nummer == wartenderKontakt?.nummer) {
            handler.removeCallbacks(anrufNachSms)
            handler.post(anrufNachSms)
        }
    }

    /**
     * @param mitZeitlimit false = nicht automatisch auflegen (beim Rückruf, wenn der Kontakt
     *                     beim ersten Mal gerade abgenommen hatte, als die App aufgelegt hat)
     */
    @SuppressLint("MissingPermission")
    private fun anrufen(kontakt: Kontakt, mitZeitlimit: Boolean = true) {
        val c = ctx ?: return
        if (!aktiv) return
        aktuellerKontakt = kontakt
        vonUnsAufgelegt = false
        gespraechLaeuft = false
        melden(Code.ANRUF, T("Rufe {0} an ({1}/{2})", kontakt.anzeige, anrufIndex, anrufListe.size))

        // Zeitlimit ab Wählen: danach selbst auflegen und den Nächsten anrufen
        handler.removeCallbacks(zeitAbgelaufen)
        if (mitZeitlimit && klingelSekunden > 0) {
            handler.postDelayed(zeitAbgelaufen, klingelSekunden * 1000L)
        }
        try {
            anrufStartMs = System.currentTimeMillis()
            val extras = Bundle().apply {
                putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true)
            }
            c.getSystemService(TelecomManager::class.java)
                .placeCall(Uri.fromParts("tel", kontakt.nummer, null), extras)
        } catch (e: Exception) {
            Log.e(TAG, "Anruf fehlgeschlagen", e)
            melden(Code.ANRUF_INFO, T("Anruf an {0} fehlgeschlagen", kontakt.anzeige))
        }
    }

    /**
     * Anruf-Erkennung (AnrufBeobachtung): Der Kontakt hat abgenommen → nicht mehr nach der Klingeldauer auflegen.
     * Ob es eine Mailbox war, kann Android nicht unterscheiden.
     */
    fun abgenommen() {
        if (!aktiv || !anrufLaeuft || gespraechLaeuft) return
        gespraechLaeuft = true
        handler.removeCallbacks(zeitAbgelaufen)
        melden(Code.ANRUF_INFO, T("{0} hat abgenommen – Gespräch läuft", aktuellerKontakt?.anzeige ?: "?"))
    }

    /** Klingeldauer abgelaufen → auflegen. Ob doch jemand dran war, prüft nachAnrufEntscheiden(). */
    @SuppressLint("MissingPermission")
    private fun auflegenWeilNiemandAbnimmt() {
        val c = ctx ?: return
        if (!aktiv || gespraechLaeuft) return
        // Der Anruf ist nie zustande gekommen (z. B. kein Netz) → nicht ewig warten, gleich den Nächsten
        if (!anrufLaeuft) {
            melden(Code.NICHT_ERREICHT, T("Anruf an {0} kam nicht zustande – nächster Kontakt", aktuellerKontakt?.anzeige ?: "?"))
            naechsterAnruf()
            return
        }
        if (!hatRecht(c, Manifest.permission.ANSWER_PHONE_CALLS)) {
            melden(Code.ANRUF_INFO, T("Auflegen nicht erlaubt – klingelt weiter"))
            return
        }
        try {
            vonUnsAufgelegt = true
            @Suppress("DEPRECATION")
            val ok = c.getSystemService(TelecomManager::class.java).endCall()
            if (ok) melden(Code.ANRUF_INFO, T("Keine Antwort nach {0} s – lege auf", klingelSekunden))
            else { vonUnsAufgelegt = false; melden(Code.ANRUF_INFO, T("Auflegen nicht möglich – klingelt weiter")) }
        } catch (e: Exception) {
            vonUnsAufgelegt = false
            Log.e(TAG, "Auflegen fehlgeschlagen", e)
            melden(Code.ANRUF_INFO, T("Auflegen nicht möglich – klingelt weiter"))
        }
    }

    private fun anrufStatusGeaendert(status: Int) {
        when (status) {
            TelephonyManager.CALL_STATE_OFFHOOK -> anrufLaeuft = true
            TelephonyManager.CALL_STATE_IDLE -> if (anrufLaeuft) {
                anrufLaeuft = false
                handler.removeCallbacks(zeitAbgelaufen)
                // Kurz warten, bis der Anruf in der Anrufliste steht
                handler.postDelayed(nachAnruf, 3000)
            }
        }
    }

    private fun nachAnrufEntscheiden() {
        if (!aktiv) return
        val wer = aktuellerKontakt?.anzeige ?: "?"
        val angenommen = letzterAnrufAngenommen()

        // Sicherheitsnetz: Die App hat wegen Zeitablauf aufgelegt, aber der Kontakt hatte
        // gerade abgenommen → sofort zurückrufen, diesmal ohne Zeitlimit
        if (angenommen == true && vonUnsAufgelegt) {
            vonUnsAufgelegt = false
            melden(Code.ANRUF_INFO, T("{0} hatte gerade abgenommen – rufe erneut an", wer))
            aktuellerKontakt?.let { handler.postDelayed({ anrufen(it, mitZeitlimit = false) }, 1500) }
            return
        }
        vonUnsAufgelegt = false

        when (angenommen) {
            true -> {
                melden(Code.ANGENOMMEN, T("{0} hat angenommen ✓", wer))
                angenommenIrgendwer = true
                if (!weiterNachAnnahme) {
                    melden(Code.ANRUF_INFO, T("Keine weiteren Anrufe"))
                    beenden()
                    return
                }
            }
            false -> melden(Code.NICHT_ERREICHT, T("{0} nicht erreicht", wer))
            null -> melden(Code.ANRUF_INFO, T("Annahme nicht prüfbar"))
        }
        naechsterAnruf()
    }

    /** Dauer > 0 in der Anrufliste = angenommen (auch Mailbox!). null = nicht prüfbar. */
    private fun letzterAnrufAngenommen(): Boolean? {
        val c = ctx ?: return null
        if (!hatRecht(c, Manifest.permission.READ_CALL_LOG)) return null
        try {
            c.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.DURATION),
                "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.DATE} >= ?",
                arrayOf(CallLog.Calls.OUTGOING_TYPE.toString(), (anrufStartMs - 5000).toString()),
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val dauer = cursor.getLong(0)
                    Log.i(TAG, "Letzter Anruf: $dauer s Gesprächsdauer")
                    return dauer > 0
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Anrufliste nicht lesbar", e)
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun anrufBeobachtungStarten() {
        val c = ctx ?: return
        if (!hatRecht(c, Manifest.permission.READ_PHONE_STATE)) {
            melden(Code.ANRUF_INFO, T("Telefonstatus nicht erlaubt – nur Kontakt 1 wird angerufen"))
            return
        }
        val tm = c.getSystemService(TelephonyManager::class.java) ?: return
        anrufLaeuft = false
        anrufBeobachtungStoppen()

        if (Build.VERSION.SDK_INT >= 31) {
            val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) = anrufStatusGeaendert(state)
            }
            tm.registerTelephonyCallback(c.mainExecutor, callback)
            beobachter = callback
        } else {
            @Suppress("DEPRECATION")
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onCallStateChanged(state: Int, phoneNumber: String?) =
                    anrufStatusGeaendert(state)
            }
            @Suppress("DEPRECATION")
            tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            beobachter = listener
        }
    }

    private fun anrufBeobachtungStoppen() {
        val c = ctx ?: return
        val tm = c.getSystemService(TelephonyManager::class.java)
        val b = beobachter
        if (tm != null && b != null) {
            if (Build.VERSION.SDK_INT >= 31 && b is TelephonyCallback) {
                tm.unregisterTelephonyCallback(b)
            } else if (b is PhoneStateListener) {
                @Suppress("DEPRECATION")
                tm.listen(b, PhoneStateListener.LISTEN_NONE)
            }
        }
        beobachter = null
    }

    private fun hatRecht(c: Context, recht: String) =
        c.checkSelfPermission(recht) == PackageManager.PERMISSION_GRANTED
}
