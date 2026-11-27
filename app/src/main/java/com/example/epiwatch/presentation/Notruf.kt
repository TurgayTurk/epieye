package com.example.epiwatch.presentation

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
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
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Schickt im Notfall SMS mit Standort und ruft die Notfallkontakte
 * nacheinander an (über die eigene Mobilfunkverbindung der Uhr).
 *
 * Ablauf:
 *  1. standortAnfordern()  – schon beim Start des Countdowns, damit der Standort rechtzeitig da ist
 *  2. ausloesen()          – Ist das Handy mit der EpiEye-Handy-App erreichbar, übernimmt das Handy
 *                            (besserer Empfang). Sonst – oder wenn das Handy nicht antwortet –
 *                            macht die Uhr es selbst: SMS an alle, dann Anrufe nacheinander.
 *  3. entwarnung()         – stoppt weitere Anrufe und schickt eine Entwarnungs-SMS
 */
class Notruf(
    private val context: Context,
    private val einstellungen: Einstellungen,
    /** Meldung für Anzeige + Protokoll: (Kennung siehe [Code], übersetzter Text) */
    private val statusMelden: (String, String) -> Unit
) {
    companion object {
        private const val AKTION_SMS_GESENDET = "com.example.epiwatch.SMS_GESENDET"
        private const val AKTION_SMS_ZUGESTELLT = "com.example.epiwatch.SMS_ZUGESTELLT"
    }

    private val handler = Handler(Looper.getMainLooper())

    private var standort: Location? = null
    private var standortAbbruch: CancellationSignal? = null
    private var standortToken: CancellationTokenSource? = null

    /** Wer hat (von der Uhr) eine Alarm-SMS bekommen? → nur diese bekommen die Entwarnung. */
    private val benachrichtigt = mutableListOf<Kontakt>()

    private var aktiv = false
    /** Hat mindestens eine Alarm-SMS das Netz verlassen oder hat jemand abgenommen? */
    private val RUNDEN_PAUSE_MS = 5_000L      // Pause vor der nächsten Anrufrunde
    private var jemandErreicht = false
    /** Hat in diesem Notruf jemand einen Anruf angenommen? (für weitere Anrufrunden) */
    private var angenommenIrgendwer = false
    /** Aktuelle Anrufrunde (1 = erste). */
    private var runde = 1
    /** Wird aufgerufen, wenn am Ende niemand erreicht wurde (→ Alarmton auf der Uhr). */
    var beiNiemandErreicht: (() -> Unit)? = null
    private val niemandErreichtPruefen = Runnable { erreichtPruefen() }
    private var smsGesendet = false
    private var smsZaehler = 0

    private var anrufListe: List<Kontakt> = emptyList()
    private var anrufIndex = 0
    private var anrufLaeuft = false
    private var anrufStartMs = 0L
    private var aktuellerKontakt: Kontakt? = null
    private var wartenderKontakt: Kontakt? = null   // SMS ist raus, Anruf wartet auf Zustellung
    private val anrufNachSms = Runnable { wartenderKontakt?.let { wartenderKontakt = null; anrufen(it) } }
    private var vonUnsAufgelegt = false       // hat die App selbst wegen Zeitablauf aufgelegt?
    private val zeitAbgelaufen = Runnable { auflegenWeilNiemandAbnimmt() }
    private var anrufBeobachter: Any? = null

    // Notruf über das Handy
    private val nachrichten = Wearable.getMessageClient(context)
    private var handyKnoten: String? = null
    private var handyBestaetigt = false
    private var lokalGestartet = false

    /** Empfängt Rückmeldungen der Handy-App. */
    private val handyEmpfaenger = MessageClient.OnMessageReceivedListener { handyNachricht(it) }

    private fun handyNachricht(nachricht: MessageEvent) {
        when (nachricht.path) {
            Pfade.OK -> {
                handyBestaetigt = true
                // Die Uhr hatte schon selbst angefangen → ab jetzt macht nur noch das Handy weiter
                if (lokalGestartet && aktiv) {
                    statusMelden(Code.NOTRUF_INFO, T("Handy hat doch übernommen – Uhr stoppt eigene SMS und Anrufe"))
                    anrufListe = emptyList()
                    wartenderKontakt = null
                    handler.removeCallbacks(anrufNachSms)
                    handler.removeCallbacks(zeitAbgelaufen)
                }
            }
            Pfade.STATUS -> {
                // Format: "KENNUNG|Text" – ausgewertet wird nur die Kennung, nie der (übersetzte) Text
                val roh = String(nachricht.data, Charsets.UTF_8)
                val code = roh.substringBefore("|", Code.NOTRUF_INFO)
                val text = roh.substringAfter("|")
                statusMelden(code, "📱 $text")
                if (code == Code.ANGENOMMEN || code == Code.SMS_OK) jemandErreicht = true
                if (code == Code.ALLE_ANGERUFEN && !lokalGestartet) erreichtPruefen()
            }
        }
    }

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
                        statusMelden(if (art == "alarm") Code.SMS_OK else Code.SMS_NEBEN, T("{0} an {1} gesendet ✓", was, wer))
                        if (art == "alarm" && aktiv) {
                            val k = Kontakt(intent.getStringExtra("name") ?: "", intent.getStringExtra("nummer") ?: "",
                                intent.getStringExtra("sprache") ?: "")
                            if (k !in benachrichtigt) benachrichtigt.add(k)
                            jemandErreicht = true
                        }
                    }
                } else {
                    statusMelden(Code.SMS_FEHLER, T("{0} an {1} fehlgeschlagen ({2})", was, wer, smsFehlerText(resultCode)))
                    if (art == "alarm") smsFuerWartendenErledigt(intent.getStringExtra("nummer"))
                }
                AKTION_SMS_ZUGESTELLT -> if (letzterTeil) {
                    statusMelden(Code.SMS_ZUGESTELLT, T("{0} an {1} zugestellt ✓", was, wer))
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

    init {
        ContextCompat.registerReceiver(
            context, smsErgebnis,
            IntentFilter().apply { addAction(AKTION_SMS_GESENDET); addAction(AKTION_SMS_ZUGESTELLT) },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        nachrichten.addListener(handyEmpfaenger)
    }

    /** Beim Beenden der App aufrufen. */
    fun freigeben() {
        try {
            context.unregisterReceiver(smsErgebnis)
        } catch (_: Exception) {
        }
        nachrichten.removeListener(handyEmpfaenger)
        anrufBeobachtungStoppen()
        handler.removeCallbacksAndMessages(null)
    }

    // ---------- Standort ----------

    /**
     * Holt den Standort über den Google-Standortdienst. Auf der Uhr nutzt dieser automatisch
     * auch das GPS des gekoppelten Handys und WLAN – klappt daher auch drinnen.
     * Zusätzlich (als Reserve) das GPS der Uhr direkt.
     */
    @SuppressLint("MissingPermission")
    fun standortAnfordern() {
        standort = null
        if (!hatRecht(Manifest.permission.ACCESS_FINE_LOCATION) &&
            !hatRecht(Manifest.permission.ACCESS_COARSE_LOCATION)
        ) {
            statusMelden(Code.STANDORT, T("Standort nicht erlaubt (Berechtigung fehlt)"))
            return
        }

        try {
            val fused = LocationServices.getFusedLocationProviderClient(context)
            fused.lastLocation.addOnSuccessListener { letzter ->
                if (letzter != null && standort == null) standort = letzter
            }
            val token = CancellationTokenSource()
            standortToken = token
            fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, token.token)
                .addOnSuccessListener { neu -> if (neu != null) standort = neu }
        } catch (e: Exception) {
            Log.e("EpiEye", "Google-Standortdienst fehlgeschlagen", e)
        }

        val lm = context.getSystemService(LocationManager::class.java) ?: return
        try {
            val anbieter = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .filter { lm.isProviderEnabled(it) }
            if (anbieter.isEmpty()) return

            // Reserve: zuletzt bekannter GPS-Standort der Uhr
            if (standort == null) {
                standort = anbieter.mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
            }

            // Aktuellen Standort anfordern (kommt meist innerhalb des Countdowns)
            val signal = CancellationSignal()
            standortAbbruch = signal
            lm.getCurrentLocation(anbieter.first(), signal, context.mainExecutor) { neu ->
                // GPS der Uhr nur nehmen, wenn es genauer ist als das, was wir schon haben
                if (neu != null && (standort == null || neu.accuracy < standort!!.accuracy)) standort = neu
            }
        } catch (e: Exception) {
            Log.e("EpiEye", "Standort fehlgeschlagen", e)
        }
    }

    // ---------- Notruf auslösen ----------

    fun ausloesen() {
        aktiv = true
        handyKnoten = null
        handyBestaetigt = false
        lokalGestartet = false
        alarmSmsGesendet.clear()

        jemandErreicht = false
        handler.removeCallbacks(niemandErreichtPruefen)

        val kontakte = einstellungen.aktiveKontakte()
        if (kontakte.isEmpty()) {
            statusMelden(Code.NOTRUF_INFO, T("Keine Notfallkontakte eingetragen!"))
            erreichtPruefen()
            return
        }

        // Nach einem Neustart vor der PIN-Eingabe ist die Anrufliste nicht lesbar →
        // ob jemand abgenommen hat, lässt sich nicht prüfen; dann wird sicherheitshalber weiter angerufen.
        if (!Speicher.entsperrt(context)) {
            statusMelden(Code.NOTRUF_INFO, T("Uhr seit Neustart noch gesperrt – Annahme nicht prüfbar, es wird weiter angerufen"))
        }

        // Standort fürs Protokoll festhalten
        statusMelden(Code.STANDORT, standort?.let {
            T("Standort: {0}, {1} (+/- {2} m)", "%.6f".format(Locale.US, it.latitude),
                "%.6f".format(Locale.US, it.longitude), it.accuracy.toInt())
        } ?: T("Standort unbekannt"))

        if (!einstellungen.ueberHandy) {
            lokalAusloesen(kontakte)
            return
        }

        // Ist das Handy mit der EpiEye-Handy-App erreichbar?
        statusMelden(Code.NOTRUF_INFO, T("Suche Handy …"))
        Wearable.getCapabilityClient(context)
            .getCapability(Pfade.FAEHIGKEIT_HANDY, CapabilityClient.FILTER_REACHABLE)
            .addOnSuccessListener { info ->
                val knoten = info.nodes.firstOrNull { it.isNearby } ?: info.nodes.firstOrNull()
                if (knoten == null) {
                    statusMelden(Code.NOTRUF_INFO, T("Handy nicht erreichbar – Uhr übernimmt"))
                    lokalAusloesen(kontakte)
                } else {
                    anHandySenden(knoten.id, kontakte)
                }
            }
            .addOnFailureListener {
                statusMelden(Code.NOTRUF_INFO, T("Handy nicht erreichbar – Uhr übernimmt"))
                lokalAusloesen(kontakte)
            }

        // Sicherheitsnetz: Bestätigt das Handy nicht innerhalb von 10 s, macht es die Uhr selbst
        handler.postDelayed({
            if (aktiv && !handyBestaetigt && !lokalGestartet) {
                statusMelden(Code.NOTRUF_INFO, T("Handy antwortet nicht – Uhr übernimmt"))
                lokalAusloesen(kontakte)
            }
        }, 15_000)
    }

    private fun anHandySenden(knoten: String, kontakte: List<Kontakt>) {
        handyKnoten = knoten
        // SMS-Texte in jeder Sprache, die ein Kontakt braucht – das Handy wählt je Kontakt den passenden
        val sprachen = kontakte.map { it.smsSprache }.distinct()
        fun jeSprache(text: (Sprache) -> String) = JSONObject().apply {
            if (einstellungen.smsSenden) for (sp in sprachen) put(sp.code, text(sp))
        }
        val daten = JSONObject()
            .put("sms", jeSprache { alarmText(it) })
            .put("smsKarte", jeSprache { kartenText(it) })
            .put("smsMedikamente", jeSprache { einstellungen.medikamenteSmsText(it) })
            .put("anrufen", einstellungen.anrufen)
            .put("weiterNachAnnahme", einstellungen.weiterNachAnnahme)
            .put("smsSofortAnAlle", einstellungen.smsSofortAnAlle)
            .put("klingelSekunden", einstellungen.klingelSekunden)
            .put("runden", einstellungen.anrufRunden)
            .put("smsWarteSekunden", einstellungen.smsWarteSekunden)
            .put("kontakte", kontakteAlsJson(kontakte))
        nachrichten.sendMessage(knoten, Pfade.NOTRUF, daten.toString().toByteArray(Charsets.UTF_8))
            .addOnSuccessListener { statusMelden(Code.NOTRUF_INFO, T("Alarm ans Handy gesendet …")) }
            .addOnFailureListener {
                statusMelden(Code.NOTRUF_INFO, T("Senden ans Handy fehlgeschlagen – Uhr übernimmt"))
                lokalAusloesen(kontakte)
            }
    }

    /** Kontakte fürs Handy – mit der tatsächlichen SMS-Sprache jedes Kontakts. */
    private fun kontakteAlsJson(kontakte: List<Kontakt>) = JSONArray().apply {
        for (k in kontakte) put(JSONObject().put("name", k.name).put("nummer", k.nummer).put("sprache", k.smsSprache.code))
    }

    /** Die Uhr verschickt SMS und ruft selbst an (über eSIM bzw. über das Handy per Bluetooth). */
    private fun lokalAusloesen(kontakte: List<Kontakt>) {
        if (!aktiv || lokalGestartet) return
        lokalGestartet = true
        benachrichtigt.clear()

        // SMS sofort an alle – oder (Standard) jeweils direkt vor dem Anruf, siehe naechsterAnruf()
        if (einstellungen.smsSenden && (einstellungen.smsSofortAnAlle || !einstellungen.anrufen)) {
            alarmSmsSenden(kontakte)
        }
        // Nur SMS, keine Anrufe: nach 45 s nachsehen, ob wenigstens eine SMS rausging
        if (!einstellungen.anrufen) handler.postDelayed(niemandErreichtPruefen, 45_000)

        if (einstellungen.anrufen) {
            anrufListe = kontakte
            anrufIndex = 0
            runde = 1
            angenommenIrgendwer = false
            anrufBeobachtungStarten()
            naechsterAnruf()
        }
    }

    /** Am Ende des Ablaufs: Wurde niemand erreicht, Alarmton auf der Uhr (Hilfe vor Ort). */
    private fun erreichtPruefen() {
        handler.removeCallbacks(niemandErreichtPruefen)
        if (!aktiv || jemandErreicht) return
        statusMelden(Code.NIEMAND_ERREICHT, T("Niemand erreicht – Alarmton auf der Uhr"))
        beiNiemandErreicht?.invoke()
    }

    /** Vor dem Auslösen abgebrochen (Countdown): nichts wurde verschickt. */
    fun abbrechen() {
        standortStoppen()
        aktiv = false
        wartenderKontakt = null
    }

    private fun standortStoppen() {
        standortAbbruch?.cancel()
        standortToken?.cancel()
    }

    /** Nach dem Auslösen: weitere Anrufe stoppen und Entwarnung schicken. */
    fun entwarnung() {
        val warAktiv = aktiv
        aktiv = false
        standortStoppen()
        anrufBeobachtungStoppen()
        handler.removeCallbacksAndMessages(null)
        wartenderKontakt = null

        // Hat das Handy den Notruf übernommen → Handy schickt auch die Entwarnung (Text je Sprache)
        val knoten = handyKnoten
        if (warAktiv && knoten != null && handyBestaetigt) {
            val texte = JSONObject().apply {
                if (einstellungen.smsSenden) for (sp in einstellungen.aktiveKontakte().map { it.smsSprache }.distinct())
                    put(sp.code, entwarnungText(sp))
            }
            val daten = JSONObject()
                .put("sms", texte)
                .put("kontakte", kontakteAlsJson(einstellungen.aktiveKontakte()))
            nachrichten.sendMessage(knoten, Pfade.ENTWARNUNG, daten.toString().toByteArray(Charsets.UTF_8))
        }

        // Hat die Uhr selbst SMS verschickt → Entwarnung nur an die, die eine Alarm-SMS bekommen haben
        if (warAktiv && smsGesendet && benachrichtigt.isNotEmpty()) {
            val empfaenger = benachrichtigt.toList()
            smsAnAlle(empfaenger, "entwarnung") { entwarnungText(it) }
        }
        smsGesendet = false
        benachrichtigt.clear()
        handyKnoten = null
    }

    // ---------- SMS ----------

    /**
     * Erste SMS: OHNE Link (SMS mit Links werden von Anbietern/Spamfiltern oft aussortiert).
     * Der Standort steht als Koordinaten drin. Nur einfache Zeichen → passt in weniger SMS-Teile.
     */
    private fun alarmText(sp: Sprache): String {
        val ort = standort?.let {
            TIn(sp, "Standort: {0}, {1} (+/- {2} m).", "%.6f".format(Locale.US, it.latitude),
                "%.6f".format(Locale.US, it.longitude), it.accuracy.toInt())
        } ?: TIn(sp, "Standort unbekannt.")
        val anruf = if (einstellungen.anrufen)
            " " + TIn(sp, "Gleich kommt ein Anruf - hörst du nur Stille oder Geräusche, ist es ein Anfall.") +
                // Android meldet nicht, wann abgenommen wird → nach der Klingeldauer wird aufgelegt und, falls doch
                // abgenommen war, sofort neu angerufen. Das soll der Kontakt wissen.
                " " + TIn(sp, "Bricht der Anruf ab, ruft EpiEye sofort wieder an.") else ""
        val sturz = Waechter.grund == "STURZ"
        val kopf = if (einstellungen.name.isBlank()) {
            if (sturz) TIn(sp, "EpiEye-ALARM: Möglicher Sturz (evtl. Anfall)!")
            else TIn(sp, "EpiEye-ALARM: Möglicher epileptischer Anfall!")
        } else {
            if (sturz) TIn(sp, "EpiEye-ALARM: Möglicher Sturz (evtl. Anfall) bei {0}!", einstellungen.name)
            else TIn(sp, "EpiEye-ALARM: Möglicher epileptischer Anfall bei {0}!", einstellungen.name)
        }
        // Puls (Einstellung, Standard aus): letzter Wert + Maximum, mit Hinweis auf Ungenauigkeit.
        // Nur einfache Zeichen (kein Gedankenstrich), damit die SMS nicht unnötig in mehr Teile zerfällt.
        val puls = if (einstellungen.pulsInSms && Waechter.puls > 0)
            " " + TIn(sp, "Puls zuletzt {0} bpm (max {1}), an der Uhr gemessen - bei Bewegung ungenau.",
                Waechter.puls, maxOf(Waechter.pulsMax, Waechter.puls)) else ""
        return "$kopf $ort$puls$anruf"
    }

    /** Zweite SMS: nur der Karten-Link. Wird sie gefiltert, steht der Standort trotzdem in der ersten. */
    private fun kartenText(sp: Sprache): String = standort?.let {
        TIn(sp, "Karte: {0}", "https://maps.google.com/?q=%.6f,%.6f".format(Locale.US, it.latitude, it.longitude))
    } ?: ""

    private fun entwarnungText(sp: Sprache): String =
        if (einstellungen.name.isBlank()) TIn(sp, "EpiEye-Entwarnung: Alles in Ordnung, der Alarm wurde aufgehoben.")
        else TIn(sp, "EpiEye-Entwarnung: Bei {0} ist alles in Ordnung, der Alarm wurde aufgehoben.", einstellungen.name)

    /** Alarm-SMS (und ggf. Karten-Link) an diese Kontakte. */
    /** Nummern, die bei diesem Alarm schon ihre Alarm-SMS bekommen haben – niemand bekommt sie doppelt. */
    private val alarmSmsGesendet = mutableSetOf<String>()

    private fun alarmSmsSenden(kontakte: List<Kontakt>) {
        val neu = kontakte.filter { alarmSmsGesendet.add(it.nummer) }
        if (neu.isEmpty()) return
        smsAnAlle(neu, "alarm") { alarmText(it) }
        smsAnAlle(neu, "karte") { kartenText(it) }
        smsAnAlle(neu, "medikamente") { einstellungen.medikamenteSmsText(it) }
    }

    /**
     * Holt den SmsManager für die SIM/eSIM der Uhr.
     * Auf Uhren ist oft keine "Standard-SIM für SMS" gesetzt – dann nehmen wir die erste aktive.
     */
    @SuppressLint("MissingPermission")
    private fun smsManager(): SmsManager {
        var subId = SmsManager.getDefaultSmsSubscriptionId()
        if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID &&
            hatRecht(Manifest.permission.READ_PHONE_STATE)
        ) {
            subId = context.getSystemService(SubscriptionManager::class.java)
                ?.activeSubscriptionInfoList?.firstOrNull()?.subscriptionId
                ?: SubscriptionManager.INVALID_SUBSCRIPTION_ID
        }
        Log.i("EpiEye", "SMS über SIM-Abo $subId")

        val gueltig = subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID
        return if (Build.VERSION.SDK_INT >= 31) {
            val basis = context.getSystemService(SmsManager::class.java)
            if (gueltig) basis.createForSubscriptionId(subId) else basis
        } else {
            @Suppress("DEPRECATION")
            if (gueltig) SmsManager.getSmsManagerForSubscriptionId(subId) else SmsManager.getDefault()
        }
    }

    /**
     * @param art "alarm" (zählt als benachrichtigt), "karte", "medikamente" oder "entwarnung"
     * @param textFuer Text in der SMS-Sprache des jeweiligen Kontakts (leer = nichts senden)
     */
    private fun smsAnAlle(kontakte: List<Kontakt>, art: String, textFuer: (Sprache) -> String) {
        if (!hatRecht(Manifest.permission.SEND_SMS)) {
            statusMelden(Code.SMS_FEHLER, T("SMS nicht erlaubt (Berechtigung fehlt)"))
            return
        }
        val sms = try {
            smsManager()
        } catch (e: Exception) {
            Log.e("EpiEye", "Kein SmsManager", e)
            statusMelden(Code.SMS_FEHLER, T("SMS nicht möglich: {0}", e.message))
            return
        }

        for (k in kontakte) {
            val text = textFuer(k.smsSprache)
            if (text.isBlank()) continue
            try {
                val teile = sms.divideMessage(text)
                val gesendet = rueckmeldungen(AKTION_SMS_GESENDET, k, art, teile.size)
                val zugestellt = rueckmeldungen(AKTION_SMS_ZUGESTELLT, k, art, teile.size)
                sms.sendMultipartTextMessage(k.nummer, null, teile, gesendet, zugestellt)
                if (art == "alarm") statusMelden(Code.SMS_SENDE, T("SMS an {0} wird gesendet …", k.anzeige))
            } catch (e: Exception) {
                Log.e("EpiEye", "SMS an ${k.anzeige} fehlgeschlagen", e)
                statusMelden(Code.SMS_FEHLER, T("{0} an {1} fehlgeschlagen: {2}", smsBezeichnung(art), k.anzeige, e.message))
            }
        }
        smsGesendet = true
    }

    /** Für jeden SMS-Teil eine Rückmeldung (gesendet bzw. zugestellt) anfordern. */
    private fun rueckmeldungen(aktion: String, k: Kontakt, art: String, anzahl: Int): ArrayList<PendingIntent> {
        val liste = ArrayList<PendingIntent>()
        for (i in 0 until anzahl) {
            val intent = Intent(aktion)
                .setPackage(context.packageName)
                .putExtra("kontakt", k.anzeige)
                .putExtra("name", k.name)
                .putExtra("nummer", k.nummer)
                .putExtra("sprache", k.sprache)
                .putExtra("art", art)
                .putExtra("teil", i)
                .putExtra("teile", anzahl)
            liste.add(
                PendingIntent.getBroadcast(
                    context, smsZaehler++, intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
        }
        return liste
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
        if (!aktiv) return
        if (anrufIndex >= anrufListe.size) {
            // Niemand hat abgenommen → weitere Runde (Einstellung „Anrufrunden“), SMS nicht noch einmal
            if (!angenommenIrgendwer && runde < einstellungen.anrufRunden) {
                runde++
                anrufIndex = 0
                statusMelden(Code.ANRUF_INFO, T("Niemand hat abgenommen – Anrufrunde {0} von {1}", runde, einstellungen.anrufRunden))
                handler.postDelayed({ naechsterAnruf() }, RUNDEN_PAUSE_MS)
                return
            }
            statusMelden(Code.ALLE_ANGERUFEN, T("Alle Kontakte wurden angerufen"))
            erreichtPruefen()
            anrufBeobachtungStoppen()
            return
        }
        if (!hatRecht(Manifest.permission.CALL_PHONE)) {
            statusMelden(Code.ANRUF_INFO, T("Anrufen nicht erlaubt (Berechtigung fehlt)"))
            erreichtPruefen()
            return
        }

        val kontakt = anrufListe[anrufIndex]
        anrufIndex++

        // Standard: Dieser Kontakt bekommt die SMS jetzt – direkt vor seinem Anruf
        val smsVorher = einstellungen.smsSenden && !einstellungen.smsSofortAnAlle && runde == 1
        if (smsVorher) alarmSmsSenden(listOf(kontakt))

        if (smsVorher && einstellungen.smsWarteSekunden > 0) {
            // Erst anrufen, wenn die SMS zugestellt ist – aber höchstens so lange warten wie eingestellt
            wartenderKontakt = kontakt
            handler.postDelayed(anrufNachSms, einstellungen.smsWarteSekunden * 1000L)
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

    @SuppressLint("MissingPermission")
    private fun anrufen(kontakt: Kontakt, mitZeitlimit: Boolean = true) {
        if (!aktiv) return
        aktuellerKontakt = kontakt
        vonUnsAufgelegt = false
        statusMelden(Code.ANRUF, T("Rufe {0} an ({1}/{2})", kontakt.anzeige, anrufIndex, anrufListe.size))

        // Zeitlimit ab Wählen: danach selbst auflegen und den Nächsten anrufen
        handler.removeCallbacks(zeitAbgelaufen)
        if (mitZeitlimit && einstellungen.klingelSekunden > 0) {
            handler.postDelayed(zeitAbgelaufen, einstellungen.klingelSekunden * 1000L)
        }
        try {
            anrufStartMs = System.currentTimeMillis()
            val telecom = context.getSystemService(TelecomManager::class.java)
            // Lautsprecher an, damit der Kontakt Geräusche im Raum hören kann
            val extras = Bundle().apply {
                putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true)
            }
            telecom.placeCall(Uri.fromParts("tel", kontakt.nummer, null), extras)
        } catch (e: Exception) {
            Log.e("EpiEye", "Anruf an ${kontakt.anzeige} fehlgeschlagen", e)
            statusMelden(Code.ANRUF_INFO, T("Anruf an {0} fehlgeschlagen", kontakt.anzeige))
        }
    }

    /** Klingeldauer abgelaufen → auflegen. Ob doch jemand dran war, prüft nachAnrufEntscheiden(). */
    @SuppressLint("MissingPermission")
    private fun auflegenWeilNiemandAbnimmt() {
        if (!aktiv) return
        // Der Anruf ist nie zustande gekommen (z. B. kein Netz, oder vom System blockiert) →
        // nicht ewig warten, sondern gleich den Nächsten versuchen
        if (!anrufLaeuft) {
            statusMelden(Code.ANRUF_INFO, T("Anruf an {0} kam nicht zustande – nächster Kontakt", aktuellerKontakt?.anzeige ?: "?"))
            naechsterAnruf()
            return
        }
        if (!hatRecht(Manifest.permission.ANSWER_PHONE_CALLS)) {
            statusMelden(Code.ANRUF_INFO, T("Auflegen nicht erlaubt – klingelt weiter"))
            return
        }
        try {
            vonUnsAufgelegt = true
            @Suppress("DEPRECATION")
            val ok = context.getSystemService(TelecomManager::class.java).endCall()
            if (ok) statusMelden(Code.ANRUF_INFO, T("Keine Antwort nach {0} s – lege auf", einstellungen.klingelSekunden))
            else { vonUnsAufgelegt = false; statusMelden(Code.ANRUF_INFO, T("Auflegen nicht möglich – klingelt weiter")) }
        } catch (e: Exception) {
            vonUnsAufgelegt = false
            Log.e("EpiEye", "Auflegen fehlgeschlagen", e)
            statusMelden(Code.ANRUF_INFO, T("Auflegen nicht möglich – klingelt weiter"))
        }
    }

    /** Reagiert auf Änderungen des Telefonstatus: Gespräch beendet → entscheiden, wie es weitergeht. */
    private fun anrufStatusGeaendert(status: Int) {
        when (status) {
            TelephonyManager.CALL_STATE_OFFHOOK -> anrufLaeuft = true
            TelephonyManager.CALL_STATE_IDLE -> if (anrufLaeuft) {
                anrufLaeuft = false
                handler.removeCallbacks(zeitAbgelaufen)
                // Kurz warten, bis das System den Anruf in die Anrufliste geschrieben hat
                handler.postDelayed({ nachAnrufEntscheiden() }, 3000)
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
            statusMelden(Code.ANRUF_INFO, T("{0} hatte gerade abgenommen – rufe erneut an", wer))
            aktuellerKontakt?.let { handler.postDelayed({ anrufen(it, mitZeitlimit = false) }, 1500) }
            return
        }
        vonUnsAufgelegt = false

        when (angenommen) {
            true -> {
                statusMelden(Code.ANGENOMMEN, T("{0} hat angenommen ✓", wer))
                jemandErreicht = true
                angenommenIrgendwer = true
                if (!einstellungen.weiterNachAnnahme) {
                    statusMelden(Code.ANRUF_INFO, T("Keine weiteren Anrufe"))
                    anrufBeobachtungStoppen()
                    return
                }
            }
            false -> statusMelden(Code.NICHT_ERREICHT, T("{0} nicht erreicht", wer))
            null -> statusMelden(Code.ANRUF_INFO, T("Annahme nicht prüfbar"))
        }
        naechsterAnruf()
    }

    /**
     * Schaut in der Anrufliste nach, ob der letzte ausgehende Anruf eine Gesprächsdauer hatte.
     * Dauer > 0 = angenommen (Achtung: auch eine Mailbox zählt als "angenommen").
     * null = konnte nicht geprüft werden.
     */
    private fun letzterAnrufAngenommen(): Boolean? {
        if (!hatRecht(Manifest.permission.READ_CALL_LOG)) return null
        try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.DURATION),
                "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.DATE} >= ?",
                arrayOf(CallLog.Calls.OUTGOING_TYPE.toString(), (anrufStartMs - 5000).toString()),
                "${CallLog.Calls.DATE} DESC"
            )?.use { c ->
                if (c.moveToFirst()) {
                    val dauer = c.getLong(0)
                    Log.i("EpiEye", "Letzter Anruf: $dauer s Gesprächsdauer")
                    return dauer > 0
                }
            }
        } catch (e: Exception) {
            Log.e("EpiEye", "Anrufliste nicht lesbar", e)
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun anrufBeobachtungStarten() {
        if (!hatRecht(Manifest.permission.READ_PHONE_STATE)) {
            statusMelden(Code.ANRUF_INFO, T("Telefonstatus nicht erlaubt – nur Kontakt 1 wird angerufen"))
            return
        }
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return
        anrufLaeuft = false

        if (Build.VERSION.SDK_INT >= 31) {
            val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) = anrufStatusGeaendert(state)
            }
            tm.registerTelephonyCallback(context.mainExecutor, callback)
            anrufBeobachter = callback
        } else {
            @Suppress("DEPRECATION")
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onCallStateChanged(state: Int, phoneNumber: String?) =
                    anrufStatusGeaendert(state)
            }
            @Suppress("DEPRECATION")
            tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            anrufBeobachter = listener
        }
    }

    private fun anrufBeobachtungStoppen() {
        val tm = context.getSystemService(TelephonyManager::class.java)
        val beobachter = anrufBeobachter
        if (tm != null && beobachter != null) {
            if (Build.VERSION.SDK_INT >= 31 && beobachter is TelephonyCallback) {
                tm.unregisterTelephonyCallback(beobachter)
            } else if (beobachter is PhoneStateListener) {
                @Suppress("DEPRECATION")
                tm.listen(beobachter, PhoneStateListener.LISTEN_NONE)
            }
        }
        anrufBeobachter = null
    }

    private fun hatRecht(recht: String) =
        context.checkSelfPermission(recht) == PackageManager.PERMISSION_GRANTED
}
