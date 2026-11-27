package com.example.epiwatch.mobile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.content.Context
import java.util.Locale

/**
 * Unterstützte Sprachen. Nicht unterstützte Systemsprache → Englisch.
 * @param anzeige Name der Sprache in der Sprache selbst (für die Auswahl)
 */
enum class Sprache(val code: String, val anzeige: String, val rtl: Boolean = false) {
    DE("de", "Deutsch"),
    EN("en", "English"),
    TR("tr", "Türkçe"),
    ES("es", "Español"),
    IT("it", "Italiano"),
    FR("fr", "Français"),
    SK("sk", "Slovenčina"),
    AR("ar", "العربية", rtl = true);

    val locale: Locale get() = Locale.forLanguageTag(code)

    companion object {
        fun von(code: String?): Sprache? = entries.firstOrNull { it.code == code }

        /** Sprache des Geräts – falls nicht unterstützt: Englisch. */
        fun system(): Sprache = von(Locale.getDefault().language) ?: EN
    }
}

/**
 * Aktuelle App-Sprache. Wird aus den Einstellungen gesetzt ("" = wie System).
 * Als Compose-State: Ändert sich die Sprache, zeichnet sich die Oberfläche sofort neu.
 */
object I18n {
    /** Gewählte Sprache: "" = wie System, sonst z. B. "tr". Compose-State → Oberfläche zeichnet sich neu. */
    private var gewaehlt by mutableStateOf("")

    /** Sprach-Einstellung ("" = Systemsprache). */
    val code: String get() = gewaehlt

    /**
     * Aktuelle App-Sprache. Bei „Wie System“ wird die Systemsprache JEDES MAL neu gelesen –
     * der Prozess läuft wegen der Überwachung dauerhaft weiter und bekäme einen Wechsel sonst nicht mit.
     */
    val aktuell: Sprache get() = Sprache.von(gewaehlt) ?: Sprache.system()

    /** @param code "" = Systemsprache, sonst z. B. "tr" */
    fun setzen(code: String) {
        gewaehlt = code
    }

    /**
     * Die Sprache kommt von der Uhr. Damit auch Notruf und Erinnerungen im Hintergrund
     * (App geschlossen) in dieser Sprache melden, wird sie auf dem Handy gemerkt.
     */
    fun laden(c: Context) {
        setzen(c.applicationContext.getSharedPreferences("anzeige", Context.MODE_PRIVATE).getString("sprache", "") ?: "")
    }

    fun merken(c: Context, code: String) {
        c.applicationContext.getSharedPreferences("anzeige", Context.MODE_PRIVATE).edit().putString("sprache", code).apply()
        setzen(code)
    }
}

/**
 * Übersetzt einen Text in die App-Sprache.
 * Der deutsche Text ist der Schlüssel; Platzhalter {0}, {1} … werden durch [args] ersetzt
 * (Zahlen vorher selbst formatieren). Jede Sprache darf die Reihenfolge der Platzhalter ändern.
 */
fun T(text: String, vararg args: Any?): String = TIn(I18n.aktuell, text, *args)

/** Übersetzt in eine bestimmte Sprache (z. B. die SMS-Sprache eines Kontakts). */
fun TIn(sprache: Sprache, text: String, vararg args: Any?): String {
    val vorlage = if (sprache == Sprache.DE) text
        else UEBERSETZUNGEN[sprache]?.get(text) ?: UEBERSETZUNGEN[Sprache.EN]?.get(text) ?: text
    var s = vorlage
    args.forEachIndexed { i, a -> s = s.replace("{$i}", a.toString()) }
    return s
}

/**
 * Markiert einen Text als „wird übersetzt“, ohne ihn jetzt zu übersetzen
 * (z. B. Listen, die erst beim Anzeigen mit T() übersetzt werden). Für das Prüfskript.
 */
fun N(text: String): String = text

/** Alle Übersetzungen, Schlüssel = deutscher Text. */
private val UEBERSETZUNGEN: Map<Sprache, Map<String, String>> by lazy {
    mapOf(
        Sprache.EN to UE_EN,
        Sprache.TR to UE_TR,
        Sprache.ES to UE_ES,
        Sprache.IT to UE_IT,
        Sprache.FR to UE_FR,
        Sprache.SK to UE_SK,
        Sprache.AR to UE_AR,
    )
}
