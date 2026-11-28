package com.example.epiwatch.mobile

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.InCallService
import android.util.Log

/**
 * Erkennt, wann ein Notfallkontakt **abnimmt** – damit die App ein laufendes Gespräch nicht nach der
 * Klingeldauer auflegt.
 *
 * Android meldet normalen Apps nur „Anruf läuft“ (schon ab dem Wählen) und „beendet“. Den Moment des Abnehmens
 * bekommt nur, wer laufende Anrufe mitverfolgen darf. Begleit-Apps einer Smartwatch dürfen das: Die Handy-App
 * meldet sich einmal beim System als Begleit-App der Uhr an (Uhr-Profil, Dialog des Systems), bekommt damit
 * MANAGE_ONGOING_CALLS, und das System bindet dann [AnrufBeobachtung] (InCallService) bei jedem Anruf.
 * Ab Android 13 (API 33). Ohne Kopplung bleibt alles wie bisher (Auflegen nach Klingeldauer + Rückruf-Sicherheitsnetz).
 */
object AnrufErkennung {

    /** Gibt es das auf diesem Handy (Android 13+)? */
    fun moeglich(): Boolean = Build.VERSION.SDK_INT >= 33

    /** Ist die Handy-App als Begleit-App einer Uhr angemeldet? */
    fun gekoppelt(c: Context): Boolean {
        if (!moeglich()) return false
        return try {
            val cdm = c.getSystemService(CompanionDeviceManager::class.java) ?: return false
            cdm.myAssociations.any { it.deviceProfile == AssociationRequest.DEVICE_PROFILE_WATCH }
        } catch (e: Exception) {
            Log.w("EpiEye", "Kopplung nicht prüfbar", e)
            false
        }
    }

    /**
     * Startet die Anmeldung als Begleit-App der Uhr. Das System zeigt einen Dialog („EpiEye darf … verwalten?“);
     * [dialogOeffnen] startet ihn (IntentSender), [fertig] meldet Erfolg oder Fehlertext – nie still.
     */
    /**
     * Bluetooth-Adresse der gekoppelten Uhr aus den gekoppelten Geräten des Handys (braucht ab Android 12
     * „Geräte in der Nähe“ = BLUETOOTH_CONNECT). Bevorzugt den Namen des Wear-OS-Knotens, sonst ein Gerät mit „Watch“.
     */
    @SuppressLint("MissingPermission")
    fun uhrAdresse(c: Context, uhrName: String): String? = try {
        if (Build.VERSION.SDK_INT >= 31 &&
            c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) null
        else {
            val g = c.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
            fun n(d: android.bluetooth.BluetoothDevice) = d.name.orEmpty()
            (g.firstOrNull { uhrName.isNotBlank() && n(it).equals(uhrName, true) }
                ?: g.firstOrNull { uhrName.isNotBlank() && n(it).isNotBlank() && (n(it).contains(uhrName, true) || uhrName.contains(n(it), true)) }
                ?: g.firstOrNull { n(it).contains("Watch", true) })?.address
        }
    } catch (e: Exception) {
        Log.w("EpiEye", "Gekoppelte Uhr nicht lesbar", e); null
    }

    /**
     * @param uhrName Name der verbundenen Uhr (Wear-OS-Knoten, z. B. „Galaxy Watch Ultra (5ABC)“) – dann zeigt der
     * Dialog nur Bluetooth-Geräte mit diesem Namen statt einer Liste unbenannter Adressen. Leer = alle Geräte.
     */
    fun koppeln(a: Activity, uhrName: String, adresse: String?, dialogOeffnen: (IntentSender) -> Unit, fertig: (ok: Boolean, text: String?) -> Unit) {
        if (!moeglich()) { fertig(false, T("Erst ab Android 13 möglich")); return }
        try {
            val cdm = a.getSystemService(CompanionDeviceManager::class.java)
            val anfrage = AssociationRequest.Builder()
                .setDeviceProfile(AssociationRequest.DEVICE_PROFILE_WATCH)
                .addDeviceFilter(BluetoothDeviceFilter.Builder().apply {
                    // Beste Wahl: genau die gekoppelte Uhr (Adresse) → Dialog zeigt nur „EpiEye darf <Uhr> verwalten?“
                    if (adresse != null) setAddress(adresse)
                    else if (uhrName.isNotBlank()) setNamePattern(java.util.regex.Pattern.compile(".*" + java.util.regex.Pattern.quote(uhrName) + ".*"))
                }.build())
                .setSingleDevice(adresse != null)
                .build()
            cdm.associate(anfrage, a.mainExecutor, object : CompanionDeviceManager.Callback() {
                override fun onAssociationPending(intentSender: IntentSender) = dialogOeffnen(intentSender)
                override fun onAssociationCreated(associationInfo: AssociationInfo) = fertig(true, null)
                override fun onFailure(error: CharSequence?) = fertig(false, error?.toString())
            })
        } catch (e: Exception) {
            Log.e("EpiEye", "Kopplung fehlgeschlagen", e)
            fertig(false, e.message ?: e.javaClass.simpleName)
        }
    }
}

/**
 * Wird vom System bei jedem Anruf gebunden, sobald die App als Begleit-App der Uhr gekoppelt ist.
 * Zeigt nichts an – meldet nur, wann ein ausgehender Anruf angenommen wurde (Zustand ACTIVE).
 */
class AnrufBeobachtung : InCallService() {

    private val haupt = Handler(Looper.getMainLooper())
    private val rueckrufe = HashMap<Call, Call.Callback>()

    override fun onCallAdded(call: Call) {
        val r = object : Call.Callback() {
            override fun onStateChanged(c: Call, state: Int) = pruefen(c, state)
        }
        rueckrufe[call] = r
        call.registerCallback(r, haupt)
        pruefen(call, call.details.state)
    }

    override fun onCallRemoved(call: Call) {
        rueckrufe.remove(call)?.let { call.unregisterCallback(it) }
    }

    private fun pruefen(c: Call, state: Int) {
        if (state == Call.STATE_ACTIVE && c.details.callDirection == Call.Details.DIRECTION_OUTGOING) {
            haupt.post { NotrufAblauf.abgenommen() }
        }
    }
}
