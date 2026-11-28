package com.example.epiwatch.presentation

import android.content.Context

/**
 * Sicherheitshinweis „kein Medizinprodukt“: erscheint nach jedem Neustart der App (bzw. der Uhr) einmal,
 * bevor das Menü erreichbar ist – nicht über Verdacht, Alarm, Ansprech-Test oder Kalibrierung.
 * Die Überwachung im Hintergrund wird dadurch nie aufgehalten (z. B. Start nach einem Neustart der Uhr).
 *
 * Gleiche Texte wie auf dem Handy (mobile/Sicherheit.kt). Wird der Hinweis inhaltlich geändert,
 * [VERSION] erhöhen – dann zeigt die „Über EpiEye“-Seite wieder „noch nicht bestätigt“.
 */
object Sicherheitshinweis {
    const val VERSION = 1

    /** Pro Prozess einmal: nach Neustart der App oder der Uhr wieder zeigen. */
    var gezeigt = false

    const val COPYRIGHT = "© 2026 Turgay Türk"
    const val LIZENZ_LINK = "gnu.org/licenses/gpl-3.0"

    /** Kurzfassung für die Uhr (deutsche Schlüssel für T()). */
    val KURZ = listOf(
        N("Kein Medizinprodukt. Kann Anfälle übersehen und Fehlalarme geben."),
        N("Ersetzt keine ärztliche Behandlung, keine Aufsicht und keinen Notruf."),
        N("Frag deine Neurologin oder deinen Neurologen, ob EpiEye für dich passt."),
    )

    /** Ausführlich (wie am Handy). */
    val PUNKTE = listOf(
        N("EpiEye ist ein privates, kostenloses Projekt und kein Medizinprodukt. Es ist nicht zertifiziert und nicht klinisch geprüft."),
        N("Die App kann Anfälle übersehen und Fehlalarme auslösen. Anfälle mit wenig Bewegung (z. B. Absencen) erkennt sie meist nicht."),
        N("Sie funktioniert nur, wenn die Uhr getragen wird, geladen ist und Handy oder Mobilfunk erreichbar sind."),
        N("Sie ersetzt nicht ärztliche Behandlung, Aufsicht durch andere Menschen oder den Notruf (in der EU 112)."),
        N("Ändere deine Medikamente oder Vorsichtsmaßnahmen nicht wegen dieser App."),
        N("Die Nutzung erfolgt auf eigene Verantwortung, ohne Gewährleistung (GNU GPL v3)."),
        N("Sprich mit deiner Neurologin oder deinem Neurologen über professionelle Überwachung und darüber, ob EpiEye für dich sinnvoll ist."),
    )

    /** Geräteverschlüsselter Speicher (über [Speicher]): auch vor der ersten PIN-Eingabe lesbar – sonst stürzt
     *  die App ab, wenn sich der Bildschirm nach einem Neustart bei einem Verdacht öffnet (und mit ihr die Überwachung). */
    private fun prefs(c: Context) = Speicher.prefs(c, "hinweis")

    fun bestaetigt(c: Context): Boolean = prefs(c).getInt("version", 0) >= VERSION
    fun bestaetigtAm(c: Context): Long = prefs(c).getLong("am", 0L)

    /** „Bei jedem Start erinnern“ (Standard an). Aus = nur, solange die aktuelle [VERSION] noch nicht bestätigt ist. */
    fun immerZeigen(c: Context): Boolean = prefs(c).getBoolean("immer", true)
    fun immerZeigenSetzen(c: Context, an: Boolean) { prefs(c).edit().putBoolean("immer", an).apply() }

    /** Muss der Hinweis jetzt (nach einem Start) noch erscheinen? */
    fun faellig(c: Context): Boolean = !gezeigt && (immerZeigen(c) || !bestaetigt(c))

    fun bestaetigen(c: Context) {
        gezeigt = true
        prefs(c).edit().putInt("version", VERSION).putLong("am", System.currentTimeMillis()).apply()
    }

    /** App-Version für Anzeige und Fehlerberichte, z. B. „0.9.0 (1)“. */
    fun version(c: Context): String = try {
        val i = c.packageManager.getPackageInfo(c.packageName, 0)
        "${i.versionName} (${i.longVersionCode})"
    } catch (_: Exception) { "?" }

    /** Version + wann diese Version installiert wurde – zeigt sofort, ob ein neuer Build drauf ist. */
    fun versionLang(c: Context): String = try {
        val i = c.packageManager.getPackageInfo(c.packageName, 0)
        version(c) + " · " + java.text.SimpleDateFormat("dd.MM. HH:mm", java.util.Locale.GERMANY).format(java.util.Date(i.lastUpdateTime))
    } catch (_: Exception) { version(c) }

    /** Gerät und Android-Version, z. B. „SM-L715F · Android 16“. */
    fun geraet(): String = "${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}"
}
