package com.example.epiwatch.presentation

import android.os.SystemClock
import org.json.JSONObject
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Sturzerkennung in drei Phasen:
 *
 *  1. AUFPRALL   – kurze, sehr starke Beschleunigung über der Grenze (in g)
 *  2. ABKLINGEN  – 2 s warten, bis das Aufkommen vorbei ist
 *  3. RUHE       – dann muss der Arm „Ruhe danach“ Sekunden lang still liegen
 *                  und anders ausgerichtet sein als vor dem Sturz (Lageänderung ≥ 30°)
 *
 * Messwerte: LINEARE Beschleunigung (ohne Schwerkraft) für Aufprall und Ruhe – derselbe Sensor wie die
 * Anfallserkennung, der auch bei dunklem Display sofort liefert. Die Lage kommt vom Schwerkraft-Sensor.
 *
 * Ein Schlag gegen den Arm erreicht die Grenze zwar oft auch, wird aber durch Phase 3 herausgefiltert
 * (danach liegt der Arm nicht still in neuer Lage). Die Grenze muss also nur sicher UNTER dem Sturz liegen.
 *
 * Diagnose: Schon ab der halben Grenze wird mitgeprüft. Sieht etwas wie ein Sturz aus, war der Aufprall
 * aber zu schwach, steht das im Protokoll („unter der Grenze“) – so sehen wir übersehene Stürze.
 */
class SturzErkennung(
    private val einstellungen: Einstellungen,
    /** Diagnose fürs Protokoll: Aufprall war da, aber (noch) kein Sturz – mit Grund. */
    private val verworfen: (String) -> Unit = {},
    private val sturzGefunden: (JSONObject) -> Unit
) {
    companion object {
        const val G = 9.81f
        private const val ABKLINGEN_NS = 2_000_000_000L
        private const val SEKUNDE_NS = 1_000_000_000L
        private const val RUHE_MITTEL_G = 0.12       // Arm still: kaum Bewegung (lineare Beschl. nahe 0) …
        private const val RUHE_STREUUNG_G = 0.08     // … und gleichmäßig
        private const val MIN_WINKEL = 30.0          // Lageänderung in Grad
        private const val PRUEF_ANTEIL = 0.5f        // ab halber Grenze mitprüfen (nur für die Diagnose)
    }

    private enum class Phase { WACH, ABKLINGEN, RUHE }

    private var phase = Phase.WACH

    // Lage = Richtung der Schwerkraft am Handgelenk (vom Schwerkraft-Sensor)
    private val lage = FloatArray(3)
    private var lageGueltig = false
    private var lageVor0: FloatArray? = null       // Lage vor ~1 s
    private var lageVor1: FloatArray? = null       // Lage vor ~2 s (vor dem Fallen)
    private var lageTaktNs = 0L

    private var vorher: FloatArray? = null
    private var aufprallG = 0f
    private var grenzeG = 0f
    private var aufprallNs = 0L

    // Ruhe-Statistik je Sekunde
    private var sekundeStartNs = 0L
    private var summe = 0.0
    private var summeQ = 0.0
    private var anzahl = 0
    private var ruheSekunden = 0

    /** Letzter Aufprall ab der Grenze (Messzeit ns, 0 = keiner) – für „Sturz, danach Anfall“. */
    var letzterAufprallNs = 0L
        private set
    var letzterAufprallG = 0f
        private set

    /** Läuft gerade eine Sturz-Prüfung (Aufprall gesehen, Ruhe wird geprüft)? */
    val beschaeftigt: Boolean get() = phase != Phase.WACH

    fun zuruecksetzen() {
        phase = Phase.WACH
    }

    /** Schwerkraft-Sensor: aktuelle Lage. */
    fun schwerkraft(zeitNs: Long, x: Float, y: Float, z: Float) {
        lage[0] = x; lage[1] = y; lage[2] = z
        if (!lageGueltig) { lageGueltig = true; lageTaktNs = zeitNs; return }
        // Jede Sekunde ein Schnappschuss, damit die Lage VOR dem Fallen erhalten bleibt
        if (phase == Phase.WACH && zeitNs - lageTaktNs >= SEKUNDE_NS) {
            lageVor1 = lageVor0
            lageVor0 = lage.copyOf()
            lageTaktNs = zeitNs
        }
    }

    /** Lineare Beschleunigung (ohne Schwerkraft). */
    fun messung(zeitNs: Long, x: Float, y: Float, z: Float) {
        val g = sqrt(x * x + y * y + z * z) / G

        when (phase) {
            Phase.WACH -> {
                val grenze = einstellungen.sturzSchwelleG()
                if (g >= grenze * PRUEF_ANTEIL) {
                    phase = Phase.ABKLINGEN
                    aufprallG = g
                    grenzeG = grenze
                    aufprallNs = zeitNs
                    vorher = if (lageGueltig) (lageVor1 ?: lageVor0) else null
                }
            }

            Phase.ABKLINGEN -> {
                if (g > aufprallG) aufprallG = g          // Spitze des Aufpralls festhalten
                if (zeitNs - aufprallNs >= ABKLINGEN_NS) {
                    if (aufprallG >= grenzeG) { letzterAufprallNs = aufprallNs; letzterAufprallG = aufprallG }
                    phase = Phase.RUHE
                    ruheSekunden = 0
                    sekundeNeu(zeitNs)
                }
            }

            Phase.RUHE -> {
                summe += g; summeQ += g * g; anzahl++
                if (zeitNs - sekundeStartNs < SEKUNDE_NS) return

                val mittel = summe / anzahl
                val streuung = sqrt((summeQ / anzahl - mittel * mittel).coerceAtLeast(0.0))
                if (mittel > RUHE_MITTEL_G || streuung > RUHE_STREUUNG_G) {
                    // Arm bewegt sich → kein Sturz (oder wieder aufgestanden)
                    phase = Phase.WACH
                    // Nur melden, wenn der Arm schon kurz still lag – sofortige Bewegung (Schütteln, Klatschen) ist offensichtlich kein Sturz
                    if (aufprallG >= grenzeG && ruheSekunden >= 2) {
                        verworfen(T("Sturz-Prüfung: Aufprall {0} g – Arm bewegte sich nach {1} s Ruhe (verworfen)",
                            "%.1f".format(aufprallG), ruheSekunden))
                    }
                    return
                }
                ruheSekunden++
                sekundeNeu(zeitNs)

                if (ruheSekunden >= einstellungen.sturzRuheSekunden) {
                    phase = Phase.WACH
                    val winkel = vorher?.let { winkel(it, lage) }
                    when {
                        winkel != null && winkel < MIN_WINKEL -> {
                            if (aufprallG >= grenzeG) {
                                verworfen(T("Sturz-Prüfung: Aufprall {0} g, {1} s ruhig – Lage nur {2}° verändert (verworfen)",
                                    "%.1f".format(aufprallG), ruheSekunden, "%.0f".format(winkel)))
                            }
                        }
                        aufprallG < grenzeG -> {
                            // Sah aus wie ein Sturz, aber der Aufprall war zu schwach → übersehen?
                            verworfen(T("Sturz-Prüfung: sah aus wie ein Sturz, aber Aufprall {0} g unter der Grenze {1} g (nicht ausgelöst)",
                                "%.1f".format(aufprallG), "%.1f".format(grenzeG)))
                        }
                        else -> {
                            // Wie spät wird ausgewertet? (Zeigt, ob die Uhr Messwerte zurückhält)
                            val verzoegerung = (SystemClock.elapsedRealtimeNanos() - zeitNs) / 1e9
                            sturzGefunden(
                                JSONObject()
                                    .put("verzoegerung", verzoegerung)
                                    .put("aufprall", aufprallG.toDouble())
                                    .put("grenzeG", grenzeG.toDouble())
                                    .put("winkel", winkel ?: -1.0)
                                    .put("ruhe", ruheSekunden)
                                    .put("stufe", einstellungen.sturzStufeName())
                                    .put("kalibriert", einstellungen.sturzKalibriert)
                                    .put("alltagG", einstellungen.sturzAlltagG.toDouble())
                                    .put("fallG", einstellungen.sturzFallG.toDouble())
                                    .put("countdown", einstellungen.countdownSekunden)
                            )
                        }
                    }
                }
            }
        }
    }

    private fun sekundeNeu(zeitNs: Long) {
        sekundeStartNs = zeitNs
        summe = 0.0; summeQ = 0.0; anzahl = 0
    }

    private fun winkel(a: FloatArray, b: FloatArray): Double {
        val la = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
        val lb = sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2])
        if (la < 0.1f || lb < 0.1f) return 0.0
        val c = ((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) / (la * lb)).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(c.toDouble()))
    }
}
