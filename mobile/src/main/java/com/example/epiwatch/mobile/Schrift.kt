package com.example.epiwatch.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/** Stufen der Einstellung „Schriftgröße“. Normal = so groß, wie die Schrift im Gerät eingestellt ist. */
private val SCHRIFT_NAMEN_DE = listOf(N("Klein"), N("Normal"), N("Groß"), N("Sehr groß"))
val SCHRIFT_NAMEN: List<String> get() = SCHRIFT_NAMEN_DE.map { T(it) }
private val SCHRIFT_FAKTOR = listOf(0.85f, 1f, 1.15f, 1.3f)

fun schriftFaktor(stufe: Int): Float = SCHRIFT_FAKTOR[stufe.coerceIn(0, SCHRIFT_FAKTOR.size - 1)]

/** Vergrößert/verkleinert alle Texte darin – zusätzlich zur Schriftgröße des Geräts. */
@Composable
fun MitSchrift(faktor: Float, inhalt: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * faktor)) { inhalt() }
}
