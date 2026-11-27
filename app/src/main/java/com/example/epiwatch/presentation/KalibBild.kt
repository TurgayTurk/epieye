package com.example.epiwatch.presentation

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Animierte Anleitungs-Bilder für die Kalibrierung – im Stil der Samsung-Mess-Anleitungen:
 * flache Grautöne mit Dreiecks-Facetten, keine Konturen, Uhr schwarz mit weißem Ring,
 * blaue Dreiecke für Bewegung und Aufprall. Formen sind SVG-Pfade (Welt 200 × 140).
 * Bewegungen mit Ausholen, Beschleunigen und Nachfedern, damit sie natürlich wirken.
 *
 * Gleiche Geometrie wie docs/animationen/Kalibrier-Animationen_Vorschau.html –
 * erst dort ändern und ansehen, dann hierher übertragen.
 */
enum class Bild(val dauerMs: Int) {
    RUHIG(3000), GEHEN(1150), ZAEHNE(520), ZITTERN(1600), KLATSCHEN(900), TISCH(3000),
    /** Zwei Stürze nacheinander: erst seitlich (von vorn gesehen), dann nach hinten auf den Rücken (von der Seite). */
    STURZ(7200),
    /** Anfall nachstellen: im Sitzen (fokal, starrer Blick, Finger nesteln) bzw. im Liegen (Arme und Beine zucken). */
    SITZEN(2400), LIEGEN(2000)
}

private object Fa {
    val arm = Color(0xFF8E8E8E)
    val armHell = Color(0xFFA2A2A2)
    val armDunkel = Color(0xFF777777)
    val armMitte = Color(0xFF868686)
    val fern = Color(0xFF646464)            // Arm/Bein auf der abgewandten Seite
    val fernDunkel = Color(0xFF585858)
    val hand = Color(0xFFBEBEBE)
    val handHell = Color(0xFFCFCFCF)
    val handDunkel = Color(0xFFA3A3A3)
    val handFern = Color(0xFF8F8F8F)
    val falte = Color(0xFF8A8A8A)           // Falten zwischen den Fingern
    val schatten = Color(0xFF989898)        // Schatten unter dem Daumen
    val band = Color(0xFF2E2E2E)
    val gehaeuse = Color(0xFF050505)
    val blau = Color(0xFF2F6FDB)
    val tisch = Color(0xFF2B2B2B)
    val tischHell = Color(0xFF3A3A3A)
    val moebel = Color(0xFF232323)
    val haare = Color(0xFF5B5B5B)
    val haareDunkel = Color(0xFF4A4A4A)
    val haareHell = Color(0xFF686868)
    val buerste = Color(0xFFE6E6E6)
    val auge = Color(0xFF3C3C3C)
}

/** Ein Teil = Liste aus (SVG-Pfad, Farbe), wird der Reihe nach gemalt. */
private typealias Teil = List<Pair<String, Color>>

private val PI_F = PI.toFloat()
private val TAU = 2 * PI_F
private fun rad(g: Float) = g * PI_F / 180f

/** Zahl für einen SVG-Pfad – immer mit Punkt als Dezimaltrenner (Locale.US). */
private fun z(v: Float) = String.format(Locale.US, "%.2f", v)

/** Punkt (u, v) im gedrehten und verschobenen System als "x,y". */
private fun pkt(x: Float, y: Float, w: Float): (Float, Float) -> String {
    val c = cos(rad(w))
    val s = sin(rad(w))
    return { u, v -> "${z(x + u * c - v * s)},${z(y + u * s + v * c)}" }
}

/** Kapsel (Glied mit runden Enden): von (x, y) in Richtung w, Länge l, Radius r0 → r1. */
private fun kapsel(x: Float, y: Float, l: Float, r0: Float, r1: Float, w: Float = 0f): String {
    val p = pkt(x, y, w)
    return "M${p(0f, -r0)} L${p(l, -r1)} A${z(r1)},${z(r1)} 0 0 1 ${p(l, r1)} L${p(0f, r0)} A${z(r0)},${z(r0)} 0 0 1 ${p(0f, -r0)} Z"
}

/** Ein Glied einer Kette: Länge, Radius am Anfang, Radius am Ende, Knick in Grad. */
private fun gl(l: Float, r0: Float, r1: Float, knick: Float) = floatArrayOf(l, r0, r1, knick)

/** Kette aus Kapseln (Finger mit Gelenken) als ein Pfad. */
private fun kette(x0: Float, y0: Float, w0: Float, vararg glieder: FloatArray): String {
    var x = x0
    var y = y0
    var w = w0
    val d = StringBuilder()
    for (g in glieder) {
        w += g[3]
        d.append(kapsel(x, y, g[0], g[1], g[2], w))
        x += cos(rad(w)) * g[0]
        y += sin(rad(w)) * g[0]
    }
    return d.toString()
}

/** Schatten-Facette an der Unterseite (+v) eines Kapsel-Glieds. */
private fun facU(x: Float, y: Float, l: Float, r0: Float, r1: Float, w: Float = 0f): String {
    val p = pkt(x, y, w)
    return "M${p(l * 0.12f, r0 * 0.96f)} L${p(l, r1)} L${p(l * 0.62f, -r1 * 0.15f)} Z"
}

/** Licht-Facette an der Oberseite (−v) eines Kapsel-Glieds. */
private fun facO(x: Float, y: Float, l: Float, r0: Float, r1: Float, w: Float = 0f): String {
    val p = pkt(x, y, w)
    return "M${p(0f, -r0)} L${p(l, -r1)} L${p(l * 0.42f, r0 * 0.12f)} Z"
}

/** Glied für Figuren: Kapsel + Licht- und Schatten-Facette. Ursprung = Gelenk, zeigt nach +x. */
private fun glied(l: Float, r0: Float, r1: Float, farbe: Color, hell: Color?, dunkel: Color?): Teil {
    val t = ArrayList<Pair<String, Color>>()
    t.add(kapsel(0f, 0f, l, r0, r1) to farbe)
    if (hell != null) t.add(facO(0f, 0f, l, r0, r1) to hell)
    if (dunkel != null) t.add(facU(0f, 0f, l, r0, r1) to dunkel)
    return t
}

// ---------- Große Teile (Nahaufnahme). Lokal: Handgelenk = (0,0), Unterarm nach −x, Finger nach +x ----------

private object Teile {
    private val unterarme = HashMap<Int, Teil>()

    /** Unterarm: Ellbogen bei x = −L, wird zum Handgelenk schmaler; Facetten für Licht und Schatten. */
    fun unterarm(lInt: Int): Teil = unterarme.getOrPut(lInt) {
        val l = lInt.toFloat()
        listOf(
            ("M0,-10.2 C${z(-l * 0.3f)},-11.6 ${z(-l * 0.62f)},-15.8 ${z(-l)},-15.4 C${z(-l - 9)},-14.8 ${z(-l - 9)},14.8 ${z(-l)},15.4 " +
                "C${z(-l * 0.7f)},15.8 ${z(-l * 0.32f)},12.4 0,10.2 Z") to Fa.arm,
            "M0,-10.2 L${z(-l * 0.58f)},-14.6 L${z(-l * 0.3f)},1 Z" to Fa.armHell,
            "M0,10.2 L${z(-l * 0.24f)},2 L${z(-l * 0.78f)},6 L${z(-l)},15.4 L${z(-l * 0.5f)},14.2 Z" to Fa.armDunkel,
            "M${z(-l * 0.58f)},-14.6 L${z(-l)},-15.4 L${z(-l * 0.78f)},6 L${z(-l * 0.3f)},1 Z" to Fa.armMitte
        )
    }

    /** Hand von oben (Handrücken), locker aufliegend: Finger leicht gespreizt, Daumen abgespreizt (Daumen = −y). */
    val handOben: Teil = run {
        val t = ArrayList<Pair<String, Color>>()
        // je Finger: x, y, Winkel, Länge Grundglied, Länge Endglied, Radius
        val fi = listOf(
            floatArrayOf(29.5f, -9.4f, -7f, 14f, 11.5f, 4.0f), floatArrayOf(32f, -2.6f, -2f, 15.5f, 13f, 4.1f),
            floatArrayOf(31f, 4.4f, 3f, 14.5f, 12f, 3.9f), floatArrayOf(27.5f, 10.6f, 10f, 11.5f, 9.5f, 3.4f)
        )
        // Handrücken mit Knöchel-Bogen
        t.add("M-1.5,-10.6 C4,-12 9,-13.6 14,-14.2 C20,-15 26,-14.6 30,-13 C33,-9 34.6,-4 34.4,1 C34.2,6 32,10.6 29,13.6 C23,15.4 15,15 8,13.6 C4,12.8 1,11.6 -1.5,10.6 Z" to Fa.hand)
        // Daumen: Ballen + zwei Glieder
        t.add(kette(5f, -8f, -44f, gl(15f, 6.6f, 5.2f, 0f), gl(11.5f, 4.8f, 4.3f, 16f)) to Fa.hand)
        t.add(facU(5f, -8f, 15f, 6.6f, 5.2f, -44f) to Fa.handDunkel)
        for (f in fi) t.add(kette(f[0], f[1], f[2], gl(f[3], f[5], f[5] * 0.94f, 0f), gl(f[4], f[5] * 0.94f, f[5] * 0.8f, 2.5f)) to Fa.hand)
        // Facetten: heller Handrücken zur Daumenseite, dunkle Kleinfinger-Seite, Schatten an den Fingern
        t.add("M-1.5,-10.6 C4,-12 9,-13.6 14,-14.2 L30,-13 L17,-2 Z" to Fa.handHell)
        t.add("M-1.5,10.6 C1,11.6 4,12.8 8,13.6 C15,15 23,15.4 29,13.6 L16,4 Z" to Fa.handDunkel)
        t.add("M30,-13 C33,-9 34.6,-4 34.4,1 L25,-3 Z" to Fa.handHell)
        for (f in fi) t.add(facU(f[0], f[1], f[3] + f[4], f[5], f[5] * 0.8f, f[2] + 1f) to Fa.handDunkel)
        t
    }

    /** Lockere Faust von der Seite (Daumenseite zum Betrachter): Handrücken oben (−y), Finger eingerollt. */
    val faust: Teil = listOf(
        "M-1,-10 C6,-12.6 15,-14 22.4,-13 C28.6,-12 32.6,-7.6 33,-1 C33.4,6 30,12.2 23.4,13.8 C16,15.2 7,13.4 -1,10.4 Z" to Fa.hand,
        "M-1,-10 C6,-12.6 15,-14 22.4,-13 L13,-4 Z" to Fa.handHell,                                   // Handrücken im Licht
        "M22.4,-13 C28.6,-12 32.6,-7.6 33,-1 L21,-3.4 Z" to Color(0xFFC8C8C8),                         // Knöchel
        "M33,-1 C33.4,6 30,12.2 23.4,13.8 L18.4,5 L21,-3.4 Z" to Color(0xFFB2B2B2),                    // eingerollte Finger
        "M-1,10.4 C7,13.4 16,15.2 23.4,13.8 L18.4,5 L8,3 Z" to Fa.handDunkel,                         // Handkante im Schatten
        "M33.2,2.4 L21.6,3.6 L33,4.4 Z" to Fa.arm,                                                    // Fingerfalten
        "M31.4,8.6 L20.4,7.4 L30.4,10.4 Z" to Fa.arm,
        // Daumen liegt quer über den Fingern, darunter sein Schatten
        kette(4f, -0.4f, 9f, gl(12.5f, 5.4f, 4.8f, 0f), gl(11f, 4.6f, 3.7f, 16f)) to Fa.schatten,
        kette(3.6f, -2.4f, 9f, gl(12.5f, 5.4f, 4.8f, 0f), gl(11f, 4.6f, 3.7f, 16f)) to Fa.handHell,
        facU(3.6f, -2.4f, 12.5f, 5.4f, 4.8f, 9f) to Fa.hand
    )

    /** Faust mit dem Handrücken zum Betrachter (Hammerschlag): Daumen oben (−y), Kleinfinger-Seite unten, Finger vorn gestapelt. */
    val faustRuecken: Teil = listOf(
        "M-1,-10 C6,-12 14,-13 21,-12.6 C27,-12.2 31.6,-9 32.4,-3 C33,3 32.6,8 30,11.6 C27.4,14.6 20,14.8 14,13.6 C8,12.8 3,11.6 -1,10.4 Z" to Fa.hand,
        "M-1,-10 C6,-12 14,-13 21,-12.6 L23,-2 L8,0 Z" to Fa.handHell,                                // Handrücken im Licht
        "M21,-12.6 C27,-12.2 31.6,-9 32.4,-3 C33,3 32.6,8 30,11.6 C27.4,14.6 22,14.8 20,14.4 L22,6 L23,-2 Z" to Color(0xFFB4B4B4),   // Fingerglieder vorn
        "M-1,10.4 C3,11.6 8,12.8 14,13.6 L20,14.4 L22,6 L8,4 Z" to Fa.handDunkel,                     // Handkante im Schatten
        "M32.9,-5.8 L23.2,-4.8 L32.8,-4 Z" to Fa.falte,
        "M33,1.2 L23,1.8 L32.9,3 Z" to Fa.falte,
        "M31.8,8 L22.4,7.6 L31,9.8 Z" to Fa.falte,
        kette(7.4f, -9.2f, -4f, gl(11f, 4.6f, 4.2f, 0f), gl(10f, 4.1f, 3.4f, 10f)) to Fa.schatten,    // Daumen liegt oben auf
        kette(7f, -10.6f, -4f, gl(11f, 4.6f, 4.2f, 0f), gl(10f, 4.1f, 3.4f, 10f)) to Fa.handHell
    )

    /** Flache Hand von der Seite, Handfläche unten (+y): Finger gestreckt, Daumen liegt seitlich an. */
    val handFlach: Teil = listOf(
        "M-1,-9.4 C6,-11.4 14,-12 21,-10.6 C28,-9 35,-7 41,-5.4 C45,-4.4 48.6,-3.4 50.6,-2 C52.6,-0.4 52,2.6 49.4,3 C43,4 35,5 27,6.6 C18,8.4 8,9.4 -1,9.4 Z" to Fa.hand,
        "M-1,-9.4 C6,-11.4 14,-12 21,-10.6 L41,-5.4 L17,-2.4 Z" to Fa.handHell,
        "M-1,9.4 C8,9.4 18,8.4 27,6.6 C35,5 43,4 49.4,3 L24,1.6 Z" to Fa.handDunkel,
        kette(5f, 5.4f, 8f, gl(12f, 4.6f, 4.0f, 0f), gl(10f, 3.9f, 3.1f, -9f)) to Fa.handDunkel,      // Daumen-Schatten
        kette(4.6f, 4.2f, 8f, gl(12f, 4.6f, 4.0f, 0f), gl(10f, 3.9f, 3.1f, -9f)) to Fa.hand,
        facO(4.6f, 4.2f, 12f, 4.6f, 4.0f, 8f) to Fa.handHell
    )

    /** Hand von der Kante (Klatschen): Handfläche = gerade Linie bei y = +9.2, Finger gestreckt, Daumen liegt vorn auf. */
    val handKante: Teil = listOf(
        "M-1,-9.6 C3,-10.6 7,-10.8 10,-10 C15,-9 20,-6.6 25,-4.4 C33,-1.6 42,0 49,1.2 C54.4,2.2 54.6,8.6 50,9 L-1,9.6 Z" to Fa.hand,
        "M10,-10 C15,-9 20,-6.6 25,-4.4 C33,-1.6 42,0 49,1.2 L28,2.6 Z" to Fa.handHell,               // Handrücken und Finger im Licht
        "M26,4.4 L52,6.6 L26,5.6 Z" to Fa.handDunkel,                                                 // Falte zwischen den Fingern
        "M-1,-9.6 C3,-10.6 7,-10.8 10,-10 L13,-1 Z" to Fa.handHell,
        "M-1,9.6 L50,9 L24,7 Z" to Fa.handDunkel,                                                     // Handfläche im Schatten
        kette(6.6f, 0.6f, 5f, gl(12f, 4.8f, 4.1f, 0f), gl(10f, 4.0f, 3.2f, 4f)) to Fa.handDunkel,     // Daumen-Schatten
        kette(6f, -0.8f, 5f, gl(12f, 4.8f, 4.1f, 0f), gl(10f, 4.0f, 3.2f, 4f)) to Fa.handHell
    )

    /**
     * Hand, die die Zahnbürste hält. Lokal: Bürste liegt auf der x-Achse (Kopf bei −x), Ursprung = Griffmitte.
     * Handrücken zum Betrachter, vier Finger greifen von oben um den Stiel, der Daumen liegt unter dem Stiel.
     */
    val griff: Teil = run {
        val t = ArrayList<Pair<String, Color>>()
        t.add("M-13,-9 C-11,-14.6 -3,-17.6 6,-17 C14,-16.4 21,-12 24.6,-5 C27.4,1 27.4,9 23.4,14 C18,18.4 8,16 3,11 L-13,5 Z" to Fa.hand)
        t.add("M6,-17 C14,-16.4 21,-12 24.6,-5 L10,-6 Z" to Fa.handHell)                               // Handrücken im Licht
        t.add("M24.6,-5 C27.4,1 27.4,9 23.4,14 C18,18.4 8,16 3,11 L12,2 Z" to Fa.handDunkel)           // Handballen im Schatten
        t.add(kette(14f, 9.6f, 184f, gl(13f, 5.2f, 4.6f, 0f), gl(11f, 4.4f, 3.6f, -10f)) to Fa.handDunkel)   // Daumen unter dem Stiel
        t.add(kette(14.4f, 8.4f, 184f, gl(13f, 5.2f, 4.6f, 0f), gl(11f, 4.4f, 3.6f, -10f)) to Fa.hand)
        // vier Finger: x, y, Winkel, Länge
        val fi = listOf(floatArrayOf(-9.6f, -11f, 100f, 13.5f), floatArrayOf(-3.2f, -12.6f, 96f, 15f), floatArrayOf(3.2f, -12.8f, 93f, 14.6f), floatArrayOf(9.4f, -11.4f, 90f, 12.6f))
        for (f in fi) {
            t.add(kapsel(f[0], f[1], f[3], 3.5f, 3.1f, f[2]) to Fa.handHell)
            t.add(facU(f[0], f[1], f[3], 3.5f, 3.1f, f[2]) to Fa.hand)
        }
        t
    }

    /** Zahnbürste, lokal wie bei „griff“: Kopf mit Borsten bei −x. */
    val buerste: Teil = listOf(
        "M-56,-2.4 C-58.4,-2.4 -58.4,2.4 -56,2.4 L26,3.2 C29.4,3.2 29.4,-3.2 26,-3.2 Z" to Fa.buerste,
        "M-57,-8.4 L-42,-8.4 L-42,-2.2 L-57,-2.2 Z" to Fa.blau,
        "M-56,-2.4 L26,-3.2 L26,0 L-56,0 Z" to Color(0xFFF4F4F4)
    )

    /** Kopf im Profil, groß (Zähneputzen). Welt-Koordinaten, Blick nach rechts. */
    val kopfGross: Teil = listOf(
        // Hals und Schulteransatz
        "M22,104 C24,118 22,132 12,150 L78,150 C72,138 68,126 68,112 Z" to Fa.handDunkel,
        // Gesicht
        ("M30,-10 L78,-10 C86,2 90,14 90,26 C90,31 88.6,34 89.4,37 C91.6,43.6 99,53 103,60 C104.6,63 102.6,65.4 99,65.6 L94.6,66 " +
            "C94,68 96,69.6 96.6,72 C97,74.4 95,75.4 93,76 C94,77.4 94.4,79 93.6,80.6 C95.6,82.4 96.4,85 95,87.4 C93.6,89.6 92.6,91 93.6,94 " +
            "C95,98.4 93.6,103.6 88,106.4 C82,109.4 74,109.4 68,112 C58,116 40,114 30,104 C18,92 14,60 18,30 Z") to Fa.hand,
        "M89.4,37 C91.6,43.6 99,53 103,60 C104.6,63 102.6,65.4 99,65.6 L94.6,66 L84,56 Z" to Fa.handHell,   // Nase
        "M78,-10 C86,2 90,14 90,26 L70,30 L62,6 Z" to Fa.handHell,                                         // Stirn
        "M93.6,94 C95,98.4 93.6,103.6 88,106.4 C82,109.4 74,109.4 68,112 C58,116 40,114 30,104 L58,84 L80,96 Z" to Fa.handDunkel,   // Kiefer
        "M58,84 L84,56 L94.6,66 C94,68 96,69.6 96.6,72 L80,96 Z" to Color(0xFFC6C6C6),                      // Wange
        // Auge, Braue, Ohr
        "M72,38.6 C75.4,35.4 80.6,35 84,37.4 C81,40.6 76,41.2 72,38.6 Z" to Fa.auge,
        "M68,30.6 L86,28 L87,31 L70,33.4 Z" to Fa.haare,
        "M34,44 C40,38 48,42 47,52 C46.4,60 42,68 37,67 C34,66.4 35.6,60 34.6,56 C33.6,52 31.6,48 34,44 Z" to Fa.handDunkel,
        "M37,48 C40.6,46 43.4,49 42.6,54 C42,58 40,61.4 38.6,61 Z" to Fa.hand,
        // Haare: Oberkopf, Hinterkopf, Schläfe
        ("M30,-10 L78,-10 C84,-1 87.6,8 89,17 C80,12 70,12 62,16 C56,19 54,28 53,37 C50,35 46,35.4 43,38 C39,34 33,35.4 31,42 " +
            "C29,50 31,58 33,64 C34,70 32,88 30,104 C18,92 8,60 12,30 C13,14 20,0 30,-10 Z") to Fa.haare,
        "M30,-10 L78,-10 C84,-1 87.6,8 89,17 C80,12 70,12 62,16 L44,6 Z" to Fa.haareHell,
        "M12,30 C8,60 18,92 30,104 C32,88 34,70 33,64 L22,50 Z" to Fa.haareDunkel
    )
}

// ---------- Figur von der Seite. Einheit: Körpergröße = 100, Blick nach rechts (+x), aufrecht = −y ----------
// Glieder zeigen in ihrem eigenen System nach +x; Winkel 90° = hängt gerade nach unten.

private object Fig {
    /** Hüftgelenk = (0,0), Schulter = (0.5,−29). */
    val rumpf: Teil = listOf(
        "M-5.6,3 C-7.6,-5 -8.4,-15 -7.6,-23 C-7,-29 -4.4,-33.4 0.6,-33.8 C5,-34 7.8,-31 8.2,-26 C8.6,-20 7.4,-13 6.8,-7 C6.4,-3 6.6,1.6 5.4,4.4 C3,7.6 -3.6,7 -5.6,3 Z" to Fa.arm,
        "M0.6,-33.8 C5,-34 7.8,-31 8.2,-26 C8.6,-20 7.4,-13 6.8,-7 L1,-18 Z" to Fa.armHell,
        "M-5.6,3 C-7.6,-5 -8.4,-15 -7.6,-23 L-1.4,-9 L0,6.4 C-2.4,6.4 -4.6,5.2 -5.6,3 Z" to Fa.armDunkel
    )

    /** Ursprung = Halsansatz (auf dem Rumpf), Kopfmitte bei (1.2,−10). */
    val kopf: Teil = listOf(
        "M-2.6,1.6 L-2.4,-5 L3.4,-4 L3.6,1.6 Z" to Fa.handDunkel,                                     // Hals
        ("M-5.2,-9.6 C-5.6,-14 -2.4,-17 1.4,-17 C5,-17 7.2,-14.8 7.4,-12 C7.4,-11.2 7.2,-10.8 7.4,-10.2 L8.8,-8 C9,-7.4 8.6,-7 8,-7 L7.4,-6.9 " +
            "C7.2,-6.2 7.6,-5.8 7.4,-5.2 C7.6,-4.6 7.4,-4 7,-3.6 C7.2,-2.4 6.4,-1.4 5,-1.2 L2.2,-1.2 C-1.8,-1.6 -4.8,-5 -5.2,-9.6 Z") to Fa.hand,
        "M7,-3.6 C7.2,-2.4 6.4,-1.4 5,-1.2 L2.2,-1.2 C-0.4,-1.4 -2.6,-3 -3.8,-5.2 L3,-5.6 Z" to Fa.handDunkel,   // Kiefer
        ("M-5.2,-9.6 C-5.6,-14 -2.4,-17 1.4,-17 C5,-17 7.2,-14.8 7.4,-12.4 C5,-13.6 2.6,-13.4 1,-12 C0,-10.4 0.2,-8.6 -0.6,-7 " +
            "C-1.6,-7.6 -2.6,-7 -2.6,-5.6 C-2.6,-4.6 -2.2,-3.8 -2.6,-3.2 C-4,-4.8 -5,-7 -5.2,-9.6 Z") to Fa.haare,
        "M-5.2,-9.6 C-5.6,-14 -2.4,-17 1.4,-17 L-1,-10 Z" to Fa.haareDunkel,
        "M4.6,-10.4 L6.6,-10.8 L6.4,-9.6 L4.8,-9.5 Z" to Fa.auge
    )
    val oberarm = glied(16.5f, 3.5f, 2.9f, Fa.arm, Fa.armHell, Fa.armDunkel)
    val unterarm = glied(15f, 2.9f, 2.3f, Fa.arm, Fa.armHell, Fa.armDunkel)
    val oberarmF = glied(16.5f, 3.4f, 2.8f, Fa.fern, null, Fa.fernDunkel)
    val unterarmF = glied(15f, 2.8f, 2.2f, Fa.fern, null, Fa.fernDunkel)
    val schenkel = glied(24f, 5.6f, 4.2f, Fa.arm, Fa.armHell, Fa.armDunkel)
    val wade = glied(23f, 4.2f, 2.6f, Fa.arm, Fa.armHell, Fa.armDunkel)
    val schenkelF = glied(24f, 5.4f, 4.1f, Fa.fern, null, Fa.fernDunkel)
    val wadeF = glied(23f, 4.1f, 2.5f, Fa.fern, null, Fa.fernDunkel)

    // Hand: Handgelenk = (0,0). Handteller und Daumen sind fest, die Finger werden einzeln gemalt (können nesteln).
    val handteller: Teil = listOf("M-0.6,-2.4 C1.4,-3 3.6,-3.1 5.2,-2.7 L5.6,2.5 C3.6,2.9 1.4,2.8 -0.6,2.4 Z" to Fa.hand)
    val finger: Teil = listOf(kapsel(0f, 0f, 4.6f, 1.05f, 0.85f) to Fa.hand)
    val fingerHell: Teil = listOf(kapsel(0f, 0f, 4.6f, 1.05f, 0.85f) to Fa.handHell)
    val daumen: Teil = listOf(kette(1f, -1.4f, -52f, gl(3.4f, 1.5f, 1.2f, 0f), gl(2.8f, 1.15f, 0.95f, 34f)) to Fa.handHell)
    val handF: Teil = listOf("M-0.6,-2.2 C1.6,-2.8 4.6,-2.8 6.4,-2.2 C8.4,-1.6 9.6,-0.4 9.4,0.8 C9.2,2 7.4,2.4 5.4,2.4 C3.4,2.6 1.4,2.4 -0.6,2.2 Z" to Fa.handFern)

    // Fuß: Knöchel = (0,0), Zehen nach +x, Sohle bei y = 3.4
    private const val FUSS = "M-2.5,-2 C-3.4,0.4 -3.4,2.6 -2.6,3.4 L8.2,3.4 C9.8,3.4 10.2,2.2 9,1.4 C7,0.2 4.4,-0.8 2.4,-2.4 Z"
    val fuss: Teil = listOf(FUSS to Fa.hand, "M-2.6,3.4 L8.2,3.4 C9.8,3.4 10.2,2.2 9,1.4 L1,1.6 Z" to Fa.handDunkel)
    val fussF: Teil = listOf(FUSS to Fa.handFern)

    /** Fingerwinkel einer locker gehaltenen Hand. */
    val fingerLocker = floatArrayOf(10f, 13f, 16f)
}

// ---------- Figur von vorn (seitlicher Sturz). Füße bei y = 0, Scheitel bei y = −100 ----------

private object Vorn {
    val rumpf: Teil = listOf(
        ("M-8.6,-49 C-9,-56 -7.6,-62 -8.2,-68 C-8.8,-74 -11.4,-77.6 -11,-81 C-10.4,-84 -6,-85.4 -2.6,-85.6 L2.6,-85.6 C6,-85.4 10.4,-84 11,-81 " +
            "C11.4,-77.6 8.8,-74 8.2,-68 C7.6,-62 9,-56 8.6,-49 C8,-45 -8,-45 -8.6,-49 Z") to Fa.arm,
        "M-11,-81 C-10.4,-84 -6,-85.4 -2.6,-85.6 L2.6,-85.6 L-3,-66 Z" to Fa.armHell,
        "M11,-81 C11.4,-77.6 8.8,-74 8.2,-68 C7.6,-62 9,-56 8.6,-49 C8.4,-47.4 5,-46.4 1,-46.2 L3,-70 Z" to Fa.armDunkel
    )

    /** Ursprung = Halsansatz (0,−85.6 der Figur). */
    val kopf: Teil = listOf(
        "M-2.4,1 L-2.4,-4 L2.4,-4 L2.4,1 Z" to Fa.handDunkel,
        "M-5.4,-9.4 C-5.6,-13.6 -3,-15.6 0,-15.6 C3,-15.6 5.6,-13.6 5.4,-9.4 C5.2,-5.4 3,-2.2 0,-2.2 C-3,-2.2 -5.2,-5.4 -5.4,-9.4 Z" to Fa.hand,
        "M0,-2.2 C3,-2.2 5.2,-5.4 5.4,-9.4 L1,-8 Z" to Fa.handDunkel,
        "M-5.4,-9 C-5.8,-13.8 -3,-16 0,-16 C3,-16 5.8,-13.8 5.4,-9 C4.6,-11.4 2.6,-12.4 0.6,-12.2 C-2,-12 -4.4,-11.4 -5.4,-9 Z" to Fa.haare
    )
    val oberarm = glied(15.5f, 3.2f, 2.7f, Fa.arm, Fa.armHell, Fa.armDunkel)
    val unterarm = glied(14f, 2.7f, 2.1f, Fa.arm, Fa.armHell, Fa.armDunkel)
    val hand: Teil = listOf(
        "M-0.6,-2.1 C1.6,-2.7 4.4,-2.7 6.2,-2.2 C8,-1.6 9,-0.4 8.8,0.8 C8.6,2 7,2.3 5.2,2.3 C3.2,2.5 1.4,2.3 -0.6,2.1 Z" to Fa.hand,
        kette(1f, 1.2f, 48f, gl(3.2f, 1.4f, 1.1f, 0f), gl(2.4f, 1.1f, 0.9f, -30f)) to Fa.handHell,
        "M5.2,2.3 C7,2.3 8.6,2 8.8,0.8 L4.4,0.6 Z" to Fa.handDunkel
    )
    val schenkel = glied(24f, 4.7f, 3.8f, Fa.arm, Fa.armHell, Fa.armDunkel)
    val wade = glied(22.4f, 3.8f, 2.5f, Fa.arm, Fa.armHell, Fa.armDunkel)
    val fuss: Teil = listOf(
        "M-2.6,-1 C-3,1 -3.4,2.6 -3,3.4 L3.6,3.4 C4.4,2.6 3.4,0.4 2.6,-1 Z" to Fa.hand,
        "M-3,3.4 L3.6,3.4 C4,3 3.8,2 3.4,1.2 L-1,1.6 Z" to Fa.handDunkel
    )
}

// ---------- Uhr, Bett: feste Formen ----------

private object Dinge {
    private val uhrenOben = HashMap<Int, Teil>()

    /** Armband der Uhr von oben; x = Lage auf dem Unterarm (ganze Zahl, damit der Pfad fest bleibt). */
    fun bandOben(x: Int): Teil = uhrenOben.getOrPut(x) {
        val a = z(x - 7f); val b = z(x - 3f); val c = z(x + 3f); val d = z(x + 7f)
        listOf(
            "M$a,-11.4 C$b,-12.6 $c,-12.6 $d,-11.4 L$d,11.4 C$c,12.6 $b,12.6 $a,11.4 Z" to Fa.band,
            "M$a,-11.4 C$b,-12.6 $c,-12.6 $d,-11.4 L$d,-6 L$a,-6 Z" to Fa.tischHell
        )
    }

    /** Uhr von der Seite bei x = −13: Armband um das Handgelenk, Gehäuse als flache Scheibe auf der Oberseite (−y). */
    val uhrSeite: Teil = listOf(
        "M-19,-11.6 L-7,-11.6 L-7,11.8 L-19,11.8 Z" to Fa.band,
        "M-19,5.8 L-7,5.8 L-7,11.8 L-19,11.8 Z" to Color(0xFF222222),
        "M-22,-11.4 C-22.6,-15.8 -20.6,-17.2 -18,-17.2 L-8,-17.2 C-5.4,-17.2 -3.4,-15.8 -4,-11.4 Z" to Color(0xFF444444),
        "M-19.6,-17.2 L-6.4,-17.2 L-5.6,-15.6 L-20.4,-15.6 Z" to Color(0xFFEDEDED)
    )

    private val baender = HashMap<Int, Teil>()

    /** Armband der kleinen Uhr am Unterarm einer Figur (Unterarm zeigt nach +x, Länge l, Radius r). */
    fun bandKlein(l: Float, r: Float): Teil = baender.getOrPut((l * 10).toInt()) {
        listOf("M${z(l - 4.2f)},${z(-r - 0.5f)} L${z(l - 1f)},${z(-r - 0.4f)} L${z(l - 1f)},${z(r + 0.4f)} L${z(l - 4.2f)},${z(r + 0.5f)} Z" to Fa.band)
    }

    /** Bett von der Seite, Oberkante der Matratze = y 0. */
    val bett: Teil = listOf(
        "M14,6 C14,2 16,0 20,0 L180,0 C184,0 186,2 186,6 L186,17 L14,17 Z" to Fa.tischHell,
        "M14,9 L186,6 L186,17 L14,17 Z" to Fa.tisch,
        "M10,17 L190,17 L190,22 L10,22 Z" to Fa.moebel,
        "M18,22 L26,22 L25,27 L19,27 Z" to Fa.moebel,
        "M174,22 L182,22 L181,27 L175,27 Z" to Fa.moebel
    )
    val kissen: Teil = listOf(
        "M0,-1 C-1,-7 2,-10.4 7,-10.4 L33,-10.4 C38,-10.4 41,-7 40,-1 C39,1.4 1,1.4 0,-1 Z" to Color(0xFF4C4C4C),
        "M0,-1 C8,-4 30,-5 40,-1 C39,1.4 1,1.4 0,-1 Z" to Color(0xFF414141)
    )
    val stuhl: Teil = listOf(
        "M57,50 C57,47.6 62.6,47.6 62.6,50 L64,104 L57,104 Z" to Fa.tischHell,                        // Lehne
        "M56,103 L114,103 C116,103 116,109 114,109 L56,109 Z" to Fa.tischHell,                        // Sitz
        "M56,106.4 L115,106.4 L114,109 L56,109 Z" to Fa.tisch,
        "M59,109 L64,109 L63,133 L60,133 Z" to Fa.tisch,
        "M106,109 L111,109 L110,133 L107,133 Z" to Fa.tisch
    )

    /** Farbe und Pinsel für den Text auf dem blauen Schild (wird wiederverwendet). */
    val schrift = Paint().apply {
        color = Color.White.toArgb(); isAntiAlias = true
        textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
    }
}

/** Einmal umgewandelte Pfade merken – die Formen sind fest, nur die Lage ändert sich. */
private object BildPfade {
    private val cache = HashMap<String, Path>()
    fun von(d: String): Path = cache.getOrPut(d) { PathParser().parsePathString(d).toPath() }
}

// ---------- Bewegungs-Kurven ----------

private fun abschnitt(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
private fun inOut(f: Float) = if (f <= 0f) 0f else if (f >= 1f) 1f else 0.5f - 0.5f * cos(PI_F * f)
private fun ein(f: Float) = if (f <= 0f) 0f else if (f >= 1f) 1f else f * f * f
private fun aus(f: Float) = if (f <= 0f) 0f else if (f >= 1f) 1f else 1f - (1f - f).pow(3)
/** Gedämpftes Nachfedern nach einem Aufprall: startet bei 0 und schwingt aus. */
private fun feder(f: Float) = if (f <= 0f) 0f else exp(-6f * f) * sin(f * PI_F * 3.2f)
private fun mix(a: Float, b: Float, f: Float) = a + (b - a) * f
/** Drei Winkel eines Arms oder Beins (z. B. Schulter, Ellbogen, Hand). */
private fun wi(a: Float, b: Float, c: Float) = floatArrayOf(a, b, c)

/** Unregelmäßiges Zucken −1..1, Schleife bei t = 0..1 nahtlos (ganzzahlige Frequenzen). */
private fun zucken(t: Float, f: Int, k: Float = 0f): Float = 0.7f * sin(TAU * t * f + k) + 0.3f * sin(TAU * t * (f + 2) + 1.3f + k)

private enum class Uhr { OBEN, SEITE, KEINE }

/** Zeichnet in Welt-Koordinaten (200 × 140); [alpha] wirkt auf alles, was danach gemalt wird. */
private class Maler(val ds: DrawScope) {
    var alpha = 1f
    /** Wenn gesetzt, wird alles in dieser einen Farbe gemalt (für Schatten). */
    var einfarbig: Color? = null

    fun fill(d: String, farbe: Color) = ds.drawPath(BildPfade.von(d), einfarbig ?: farbe, alpha = alpha)

    fun teil(t: Teil) {
        for ((d, f) in t) fill(d, f)
    }

    fun kreis(x: Float, y: Float, r: Float, farbe: Color) = ds.drawCircle(einfarbig ?: farbe, r, Offset(x, y), alpha = alpha)

    fun ring(x: Float, y: Float, r: Float, breite: Float) = ds.drawCircle(Color.White, r, Offset(x, y), alpha = alpha, style = Stroke(breite))

    fun an(x: Float, y: Float, grad: Float, sk: Float, inhalt: () -> Unit) = ds.withTransform({
        translate(x, y)
        rotate(grad, pivot = Offset.Zero)
        scale(sk, sk, pivot = Offset.Zero)
    }) { inhalt() }

    fun spiegelY(inhalt: () -> Unit) = ds.withTransform({ scale(1f, -1f, pivot = Offset.Zero) }) { inhalt() }
    fun spiegelX(inhalt: () -> Unit) = ds.withTransform({ scale(-1f, 1f, pivot = Offset.Zero) }) { inhalt() }

    /** Uhr von oben auf dem Handgelenk (großer Arm): Armband quer, schwarzes Gehäuse, weißer Ring. */
    fun uhrOben(x: Int = -13) {
        teil(Dinge.bandOben(x))
        kreis(x.toFloat(), 0f, 11.6f, Fa.gehaeuse)
        ring(x.toFloat(), 0f, 9.3f, 1.7f)
    }

    /** Kleine Uhr am Unterarm einer Figur. */
    fun uhrKlein(l: Float, r: Float) {
        teil(Dinge.bandKlein(l, r))
        kreis(l - 2.6f, 0f, 3.1f, Fa.gehaeuse)
        ring(l - 2.6f, 0f, 2.25f, 0.7f)
    }

    /**
     * Großer Unterarm mit Hand: Ellbogen (px, py), Richtung grad, Länge l (Welt-Einheiten vor Skalierung).
     * knick = Hand im Handgelenk gedreht; gelenk = runde Füllung am Handgelenk (wenn die Hand stark abknickt).
     */
    fun arm(
        px: Float, py: Float, grad: Float, l: Int, hand: Teil?, uhr: Uhr = Uhr.OBEN, sk: Float = 1f,
        spiegelY: Boolean = false, a: Float = 1f, knick: Float = 0f, gelenk: Boolean = false
    ) {
        val r = rad(grad)
        alpha = a
        an(px + cos(r) * l * sk, py + sin(r) * l * sk, grad, sk) {
            val inhalt = {
                teil(Teile.unterarm(l))
                if (gelenk) kreis(0.5f, 0f, 9.8f, Fa.hand)
                if (hand != null) an(0f, 0f, knick, 1f) { teil(hand) }
                when (uhr) {
                    Uhr.OBEN -> uhrOben()
                    Uhr.SEITE -> teil(Dinge.uhrSeite)
                    Uhr.KEINE -> {}
                }
            }
            if (spiegelY) this.spiegelY(inhalt) else inhalt()
        }
        alpha = 1f
    }

    fun dreieck(x: Float, y: Float, grad: Float, gr: Float = 1f, a: Float = 1f) {
        alpha = a.coerceIn(0f, 1f)
        an(x, y, grad, gr) { fill("M9,0 L-5,-8 L-5,8 Z", Fa.blau) }
        alpha = 1f
    }

    /** Blaue Aufprall-Dreiecke im Fächer, fliegen beim Verblassen etwas nach außen. */
    fun aufprall(x: Float, y: Float, st: Float, grad: Float = -90f) {
        if (st <= 0.02f) return
        for (d in floatArrayOf(-42f, 0f, 42f)) {
            val r = rad(grad + d)
            val a = 13f + (1f - st) * 9f
            dreieck(x + cos(r) * a, y + sin(r) * a, grad + d, 0.72f, min(1f, st * 1.6f))
        }
    }

    /** Blaues Schild mit Text; passt die Breite an den Text an und verkleinert lange Texte. */
    fun pille(x: Float, y: Float, text: String) {
        if (text.isEmpty()) return
        val p = Dinge.schrift
        p.textSize = 10.5f
        var b = p.measureText(text)
        if (b > 116f) {
            p.textSize = 10.5f * 116f / b
            b = 116f
        }
        val h = 8.5f
        val hb = b / 2 + 9f
        ds.drawRoundRect(Fa.blau, Offset(x - hb, y - h), Size(2 * hb, 2 * h), CornerRadius(h))
        val fm = p.fontMetrics
        ds.drawContext.canvas.nativeCanvas.drawText(text, x, y - (fm.ascent + fm.descent) / 2, p)
    }

    /**
     * Figur von der Seite. (x, y) = Hüfte; neig = Rumpfneigung (0 = aufrecht, −90 = liegt auf dem Rücken, Kopf links);
     * kopf = Kopfdrehung; armN/armF = Schulter, Ellbogen, Hand (N = nah beim Betrachter, mit Uhr; F = fern);
     * beinN/beinF = Hüfte, Knie, Fuß; finger = drei Fingerwinkel der nahen Hand.
     * Alle Winkel relativ zum Elternteil; Arm/Bein 90 = in Rumpfrichtung nach unten.
     */
    fun figur(
        x: Float, y: Float, sk: Float, neig: Float, kopf: Float,
        armN: FloatArray, armF: FloatArray, beinN: FloatArray, beinF: FloatArray, finger: FloatArray = Fig.fingerLocker
    ) {
        an(x, y, neig, sk) {
            an(0.5f, -29f, armF[0], 1f) {
                teil(Fig.oberarmF)
                an(16.5f, 0f, armF[1], 1f) {
                    teil(Fig.unterarmF)
                    an(15f, 0f, armF[2], 1f) { teil(Fig.handF) }
                }
            }
            bein(beinF, true)
            teil(Fig.rumpf)
            an(0.6f, -33f, kopf, 1f) { teil(Fig.kopf) }
            bein(beinN, false)
            an(0.5f, -29f, armN[0], 1f) {
                teil(Fig.oberarm)
                an(16.5f, 0f, armN[1], 1f) {
                    teil(Fig.unterarm)
                    an(15f, 0f, armN[2], 1f) {
                        teil(Fig.handteller)
                        an(5f, 1.5f, finger[2], 1f) { teil(Fig.finger) }
                        an(5.2f, 0f, finger[1], 1f) { teil(Fig.finger) }
                        an(5f, -1.5f, finger[0], 1f) { teil(Fig.fingerHell) }
                        teil(Fig.daumen)
                    }
                    uhrKlein(15f, 2.3f)
                }
            }
        }
    }

    private fun bein(g: FloatArray, fern: Boolean) = an(0f, 0f, g[0], 1f) {
        teil(if (fern) Fig.schenkelF else Fig.schenkel)
        an(24f, 0f, g[1], 1f) {
            teil(if (fern) Fig.wadeF else Fig.wade)
            an(23f, 0f, g[2], 1f) { teil(if (fern) Fig.fussF else Fig.fuss) }
        }
    }

    /** Bett von der Seite: Matratze (Oberkante yo), Kissen links oder rechts, Gestell. delle = Einfedern bei xd. */
    fun bett(yo: Float, kissenLinks: Boolean, delle: Float = 0f, xd: Float = 100f) {
        an(0f, yo, 0f, 1f) { teil(Dinge.bett) }
        if (delle > 0.05f) {
            // die Delle ändert sich in jedem Bild – deshalb direkt als Pfad, nicht über den Pfad-Speicher
            val p = Path().apply {
                moveTo(xd - 34f, yo)
                cubicTo(xd - 14f, yo + delle, xd + 14f, yo + delle, xd + 34f, yo)
                close()
            }
            ds.drawPath(p, Color.Black)
        }
        an(if (kissenLinks) 18f else 142f, yo, 0f, 1f) { teil(Dinge.kissen) }
    }
}

/**
 * Das animierte Bild eines Kalibrier-Schritts, so breit wie möglich (wie bei Samsung bis an den Rand).
 * @param hinweis Text auf dem blauen Schild (Anfall simulieren / nachstellen), schon übersetzt
 */
@Composable
fun KalibAnimation(bild: Bild, hinweis: String = "", modifier: Modifier = Modifier.fillMaxWidth()) {
    val t by rememberInfiniteTransition(label = "kalib").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(bild.dauerMs, easing = LinearEasing), RepeatMode.Restart),
        label = "t"
    )
    Canvas(modifier.aspectRatio(200f / 140f)) {
        val s = size.width / 200f
        withTransform({ scale(s, s, pivot = Offset.Zero) }) {
            val m = Maler(this)
            when (bild) {
                Bild.RUHIG -> m.ruhig(t)
                Bild.GEHEN -> m.gehen(t)
                Bild.ZAEHNE -> m.zaehne(t)
                Bild.ZITTERN -> m.zittern(t, hinweis)
                Bild.KLATSCHEN -> m.klatschen(t)
                Bild.TISCH -> m.tisch(t)
                Bild.STURZ -> if (t < 0.5f) m.sturzSeite(t * 2f) else m.sturzRuecken((t - 0.5f) * 2f)
                Bild.SITZEN -> m.sitzen(t, hinweis)
                Bild.LIEGEN -> m.liegen(t, hinweis)
            }
        }
    }
}

// ---------- Die Szenen (t = 0..1, eine Schleife) ----------

/** Von oben: Unterarm mit Uhr liegt entspannt auf dem Tisch; zwei blaue Balken = stillhalten. */
private fun Maler.ruhig(t: Float) {
    fill("M40,34 C40,28 44,24 50,24 L214,24 L214,128 L50,128 C44,128 40,124 40,118 Z", Fa.tisch)        // Tischplatte
    fill("M40,34 C40,28 44,24 50,24 L214,24 L214,52 L40,96 Z", Fa.tischHell)
    val atem = sin(t * TAU)                                                                             // kaum sichtbares „Atmen“
    val y = 77f + 0.5f * atem
    einfarbig = Color(0xFF1C1C1C)                                                                       // Schatten unter dem Arm
    arm(-71f, y + 4.5f, 0f, 128, Teile.handOben, Uhr.KEINE, 1.32f)
    einfarbig = null
    fill("M0,50 L40,50 L40,112 L0,112 Z", Color.Black)                                                  // links neben dem Tisch kein Schatten
    arm(-74f, y, 0f, 128, Teile.handOben, sk = 1.32f, knick = 0.8f * atem)
    alpha = 0.5f + 0.5f * inOut(0.5f + 0.5f * sin(t * TAU - 1.2f))
    fill("M91,7 h6.4 v15 h-6.4 Z", Fa.blau)
    fill("M102.6,7 h6.4 v15 h-6.4 Z", Fa.blau)
    alpha = 1f
}

/** Von der Seite, Ausschnitt Kopf bis Knie: geht auf der Stelle, der Arm mit Uhr pendelt aus der Schulter. */
private fun Maler.gehen(t: Float) {
    val ph = t * TAU
    val s = sin(ph)
    val s2 = sin(ph - 0.5f)                                                                             // Unterarm schwingt etwas nach
    val wipp = 1.2f * cos(2 * ph)
    figur(
        96f, 86f + wipp, 1.9f, 3f, -2f,
        armN = wi(90f - 24f * s, -14f - 10f * s2 - 8f * max(0f, s2), -6f),
        armF = wi(90f + 22f * s, -14f + 10f * s2, -6f),
        beinN = wi(90f + 20f * s, 10f + 16f * max(0f, -cos(ph + 0.6f)), -90f),
        beinF = wi(90f - 20f * s, 10f + 16f * max(0f, cos(ph + 0.6f)), -90f),
        finger = floatArrayOf(24f, 28f, 32f)
    )
    val vor = cos(ph)
    dreieck(52f, 112f, 180f, 0.9f, max(0f, vor))
    dreieck(150f, 104f, 0f, 0.9f, max(0f, -vor))
}

/** Kopf im Profil, die Hand mit Uhr putzt mit kleinen schnellen Bewegungen hin und her. */
private fun Maler.zaehne(t: Float) {
    val ph = t * TAU
    val dx = 5.5f * sin(ph)
    val dy = 0.9f * sin(ph * 2)
    val dreh = 2.5f * sin(ph + 0.5f)
    teil(Teile.kopfGross)
    an(149f + dx, 78f + dy, 3f + dreh, 1f) {
        teil(Teile.buerste)
        an(19f, 11f, 222f, 1.04f) {                                                                     // Unterarm nach rechts unten
            spiegelY {
                teil(Teile.unterarm(86))
                uhrOben(-19)
            }
        }
        teil(Teile.griff)
    }
    dreieck(128f, 42f, 180f, 0.8f, 0.35f + 0.65f * max(0f, -cos(ph)))
    dreieck(168f, 42f, 0f, 0.8f, 0.35f + 0.65f * max(0f, cos(ph)))
}

/** Arm hängt nach unten, die lockere Faust schüttelt schnell hin und her. */
private fun Maler.zittern(t: Float, hinweis: String) {
    val ph = t * TAU
    val amp = 12f * (0.85f + 0.15f * sin(ph))                                                           // Kraft schwankt leicht – wie echt
    fun a(tt: Float) = amp * sin(tt * TAU * 4)
    for (d in floatArrayOf(0.05f, 0.025f)) arm(100f, -52f, 90f + a(t - d), 80, Teile.faust, Uhr.KEINE, 1.3f, a = 0.13f)
    arm(100f, -52f, 90f + a(t), 80, Teile.faust, sk = 1.3f, knick = -0.5f * a(t - 0.03f))
    val r = rad(90f + a(t))
    val hx = 100f + cos(r) * 122f
    val hy = -52f + sin(r) * 122f
    dreieck(hx - 48f, hy, 180f, 0.85f, 0.45f + 0.55f * max(0f, -cos(ph * 4)))
    dreieck(hx + 48f, hy, 0f, 0.85f, 0.45f + 0.55f * max(0f, cos(ph * 4)))
    pille(100f, 127f, hinweis)
}

/** Zwei Hände von der Kante: offen halten → beschleunigen → Handflächen treffen flach aufeinander → federn zurück. */
private fun Maler.klatschen(t: Float) {
    var auf = when {
        t < 0.25f -> 1f
        t < 0.5f -> 1f - ein(abschnitt(t, 0.25f, 0.5f))
        else -> aus(abschnitt(t, 0.5f, 0.85f)) - 0.08f * feder(abschnitt(t, 0.5f, 1f))
    }
    auf = max(0f, auf)
    val sk = 1.42f
    val l = 92
    val d = 14f + auf * 5f                                                                              // Unterarme laufen V-förmig zu den Ellbogen
    for (s in floatArrayOf(-1f, 1f)) {
        val a = -90f - s * d
        val wx = 100f + s * (9.2f * sk + auf * 27f)
        val wy = 112f
        arm(
            wx - cos(rad(a)) * l * sk, wy - sin(rad(a)) * l * sk, a, l, Teile.handKante,
            if (s < 0f) Uhr.SEITE else Uhr.KEINE, sk, spiegelY = s > 0f, knick = -d - auf * 12f, gelenk = true
        )
    }
    val st = if (t >= 0.5f) 1f - abschnitt(t, 0.5f, 0.76f) else 0f
    aufprall(100f, 30f, st)
}

/** Abwechselnd: mit der Faust senkrecht (Uhr zeigt zum Betrachter) und mit der flachen Hand auf den Tisch schlagen. */
private fun Maler.tisch(t: Float) {
    fill("M0,108 L200,108 L200,140 L0,140 Z", Fa.tisch)
    fill("M0,108 L200,108 L200,113 L0,113 Z", Fa.tischHell)
    val flach = t >= 0.5f
    val u = if (flach) (t - 0.5f) * 2 else t * 2
    val h = when {
        u < 0.4f -> aus(abschnitt(u, 0f, 0.4f))                  // ausholen
        u < 0.5f -> 1f                                           // kurz halten
        u < 0.6f -> 1f - ein(abschnitt(u, 0.5f, 0.6f))           // zuschlagen
        else -> max(0f, 0.12f * feder(abschnitt(u, 0.6f, 1f)))   // kleiner Rückprall
    }
    arm(
        -36f, if (flach) 99f else 95f, -h * 27f, 140, if (flach) Teile.handFlach else Teile.faustRuecken,
        if (flach) Uhr.SEITE else Uhr.OBEN, 1.02f, knick = if (flach) -h * 16f else h * 8f
    )
    val st = if (u >= 0.6f) 1f - abschnitt(u, 0.6f, 0.84f) else 0f
    aufprall(if (flach) 158f else 146f, 94f, st)
}

/** Erste Hälfte von STURZ: steht (von vorn) auf dem Bett, kippt seitlich auf die Matratze und bleibt liegen. */
private fun Maler.sturzSeite(t: Float) {
    val lande = abschnitt(t, 0.5f, 1f)
    val hops = feder(lande)
    val delle = if (t >= 0.5f) max(0f, 4.5f * exp(-6f * lande) * cos(lande * PI_F * 3)) else 0f
    bett(110f, false, delle, 122f)
    // stehen → kurz Gegenschwung → kippen (Schwerkraft) → landen, Matratze federt → liegen
    val wkl = when {
        t < 0.14f -> 0f
        t < 0.24f -> -5f * inOut(abschnitt(t, 0.14f, 0.24f))
        t < 0.5f -> -5f + 91f * abschnitt(t, 0.24f, 0.5f).pow(2.3f)
        else -> 86f - 2.5f * hops
    }
    val fall = inOut(abschnitt(t, 0.24f, 0.5f))
    val lieg = inOut(abschnitt(t, 0.5f, 0.72f))
    val ueber = inOut(abschnitt(t, 0.36f, 0.5f))
    val schwank = if (t < 0.24f) inOut(abschnitt(t, 0.14f, 0.24f)) else 1f - fall                        // Arme rudern beim Gegenschwung

    fun beinVorn(x: Float, hue: Float, knie: Float) = an(x, -48.4f, 90f + hue, 1f) {
        teil(Vorn.schenkel)
        an(24f, 0f, knie, 1f) {
            teil(Vorn.wade)
            an(22.4f, 0f, -90f, 1f) { teil(Vorn.fuss) }
        }
    }

    fun armVorn(x: Float, sch: Float, ell: Float, uhr: Boolean) = an(x, -81.6f, sch, 1f) {
        teil(Vorn.oberarm)
        an(15.5f, 0f, ell, 1f) {
            teil(Vorn.unterarm)
            an(14f, 0f, 0f, 1f) { teil(Vorn.hand) }
            if (uhr) uhrKlein(14f, 2.1f)
        }
    }

    // gekippt wird über die Außenkante des rechten Fußes
    an(70f, 110f + delle * 0.4f + 4f * fall, wkl, 1.03f) {
        ds.withTransform({ translate(-7f, 0f) }) {
            beinVorn(4.6f, mix(-3f, 2f, fall), 0f)
            beinVorn(-4.6f, mix(3f, -5f, lieg) + 9f * hops, 8f * lieg + 10f * hops)
            // linker Arm (Uhr): rudert hoch, liegt am Ende vor dem Körper
            armVorn(-10.4f, mix(mix(98f, 150f, schwank), mix(150f, 50f, lieg), fall) + 8f * hops, mix(mix(-6f, -30f, schwank), mix(-30f, 60f, lieg), fall), true)
            teil(Vorn.rumpf)
            an(0f, -85.6f, mix(0f, -10f, fall) + mix(0f, 16f, lieg), 1f) { teil(Vorn.kopf) }
            // rechter Arm: streckt sich in Fallrichtung zum Abfangen, liegt am Ende über dem Kopf
            armVorn(10.4f, mix(mix(82f, 60f, schwank), mix(-10f, -93f, ueber), fall), mix(mix(6f, 10f, schwank), mix(-10f, -22f, ueber), fall), false)
        }
    }
    if (t > 0.18f && t < 0.44f) dreieck(132f, 40f, 52f, 0.95f, min(1f, abschnitt(t, 0.18f, 0.26f) * 2) * (1f - abschnitt(t, 0.37f, 0.44f)))
    val st = if (t >= 0.5f) 1f - abschnitt(t, 0.5f, 0.74f) else 0f
    aufprall(124f, 88f, st)
}

/** Zweite Hälfte von STURZ: steht (von der Seite gesehen) auf dem Bett und fällt nach hinten auf den Rücken. */
private fun Maler.sturzRuecken(t: Float) {
    val lande = abschnitt(t, 0.5f, 1f)
    val hops = feder(lande)
    val delle = if (t >= 0.5f) max(0f, 4.5f * exp(-6f * lande) * cos(lande * PI_F * 3)) else 0f
    bett(110f, false, delle, 124f)
    // Rumpfneigung: 0 = steht, −88 = liegt auf dem Rücken
    val neig = when {
        t < 0.14f -> 0f
        t < 0.24f -> 4f * inOut(abschnitt(t, 0.14f, 0.24f))
        t < 0.5f -> 4f - 92f * abschnitt(t, 0.24f, 0.5f).pow(2.3f)
        else -> -88f + 2.5f * hops
    }
    val fall = inOut(abschnitt(t, 0.24f, 0.5f))
    val lieg = inOut(abschnitt(t, 0.5f, 0.72f))
    val schwank = if (t < 0.24f) inOut(abschnitt(t, 0.14f, 0.24f)) else 1f - fall
    val sk = 1.03f
    val h = 50.2f * sk                                                                                  // Hüfthöhe über der Sohle
    val r = rad(neig)
    // gespiegelt gemalt (Blick nach links), gekippt wird über die Fersen; der Kopf landet rechts auf dem Kissen
    an(70f, 110f + delle * 0.4f, 0f, 1f) {
        spiegelX {
            figur(
                h * sin(r) - 2f * sk, -h * cos(r) - 7.4f * sk * abschnitt(t, 0.38f, 0.5f).pow(2), sk, neig,
                mix(0f, 14f, fall) - mix(0f, 20f, lieg),
                armN = wi(
                    mix(mix(94f, 56f, schwank), mix(-6f, 84f, lieg), fall) - 14f * hops,
                    mix(mix(-8f, -24f, schwank), mix(-36f, -14f, lieg), fall), -8f
                ),
                armF = wi(mix(mix(92f, 60f, schwank), mix(20f, 100f, lieg), fall), mix(-8f, -30f, fall), -6f),
                beinN = wi(mix(90f, 84f, fall) - 30f * hops, mix(2f, 16f, lieg) + 22f * hops, -84f),
                beinF = wi(mix(90f, 86f, fall) - 22f * hops, mix(2f, 10f, lieg) + 16f * hops, -86f),
                finger = floatArrayOf(26f, 30f, 34f)
            )
        }
    }
    if (t > 0.18f && t < 0.44f) dreieck(132f, 40f, 52f, 0.95f, min(1f, abschnitt(t, 0.18f, 0.26f) * 2) * (1f - abschnitt(t, 0.37f, 0.44f)))
    val st = if (t >= 0.5f) 1f - abschnitt(t, 0.5f, 0.74f) else 0f
    aufprall(124f, 84f, st)
}

// ---------- Anfall nachstellen: ganze Person ----------

/** Sitzt auf einem Stuhl, starrer Blick; der Unterarm mit Uhr liegt auf dem Oberschenkel, die Finger nesteln, das Bein zuckt minimal. */
private fun Maler.sitzen(t: Float, hinweis: String) {
    fill("M30,133 L170,133 L170,136 L30,136 Z", Fa.tisch)                                               // Boden
    teil(Dinge.stuhl)
    val z1 = zucken(t, 3)
    val z2 = zucken(t, 2, 0.8f)
    val z3 = zucken(t, 5, 2.1f)
    val ruck = max(0f, z2)
    figur(
        78f, 95.6f, 1.4f, -2f + 0.5f * z2, 1f,
        armN = wi(79f + 1.5f * z1, -62f + 4f * z1, -6f + 7f * z3),
        armF = wi(84f, -52f, -8f),
        beinN = wi(1f - 1.2f * ruck, 88f + 2.5f * ruck, -89f - 5f * ruck),
        beinF = wi(-3f, 84f, -88f),
        finger = floatArrayOf(8f + 18f * max(0f, z3), 14f + 20f * max(0f, zucken(t, 4, 1.0f)), 20f + 18f * max(0f, zucken(t, 6, 0.3f)))
    )
    dreieck(133f, 73f, -38f, 0.55f, 0.25f + 0.75f * max(0f, z3))
    dreieck(137f, 90f, 22f, 0.55f, 0.25f + 0.75f * max(0f, -z3))
    pille(100f, 13f, hinweis)
}

/** Liegt auf dem Rücken im Bett: Arme und Beine zucken rhythmisch, zum Ende der Schleife immer langsamer. */
private fun Maler.liegen(t: Float, hinweis: String) {
    bett(109f, true)
    val ph = TAU * 5 * (1f - (1f - t).pow(1.7f))                                                        // 5 Zuckungen, werden langsamer
    fun zk(p: Float): Float {                                                                           // 0..1: kurz gebeugt, länger gestreckt
        val s = 0.5f - 0.5f * cos(p)
        return s * s * (3 - 2 * s)
    }
    val a = zk(ph)
    val b = zk(ph - 1.1f)
    val c = zk(ph - 0.5f)
    val kraft = 0.75f + 0.25f * t
    figur(
        97f, 98f - 0.8f * a, 1.5f, -90f - 1.5f * a, 6f - 7f * c,
        armN = wi(72f - 38f * c * kraft, -34f - 64f * c, -8f - 10f * c),
        armF = wi(62f - 30f * b * kraft, -50f - 50f * b, -10f),
        beinN = wi(84f - 36f * a * kraft, 14f + 58f * a * kraft, -78f),
        beinF = wi(80f - 34f * b * kraft, 22f + 52f * b * kraft, -74f),
        finger = floatArrayOf(30f, 36f, 42f)
    )
    dreieck(62f, 50f, -90f, 0.7f, 0.2f + 0.8f * c)
    dreieck(146f, 58f, -90f, 0.7f, 0.2f + 0.8f * a)
    pille(100f, 13f, hinweis)
}
