package com.example.epiwatch.presentation

import kotlin.math.sqrt

/*
 * Auswertung der Bewegungsdaten – wird von der Kalibrierung (Bildschirm)
 * und vom Überwachungsdienst (Hintergrund) gemeinsam benutzt.
 */

/**
 * Schritt-Filter: Bis zu diesem Rhythmus (Hz) kann eine Bewegung Gehen/Laufen sein (Armschwingen ~1–2 Hz,
 * Schrittfolge bis ~3 Hz). Schnelleres Zucken gilt nie als Gehen – auch wenn der Schrittzähler dabei „Schritte“ meldet.
 */
const val SCHRITT_HZ_MAX = 3.5f

/** Aus so vielen Sekunden vor dem Alarm werden die Merkmale eines Beispiels gebildet. */
const val MERKMAL_SEKUNDEN = 10

/** Ab diesem Vielfachen der Stärke-Grenze wird nie unterdrückt (Lernen), es gibt immer Alarm. */
const val NIE_UNTERDRUECKEN_FAKTOR = 2f

/** So viele Schritte in [SCHRITT_FENSTER_S] Sekunden = die Uhr ist gerade beim Gehen. */
const val SCHRITTE_MIN = 3
const val SCHRITT_FENSTER_S = 4

/** Die Achse, auf der sich am meisten bewegt hat. */
fun hauptAchse(x: List<Float>, y: List<Float>, z: List<Float>): List<Float> =
    listOf(x, y, z).maxBy { varianz(it) }

fun varianz(werte: List<Float>): Double {
    if (werte.isEmpty()) return 0.0
    val m = werte.average()
    return werte.sumOf { (it - m) * (it - m) } / werte.size
}

/**
 * Zählt, wie oft die Bewegung pro Sekunde hin und her geht.
 * Kleine Ausschläge (Rauschen) werden durch eine Schwelle ignoriert.
 */
fun rhythmusHz(werte: List<Float>, dauerSekunden: Float): Float {
    if (werte.isEmpty() || dauerSekunden <= 0f) return 0f
    val mittel = werte.average().toFloat()
    val schwelle = maxOf(0.3f, sqrt(varianz(werte)).toFloat() * 0.5f)

    var richtung = 0       // +1 = über Mittelwert, -1 = darunter
    var wechsel = 0
    for (wert in werte) {
        val abweichung = wert - mittel
        val neu = when {
            abweichung > schwelle -> 1
            abweichung < -schwelle -> -1
            else -> richtung
        }
        if (neu != 0 && richtung != 0 && neu != richtung) wechsel++
        richtung = neu
    }
    // Zwei Richtungswechsel = eine volle Hin-und-her-Bewegung
    return wechsel / 2f / dauerSekunden
}

/** Unter dieser Ø-Stärke gilt der Arm als still („Stille danach“; „Ruhig“ misst etwa 0,3–1). */
const val STILLE_GRENZE = 1.0f
/** Über dieser Ø-Stärke bewegt sich die Person wieder (normale Alltagsbewegung) → „Stille danach“ beenden. */
const val WIEDER_BEWEGT = 3.0f
/** So lange nach einem zurückgehaltenen Verdacht wird auf „Stille danach“ geachtet. */
const val STILLE_BEOBACHTEN_S = 60
/** Verlangsamung: Rhythmus fällt um mindestens so viel Hz pro Sekunde (Ausgleichsgerade) … */
const val VERLANGSAMUNG_HZ_PRO_S = -0.04f
/** … und insgesamt um mindestens so viel Hz (erstes gegen letztes Drittel). */
const val VERLANGSAMUNG_HZ = 0.5f
/** Plötzlicher Beginn: Ø-Stärke der 10 s davor unter diesem Anteil der Grenze. */
const val PLOETZLICH_ANTEIL = 0.3f

/** „Liegt still wie auf dem Tisch“: Ø-Stärke darunter … */
const val TISCH_STILL = 0.5f
/** … so viele Messsekunden am Stück → Hautkontakt per Puls prüfen. */
const val TISCH_SEKUNDEN = 120
/** So lange wird beim Prüfen auf einen gültigen Pulswert gewartet (der optische Sensor braucht einige Sekunden). */
const val HAUT_PRUEFEN_S = 20
/** Nach einer Prüfung mit Puls frühestens nach so vielen Minuten Stille erneut prüfen. */
const val HAUT_ABSTAND_MIN = 10
