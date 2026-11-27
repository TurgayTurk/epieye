package com.example.epiwatch.presentation

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import com.google.android.gms.wearable.Wearable
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

/**
 * Ein Medikament mit seinen Einnahmezeiten.
 *
 * @param zeiten  Uhrzeiten als Minuten seit Mitternacht (z. B. 8:00 = 480)
 * @param tage    Wochentage als Bitmaske: Mo = 1, Di = 2, Mi = 4 … So = 64; 127 = täglich
 * @param hinweis 0 Egal · 1 Nüchtern · 2 Zum Essen · 3 Nach dem Essen
 */
data class Medikament(
    val id: Long = System.currentTimeMillis(),
    val name: String = "",
    val zeiten: List<Int> = listOf(8 * 60),
    val tage: Int = TAEGLICH,
    val hinweis: Int = 0,
    val notiz: String = "",
    val aktiv: Boolean = true
) {
    companion object {
        const val TAEGLICH = 127
        /** Texte werden beim Anzeigen mit T() übersetzt. */
        val HINWEISE = listOf(N("Egal"), N("Nüchtern"), N("Zum Essen"), N("Nach dem Essen"))
        val HINWEISE_LANG = listOf("", N("Nüchtern (vor dem Essen)"), N("Zum Essen"), N("Nach dem Essen"))
        val TAGE_KURZ = listOf(N("Mo"), N("Di"), N("Mi"), N("Do"), N("Fr"), N("Sa"), N("So"))

        fun ausJson(o: JSONObject): Medikament {
            val z = o.optJSONArray("zeiten") ?: JSONArray()
            return Medikament(
                id = o.optLong("id", System.currentTimeMillis()),
                name = o.optString("name"),
                zeiten = (0 until z.length()).map { z.getInt(it) }.sorted(),
                tage = o.optInt("tage", TAEGLICH),
                hinweis = o.optInt("hinweis", 0).coerceIn(0, 3),
                notiz = o.optString("notiz"),
                aktiv = o.optBoolean("aktiv", true)
            )
        }

        fun zeitText(minuten: Int): String = "%02d:%02d".format(minuten / 60, minuten % 60)
    }

    fun alsJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name)
        .put("zeiten", JSONArray().apply { zeiten.forEach { put(it) } })
        .put("tage", tage).put("hinweis", hinweis).put("notiz", notiz).put("aktiv", aktiv)

    val zeitenText: String get() = zeitenText(I18n.aktuell)
    fun zeitenText(s: Sprache): String =
        if (zeiten.isEmpty()) TIn(s, "ohne feste Zeit") else zeiten.joinToString(", ") { zeitText(it) }

    /** Einnahmehinweis lang, übersetzt ("" bei „Egal“). */
    fun hinweisLang(s: Sprache = I18n.aktuell): String = if (hinweis == 0) "" else TIn(s, HINWEISE_LANG[hinweis])

    /** Ohne Uhrzeit = keine Erinnerung, nur gespeichert (z. B. „bei Bedarf“). */
    val ohneZeit: Boolean get() = zeiten.isEmpty()

    /** Für die Notfall-SMS (in der SMS-Sprache), z. B. "Levetiracetam 500 mg (08:00, 20:00, zum Essen)". */
    fun smsText(s: Sprache): String {
        val teile = mutableListOf<String>()
        if (ohneZeit) teile.add(TIn(s, "bei Bedarf")) else {
            teile.add(zeitenText(s))
            if (tage != TAEGLICH) teile.add(tageText(s))
        }
        if (hinweis != 0) teile.add(hinweisLang(s).lowercase(s.locale))
        if (notiz.isNotBlank()) teile.add(notiz)
        return "$name (${teile.joinToString(", ")})"
    }

    val tageText: String get() = tageText(I18n.aktuell)
    fun tageText(s: Sprache): String = if (zeiten.isEmpty()) "" else when (tage) {
        TAEGLICH -> TIn(s, "täglich")
        31 -> TIn(s, "Mo–Fr")
        96 -> TIn(s, "Sa–So")
        0 -> TIn(s, "nie")
        else -> TAGE_KURZ.filterIndexed { i, _ -> tage and (1 shl i) != 0 }.joinToString(" ") { TIn(s, it) }
    }

    /** Text für die Erinnerung, z. B. "Levetiracetam 500 mg · Zum Essen". */
    val erinnerungsText: String
        get() = listOf(name, hinweisLang(), notiz).filter { it.isNotBlank() }.joinToString(" · ")
}

/**
 * Plant die Erinnerungen (AlarmManager), zeigt sie an und verarbeitet „Genommen“ / „Später“.
 *
 * Ablauf je Einnahme:
 *   Uhrzeit erreicht → Erinnerung (Vibration + Benachrichtigung mit „Genommen ✓“ / „Später“)
 *   „Später“         → in „Später“-Minuten erneut erinnern
 *   keine Reaktion   → nach „Nachhaken“-Minuten erneut erinnern, höchstens „Nachhaken“-mal
 *   danach           → im Protokoll als „verpasst“ vermerkt
 */
object MedPlaner {
    private const val KANAL = "medikamente"
    const val AKTION_FAELLIG = "com.example.epiwatch.MED_FAELLIG"     // geplante Uhrzeit
    const val AKTION_ERINNERN = "com.example.epiwatch.MED_ERINNERN"   // Später / Nachhaken
    const val AKTION_GENOMMEN = "com.example.epiwatch.MED_GENOMMEN"
    const val AKTION_SPAETER = "com.example.epiwatch.MED_SPAETER"
    const val EXTRA_MED = "med"
    const val EXTRA_GEPLANT = "geplant"
    const val EXTRA_VERSUCH = "versuch"
    const val EXTRA_MED_OEFFNEN = "medikament_oeffnen"

    /** Offene (noch nicht bestätigte) Einnahmen: "medId|geplantMs" – für den Erinnerungs-Bildschirm. */
    private fun offenPrefs(c: Context) = Speicher.prefs(c, "medikamente_offen")

    data class Offen(val med: Medikament, val geplantMs: Long)

    fun offene(c: Context): List<Offen> {
        val e = Einstellungen.holen(c)
        return offenPrefs(c).all.keys.mapNotNull { key ->
            val teile = key.split("|")
            val med = e.medikamente.firstOrNull { it.id == teile[0].toLongOrNull() } ?: return@mapNotNull null
            Offen(med, teile.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null)
        }.sortedBy { it.geplantMs }
    }

    // ---------- Planen ----------

    /** Alle Erinnerungen neu planen (nach Änderung, Neustart, Zeitumstellung). Plant jeweils die nächste Uhrzeit. */
    fun planen(c: Context) {
        val app = c.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(faelligIntent(app))

        val naechste = naechsteEinnahme(app) ?: return
        stellen(am, naechste, faelligIntent(app))
        Log.i("EpiEye", "Nächste Medikamenten-Erinnerung: ${java.util.Date(naechste)}")
    }

    /** Frühester Zeitpunkt (ms) einer aktiven Einnahme nach jetzt. */
    private fun naechsteEinnahme(c: Context, nach: Long = System.currentTimeMillis()): Long? =
        Einstellungen.holen(c).medikamente.filter { it.aktiv && it.name.isNotBlank() }
            .flatMap { m -> m.zeiten.mapNotNull { naechsterTermin(m, it, nach) } }
            .minOrNull()

    /** Nächster Termin dieser Uhrzeit an einem erlaubten Wochentag (innerhalb von 8 Tagen). */
    private fun naechsterTermin(m: Medikament, minuten: Int, nach: Long): Long? {
        val cal = Calendar.getInstance()
        cal.timeInMillis = nach
        cal.set(Calendar.HOUR_OF_DAY, minuten / 60)
        cal.set(Calendar.MINUTE, minuten % 60)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        repeat(8) {
            val tag = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7       // Mo = 0 … So = 6
            if (cal.timeInMillis > nach && (m.tage and (1 shl tag)) != 0) return cal.timeInMillis
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return null
    }

    private fun stellen(am: AlarmManager, zeit: Long, pi: PendingIntent) {
        try {
            if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, zeit, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, zeit, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, zeit, pi)
        }
    }

    private fun faelligIntent(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c, 1000, Intent(c, MedEmpfaenger::class.java).setAction(AKTION_FAELLIG),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun anfrageCode(medId: Long, geplant: Long) = ((medId xor geplant) and 0x7FFFFFF).toInt() + 2000

    private fun erinnernIntent(c: Context, medId: Long, geplant: Long, versuch: Int): PendingIntent =
        PendingIntent.getBroadcast(
            c, anfrageCode(medId, geplant),
            Intent(c, MedEmpfaenger::class.java).setAction(AKTION_ERINNERN)
                .putExtra(EXTRA_MED, medId).putExtra(EXTRA_GEPLANT, geplant).putExtra(EXTRA_VERSUCH, versuch),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    // ---------- Ereignisse ----------

    /** Geplante Uhrzeit erreicht: alle jetzt fälligen Einnahmen erinnern, dann die nächste planen. */
    fun faellig(c: Context) {
        val jetzt = System.currentTimeMillis()
        val e = Einstellungen.holen(c)
        for (m in e.medikamente.filter { it.aktiv && it.name.isNotBlank() }) {
            for (z in m.zeiten) {
                // Termin dieser Uhrzeit in den letzten 5 Minuten?
                val termin = naechsterTermin(m, z, jetzt - 5 * 60_000L) ?: continue
                if (termin <= jetzt + 30_000L) erinnern(c, m, termin, 0)
            }
        }
        planen(c)
    }

    /** Erinnerung zeigen und das Nachhaken planen. */
    fun erinnern(c: Context, m: Medikament, geplant: Long, versuch: Int) {
        val e = Einstellungen.holen(c)
        val key = "${m.id}|$geplant"
        offenPrefs(c).edit().putInt(key, versuch).apply()
        Protokoll.schreiben(
            c,
            if (versuch == 0) T("💊 Zeit für {0} (geplant {1})", m.erinnerungsText, zeitText(geplant))
            else T("💊 Erinnerung ({0}.) an {1} (geplant {2})", versuch, m.erinnerungsText, zeitText(geplant)),
            Art.MEDIKAMENT
        )
        anzeigen(c, m, geplant)
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        stellen(am, System.currentTimeMillis() + e.medNachhakenMinuten * 60_000L, erinnernIntent(c, m.id, geplant, versuch + 1))
    }

    /** Dem Handy Bescheid geben (Erinnerung zeigen / entfernen) – an alle verbundenen Geräte. */
    private fun handyMelden(c: Context, pfad: String, text: String) {
        try {
            val app = c.applicationContext
            Wearable.getNodeClient(app).connectedNodes.addOnSuccessListener { knoten ->
                for (k in knoten) Wearable.getMessageClient(app).sendMessage(k.id, pfad, text.toByteArray(Charsets.UTF_8))
            }
        } catch (ex: Exception) {
            Log.w("EpiEye", "Handy nicht erreichbar für Medikamenten-Erinnerung", ex)
        }
    }

    /** Verpasste Einnahme → SMS an den ersten Notfallkontakt; über das Handy (besserer Empfang), sonst von der Uhr. */
    private fun verpasstMelden(c: Context, m: Medikament, geplant: Long) {
        val e = Einstellungen.holen(c)
        val k = e.aktiveKontakte().firstOrNull() ?: run {
            Protokoll.schreiben(c, T("💊 Keine SMS „verpasst“ – kein Notfallkontakt eingetragen"), Art.MEDIKAMENT)
            return
        }
        // SMS in der Sprache des Kontakts
        val sp = k.smsSprache
        val wer = e.name.ifBlank { TIn(sp, "Die Person mit EpiEye") }
        val text = TIn(sp, "EpiEye: {0} hat die Einnahme von {1} (geplant {2}) nicht bestätigt. Bitte kurz nachfragen.",
            wer, m.name, zeitText(geplant))
        val app = c.applicationContext
        val daten = JSONObject().put("nummer", k.nummer).put("name", k.anzeige).put("text", text).toString()
        try {
            Wearable.getNodeClient(app).connectedNodes
                .addOnSuccessListener { knoten ->
                    if (knoten.isNotEmpty()) {
                        Wearable.getMessageClient(app).sendMessage(knoten.first().id, Pfade.MED_SMS, daten.toByteArray(Charsets.UTF_8))
                        Protokoll.schreiben(app, T("💊 SMS „verpasst“ an {0} (über das Handy)", k.anzeige), Art.MEDIKAMENT)
                    } else smsVonUhr(app, k, text)
                }
                .addOnFailureListener { smsVonUhr(app, k, text) }
        } catch (_: Exception) {
            smsVonUhr(app, k, text)
        }
    }

    @Suppress("DEPRECATION")
    private fun smsVonUhr(c: Context, k: Kontakt, text: String) {
        try {
            val sm = if (android.os.Build.VERSION.SDK_INT >= 31) c.getSystemService(android.telephony.SmsManager::class.java)
                     else android.telephony.SmsManager.getDefault()
            sm.sendMultipartTextMessage(k.nummer, null, sm.divideMessage(text), null, null)
            Protokoll.schreiben(c, T("💊 SMS „verpasst“ an {0} (von der Uhr)", k.anzeige), Art.MEDIKAMENT)
        } catch (ex: Exception) {
            Protokoll.schreiben(c, T("💊 SMS „verpasst“ an {0} fehlgeschlagen: {1}", k.anzeige, ex.message), Art.MEDIKAMENT)
        }
    }

    private fun handyErledigt(c: Context, medId: Long, geplant: Long) = handyMelden(c, Pfade.MED_ERLEDIGT, "$medId|$geplant")

    /** Erinnerung nach „Später“ oder Nachhaken. */
    fun erneut(c: Context, medId: Long, geplant: Long, versuch: Int) {
        val e = Einstellungen.holen(c)
        val key = "$medId|$geplant"
        if (!offenPrefs(c).contains(key)) return              // inzwischen genommen
        val m = e.medikamente.firstOrNull { it.id == medId } ?: run { offenPrefs(c).edit().remove(key).apply(); return }
        if (versuch > e.medNachhakenAnzahl) {
            offenPrefs(c).edit().remove(key).apply()
            benachrichtigungen(c).cancel(notifId(medId))
            Protokoll.schreiben(c, T("💊 {0} verpasst (geplant {1}) – nicht bestätigt", m.name, zeitText(geplant)), Art.MEDIKAMENT)
            handyErledigt(c, medId, geplant)
            if (e.medVerpasstSms) verpasstMelden(c, m, geplant)
            return
        }
        erinnern(c, m, geplant, versuch)
    }

    fun genommen(c: Context, medId: Long, geplant: Long) {
        val key = "$medId|$geplant"
        val warOffen = offenPrefs(c).contains(key)
        offenPrefs(c).edit().remove(key).apply()
        c.getSystemService(AlarmManager::class.java)?.cancel(erinnernIntent(c, medId, geplant, 0))
        benachrichtigungen(c).cancel(notifId(medId))
        handyErledigt(c, medId, geplant)
        if (!warOffen) return
        val name = Einstellungen.holen(c).medikamente.firstOrNull { it.id == medId }?.name ?: T("Medikament")
        val spaet = (System.currentTimeMillis() - geplant) / 60_000L
        Protokoll.schreiben(
            c, if (spaet >= 5) T("💊 {0} genommen ✓ (geplant {1}, {2} min später)", name, zeitText(geplant), spaet)
               else T("💊 {0} genommen ✓ (geplant {1})", name, zeitText(geplant)),
            Art.MEDIKAMENT
        )
    }

    fun spaeter(c: Context, medId: Long, geplant: Long) {
        val e = Einstellungen.holen(c)
        val key = "$medId|$geplant"
        if (!offenPrefs(c).contains(key)) return
        val versuch = offenPrefs(c).getInt(key, 0)
        benachrichtigungen(c).cancel(notifId(medId))
        handyErledigt(c, medId, geplant)
        val name = e.medikamente.firstOrNull { it.id == medId }?.name ?: T("Medikament")
        Protokoll.schreiben(c, T("💊 {0} – später (in {1} min)", name, e.medSpaeterMinuten), Art.MEDIKAMENT)
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        // „Später“ zählt nicht als Nachhaken-Versuch
        stellen(am, System.currentTimeMillis() + e.medSpaeterMinuten * 60_000L, erinnernIntent(c, medId, geplant, versuch))
    }

    // ---------- Anzeige ----------

    private fun notifId(medId: Long) = (medId and 0xFFFFFF).toInt() + 100

    private fun benachrichtigungen(c: Context) = c.getSystemService(NotificationManager::class.java)

    private fun anzeigen(c: Context, m: Medikament, geplant: Long) {
        val nm = benachrichtigungen(c)
        nm.createNotificationChannel(
            NotificationChannel(KANAL, T("Medikamente"), NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 500, 300, 500, 300, 500)
            }
        )
        fun aktion(aktion: String, code: Int) = PendingIntent.getBroadcast(
            c, anfrageCode(m.id, geplant) + code,
            Intent(c, MedEmpfaenger::class.java).setAction(aktion)
                .putExtra(EXTRA_MED, m.id).putExtra(EXTRA_GEPLANT, geplant),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val oeffnen = PendingIntent.getActivity(
            c, 999,
            Intent(c, MainActivity::class.java).putExtra(EXTRA_MED_OEFFNEN, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(c, KANAL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("💊 ${m.name}")
            .setContentText(listOf(m.hinweisLang(), m.notiz, zeitText(geplant))
                .filter { it.isNotBlank() }.joinToString(" · "))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(oeffnen)
            .setFullScreenIntent(oeffnen, true)     // Erinnerungs-Bildschirm direkt öffnen
            .setAutoCancel(false)
            .addAction(Notification.Action.Builder(null, T("Genommen ✓"), aktion(AKTION_GENOMMEN, 1)).build())
            .addAction(Notification.Action.Builder(null, T("Später"), aktion(AKTION_SPAETER, 2)).build())
            .build()
        nm.notify(notifId(m.id), n)
        bildschirmWecken(c)
        vibrieren(c)
        Klang.spielen(c, Einstellungen.holen(c).medKlang, 1500)
        // Erinnerungs-Bildschirm öffnen (falls die Vollbild-Benachrichtigung das nicht schon tut)
        try {
            c.startActivity(
                Intent(c, MainActivity::class.java).putExtra(EXTRA_MED_OEFFNEN, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        } catch (ex: Exception) {
            Log.w("EpiEye", "Erinnerungs-Bildschirm nicht direkt geöffnet", ex)
        }
        // Auch am Handy anzeigen
        handyMelden(
            c, Pfade.MED_ERINNERUNG,
            JSONObject().put("id", m.id).put("geplant", geplant).put("name", m.name)
                .put("text", listOf(m.hinweisLang(), m.notiz, zeitText(geplant))
                    .filter { it.isNotBlank() }.joinToString(" · "))
                .toString()
        )
    }

    /** Display einschalten – wie beim Alarm, auch wenn es aus ist. */
    @Suppress("DEPRECATION")
    private fun bildschirmWecken(c: Context) {
        try {
            (c.getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "EpiEye:Medikament"
            ).acquire(10_000L)
        } catch (ex: Exception) {
            Log.w("EpiEye", "Display konnte nicht eingeschaltet werden", ex)
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrieren(c: Context) {
        (c.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
            ?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 300, 500, 300, 500), -1))
    }

    fun zeitText(ms: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = ms }
        return String.format(Locale.GERMANY, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    }
}

/** Empfängt die geplanten Erinnerungen und die Knöpfe „Genommen“ / „Später“ – auch bei geschlossener App. */
class MedEmpfaenger : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Einstellungen.holen(context)   // App-Sprache für Texte
        val medId = intent.getLongExtra(MedPlaner.EXTRA_MED, -1)
        val geplant = intent.getLongExtra(MedPlaner.EXTRA_GEPLANT, 0)
        when (intent.action) {
            MedPlaner.AKTION_FAELLIG -> MedPlaner.faellig(context)
            MedPlaner.AKTION_ERINNERN -> MedPlaner.erneut(context, medId, geplant, intent.getIntExtra(MedPlaner.EXTRA_VERSUCH, 1))
            MedPlaner.AKTION_GENOMMEN -> MedPlaner.genommen(context, medId, geplant)
            MedPlaner.AKTION_SPAETER -> MedPlaner.spaeter(context, medId, geplant)
        }
    }
}
