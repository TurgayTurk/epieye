package com.example.epiwatch.presentation

import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager
import android.util.Log

/**
 * Speicherort für Einstellungen, Kontakte und Protokoll.
 *
 * Nach einem Neustart ist der normale App-Speicher verschlüsselt, bis die PIN einmal eingegeben wurde.
 * Damit die Überwachung schon VORHER läuft („Direct Boot“), liegen unsere Daten im
 * geräteverschlüsselten Speicher – der ist ab dem Hochfahren lesbar.
 * Beim ersten Start nach dem Update werden die alten Daten einmalig dorthin verschoben.
 */
object Speicher {

    fun prefs(context: Context, name: String): SharedPreferences {
        val app = context.applicationContext
        val geraet = app.createDeviceProtectedStorageContext()
        val merker = geraet.getSharedPreferences("speicher", Context.MODE_PRIVATE)

        // Umzug nur möglich, solange der alte Speicher lesbar ist (= Uhr entsperrt)
        if (!merker.getBoolean("verschoben_$name", false) && entsperrt(app)) {
            val ok = geraet.moveSharedPreferencesFrom(app, name)
            Log.i("EpiEye", "Daten „$name“ in geräteverschlüsselten Speicher verschoben: $ok")
            if (ok) merker.edit().putBoolean("verschoben_$name", true).apply()
        }
        return geraet.getSharedPreferences(name, Context.MODE_PRIVATE)
    }

    /** false = Uhr wurde neu gestartet und die PIN noch nicht eingegeben. */
    fun entsperrt(context: Context): Boolean =
        context.getSystemService(UserManager::class.java)?.isUserUnlocked ?: true
}
