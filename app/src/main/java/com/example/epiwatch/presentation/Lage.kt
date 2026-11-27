package com.example.epiwatch.presentation

import android.os.SystemClock
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Trennt Schwerkraft und Bewegung – aus dem echten Beschleunigungssensor und dem Gyroskop (Drehsensor).
 *
 * Warum selbst rechnen: Der fertige Sensor „Linear Acceleration“ wird von der CPU berechnet und hat keinen Puffer –
 * schläft die Uhr, gehen seine Werte verloren. Beschleunigungssensor und Gyroskop sitzen im selben Chip mit Puffer (FIFO).
 * Damit Uhr wach, Uhr schlafend und Kalibrierung **gleich** messen, rechnen alle drei mit dieser Klasse.
 *
 * Wie: Die Schwerkraft-Richtung wird mit dem Gyroskop mitgedreht (Armschwingen beim Gehen, Drehen beim Tanzen
 * verfälscht sie so nicht) und langsam an den Beschleunigungssensor angeglichen (gleicht Drift aus).
 * Ohne Gyroskop: nur Tiefpass (0,5 s) – dann kann Drehen als Bewegung erscheinen.
 *
 * Die Werte beider Sensoren kommen gebündelt und nicht unbedingt der Reihe nach → sie werden nach Zeitstempel
 * zusammengeführt. Für jeden Beschleunigungswert wird [ausgabe] aufgerufen: Zeit, Bewegung (x, y, z), Schwerkraft (x, y, z).
 */
class LageRechner(
    private val mitGyro: Boolean,
    private val ausgabe: (ts: Long, lx: Float, ly: Float, lz: Float, gx: Float, gy: Float, gz: Float) -> Unit
) {
    private class Wert(val ts: Long, val x: Float, val y: Float, val z: Float)

    private val beschl = ArrayDeque<Wert>()
    private val dreh = ArrayDeque<Wert>()
    /** Seit wann (Uhrzeit) auf Gyroskop-Werte gewartet wird – kommt 2 s lang keiner, wird ohne gerechnet. */
    private var wartenSeitMs = 0L

    private val g = FloatArray(3)
    private var gGueltig = false
    private var tZuletzt = 0L
    private var tBeschl = 0L
    /** Neuester Zeitstempel vom Gyroskop – bis dahin ist die Drehung bekannt. */
    private var letzteDrehTs = 0L
    private var wx = 0f; private var wy = 0f; private var wz = 0f

    fun zuruecksetzen() {
        beschl.clear(); dreh.clear()
        gGueltig = false; tZuletzt = 0L; tBeschl = 0L; letzteDrehTs = 0L
        wx = 0f; wy = 0f; wz = 0f
        wartenSeitMs = 0L
    }

    fun beschleunigung(ts: Long, x: Float, y: Float, z: Float) {
        beschl.addLast(Wert(ts, x, y, z))
        nachholen()
    }

    fun drehung(ts: Long, x: Float, y: Float, z: Float) {
        dreh.addLast(Wert(ts, x, y, z))
        if (ts > letzteDrehTs) letzteDrehTs = ts
        wartenSeitMs = 0L
        nachholen()
    }

    /** Alles abarbeiten, was zeitlich schon abgedeckt ist (auch regelmäßig von außen aufrufen). */
    fun nachholen() {
        while (beschl.isNotEmpty()) {
            val a = beschl.first()
            val d = dreh.firstOrNull()
            if (d != null && d.ts <= a.ts) {
                dreh.removeFirst()
                drehen(d)
                continue
            }
            // Gyroskop deckt diesen Zeitpunkt noch nicht ab → warten (solange es aktiv liefert)
            if (mitGyro && letzteDrehTs < a.ts) {
                val jetzt = SystemClock.elapsedRealtime()
                if (wartenSeitMs == 0L) wartenSeitMs = jetzt
                if (jetzt - wartenSeitMs < 2_000L) break
            }
            beschl.removeFirst()
            verarbeiten(a)
        }
        // Gyroskop-Werte ohne passende Beschleunigung nicht endlos sammeln
        while (dreh.size > 4000) drehen(dreh.removeFirst())
    }

    private fun schritt(ts: Long): Float {
        val dt = if (tZuletzt == 0L) 0f else ((ts - tZuletzt) / 1e9f).coerceIn(0f, 0.5f)
        tZuletzt = maxOf(tZuletzt, ts)
        return dt
    }

    /** Schwerkraft mit der Drehung der Uhr mitdrehen: dg/dt = −ω × g (beides in Uhr-Koordinaten). */
    private fun drehen(d: Wert) {
        if (gGueltig) {
            val dt = schritt(d.ts)
            // Mittel aus alter und neuer Drehrate – genauer bei schnellem Drehen (Armschwingen)
            mitdrehen(dt, (wx + d.x) / 2f, (wy + d.y) / 2f, (wz + d.z) / 2f)
        }
        wx = d.x; wy = d.y; wz = d.z
    }

    /**
     * Schwerkraft um den Winkel |ω|·dt zurückdrehen (die Uhr dreht sich, die Schwerkraft bleibt in der Welt stehen).
     * Genaue Drehung (Rodrigues) statt kleiner Schritte – sonst bleibt beim Armschwingen ein Fehler als „Bewegung“ übrig.
     */
    private fun mitdrehen(dt: Float, ox: Float, oy: Float, oz: Float) {
        if (dt <= 0f) return
        val n = sqrt(ox * ox + oy * oy + oz * oz)
        val winkel = n * dt
        if (winkel < 1e-6f) return
        val kx = ox / n; val ky = oy / n; val kz = oz / n
        val c = cos(-winkel); val s = sin(-winkel)
        val skalar = kx * g[0] + ky * g[1] + kz * g[2]
        val rx = ky * g[2] - kz * g[1]
        val ry = kz * g[0] - kx * g[2]
        val rz = kx * g[1] - ky * g[0]
        val nx = g[0] * c + rx * s + kx * skalar * (1 - c)
        val ny = g[1] * c + ry * s + ky * skalar * (1 - c)
        val nz = g[2] * c + rz * s + kz * skalar * (1 - c)
        g[0] = nx; g[1] = ny; g[2] = nz
    }

    private fun verarbeiten(a: Wert) {
        if (!gGueltig) {
            g[0] = a.x; g[1] = a.y; g[2] = a.z
            gGueltig = true
            tZuletzt = a.ts
        } else {
            val dt = schritt(a.ts)
            if (mitGyro) {
                // seit dem letzten Gyroskop-Wert weiterdrehen – Drehrate zum nächsten Gyroskop-Wert hin interpoliert
                val n = dreh.firstOrNull()
                if (n != null && n.ts > tZuletzt) {
                    val f = (dt * 1e9f / (n.ts - (a.ts - (dt * 1e9f).toLong()))).coerceIn(0f, 1f)
                    val ix = wx + (n.x - wx) * f; val iy = wy + (n.y - wy) * f; val iz = wz + (n.z - wz) * f
                    mitdrehen(dt, (wx + ix) / 2f, (wy + iy) / 2f, (wz + iz) / 2f)
                    wx = ix; wy = iy; wz = iz
                } else {
                    mitdrehen(dt, wx, wy, wz)
                }
            }
            // langsam an die gemessene Beschleunigung angleichen (mit Gyroskop 1 s, ohne 0,5 s)
            val tau = if (mitGyro) 1.0f else 0.5f
            val dtA = if (tBeschl == 0L) 0f else ((a.ts - tBeschl) / 1e9f).coerceIn(0f, 0.5f)
            val k = if (dtA <= 0f) 0f else dtA / (tau + dtA)
            g[0] += (a.x - g[0]) * k
            g[1] += (a.y - g[1]) * k
            g[2] += (a.z - g[2]) * k
        }
        tBeschl = a.ts
        ausgabe(a.ts, a.x - g[0], a.y - g[1], a.z - g[2], g[0], g[1], g[2])
    }
}
