package com.example.epiwatch.presentation

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import kotlin.time.Duration.Companion.seconds
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Bildschirm der Uhr-App: Menü, Kalibrierung, Einstellungen und Anzeige der Überwachung.
 *
 * Die Überwachung selbst läuft im Hintergrund (UeberwachungsDienst) – auch bei
 * ausgeschaltetem Bildschirm oder geschlossener App. Dieser Bildschirm zeigt nur an,
 * was der Dienst meldet (Waechter), und öffnet sich bei Verdacht und Alarm automatisch.
 */

data class Messung(val zeitNs: Long, val x: Float, val y: Float, val z: Float, val staerke: Float)

enum class Phase {
    MENUE,
    EINSTELLUNGEN, EINST_KONTAKTE, EINST_KONTAKT, EINST_ALARM, EINST_ERKENNUNG, KONTAKT_WAEHLEN,
    EINST_STURZ, EINST_KALIB, EINST_AKKU, EINST_ANFALLSARTEN, EINST_ERKENNER, EINST_PULS, KALIB, ALLTAG_WAHL,
    MEDIKAMENTE, MED_BEARBEITEN, MED_ERINNERUNG,
    UEBERWACHUNG, PROTOKOLL, UEBER
}

private val BENOETIGTE_RECHTE = listOfNotNull(
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null,
    Manifest.permission.SEND_SMS,
    Manifest.permission.CALL_PHONE,
    Manifest.permission.READ_PHONE_STATE,
    Manifest.permission.READ_CALL_LOG,          // um zu erkennen, ob ein Anruf angenommen wurde
    Manifest.permission.ANSWER_PHONE_CALLS,     // um nach der Klingeldauer aufzulegen
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
    PULS_RECHT,                                 // Puls während Verdacht/Alarm messen
    Manifest.permission.ACTIVITY_RECOGNITION,   // Schritte: Gehen/Laufen ist kein Anfall
).toTypedArray()

private val GRUEN = Color(0xFF4CAF50)
private val ORANGE = Color(0xFFFF9800)
private val ROT = Color(0xFFC62828)
private val BLAU = Color(0xFF1E88E5)
private val FELD = Color(0xFF262626)

class MainActivity : ComponentActivity(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var sensor: Sensor? = null
    private lateinit var einstellungen: Einstellungen

    // Allgemeiner Zustand
    private var staerke by mutableFloatStateOf(0f)
    private var phase by mutableStateOf(Phase.MENUE)
    /** Sicherheitshinweis nach jedem Neustart einmal zeigen (siehe Sicherheitshinweis). */
    private var hinweisOk by mutableStateOf(Sicherheitshinweis.gezeigt)
    /** Handy verbunden, aber dort keine EpiEye-App → Knoten-ID des Handys, sonst null. */
    private var handyOhneApp by mutableStateOf<String?>(null)
    private var rechteFehlen by mutableStateOf(false)
    /** Ist EpiEye vom Tiefschlaf (Doze) ausgenommen? Ohne Ausnahme kommt der Sturzalarm erst beim Draufschauen. */
    private var tiefschlafAusnahme by mutableStateOf(true)
    /** Energiesparmodus der Uhr an? (schränkt Hintergrund, Sensoren und Netz ein) */
    private var energiesparmodus by mutableStateOf(false)
    private var tiefschlafHilfe by mutableStateOf(false)
    /** „Ausnahme erlauben“ gedrückt – wird beim Zurückkommen bzw. nach 1,5 s geprüft. */
    private var ausnahmeAngefragt = false
    private var seitAnfragePausiert = false

    // Kalibrierung: Ablauf und Messwerte stehen in [Kalibrator] (auch vom Handy steuerbar)
    /** Wohin „Zurück“ aus der Kalibrierung führt. */
    private var kalibZurueck = Phase.EINST_KALIB

    // Sicherheitsabfrage beim Stoppen der Überwachung
    private var stoppFragen by mutableStateOf(false)
    private var protokollLeerenFragen by mutableStateOf(false)
    private var protokollFilter by mutableStateOf(VerlaufFilter.ALLE)
    private val geoeffneteGruppen = mutableStateListOf<Long>()
    /** Verlauf: Tage, deren Auf-/Zu-Zustand vom Standard abweicht (Standard: nur der neueste Tag offen). */
    private val umgeschalteteTage = mutableStateListOf<String>()
    /** Verlauf: Einträge mit aufgeklappten Details (Absturz-Bericht). */
    private val geoeffneteDetails = mutableStateListOf<Long>()

    // Kontaktauswahl aus dem Telefonbuch
    private var kontaktZiel by mutableIntStateOf(0)        // welcher Notfallkontakt; -1 = neuen hinzufügen
    private val telefonbuch = mutableStateListOf<Kontakt>()
    private var kontaktSuche by mutableStateOf("")
    private var bearbeitenIndex by mutableIntStateOf(0)    // welcher Kontakt wird gerade bearbeitet
    private var loeschenFragen by mutableStateOf(false)    // Sicherheitsabfrage beim Entfernen

    private val kontakteRecht =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { erlaubt ->
            if (erlaubt) {
                kontaktAuswahlOeffnen()
            } else {
                Toast.makeText(this, T("Ohne Erlaubnis kein Zugriff auf Kontakte"), Toast.LENGTH_LONG).show()
            }
        }

    private val rechteAnfrage =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            rechtePruefen()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        // Bei Verdacht/Alarm auch über dem Sperrbildschirm anzeigen und Display einschalten
        setShowWhenLocked(true)
        setTurnScreenOn(true)

        Absturz.einrichten(this)
        einstellungen = Einstellungen.holen(this)
        hinweisOk = !Sicherheitshinweis.faellig(this)
        Protokoll.vorbereiten(this)
        Sync.allesSenden(this)

        // Bei Verdacht oder Alarm direkt die Überwachungsanzeige zeigen
        if (Waechter.zustand == Zustand.VERDACHT) phase = Phase.UEBERWACHUNG
        // Aus einer Medikamenten-Erinnerung geöffnet
        if (intent?.getBooleanExtra(MedPlaner.EXTRA_MED_OEFFNEN, false) == true) phase = Phase.MED_ERINNERUNG

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        sensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        rechtePruefen()
        // Vor der ersten PIN-Eingabe keinen Berechtigungs-Dialog öffnen: Der würde den Alarm verdecken
        if (rechteFehlen && Speicher.entsperrt(this)) rechteAnfrage.launch(BENOETIGTE_RECHTE)

        setContent {
            // Arabisch: Oberfläche von rechts nach links
            CompositionLocalProvider(
                LocalLayoutDirection provides if (I18n.aktuell.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            ) { Anzeige() }
        }
    }

    override fun onResume() {
        super.onResume()
        Kalibrator.bildschirmSichtbar = true
        handyAppPruefen()
        rechtePruefen()
        medStand++
        tiefschlafAusnahme = (getSystemService(POWER_SERVICE) as android.os.PowerManager)
            .isIgnoringBatteryOptimizations(packageName)
        ausnahmeNachpruefen()
        energiesparmodus = (getSystemService(POWER_SERVICE) as android.os.PowerManager).isPowerSaveMode
        // SENSOR_DELAY_GAME = etwa 50 Messungen pro Sekunde
        sensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onPause() {
        super.onPause()
        seitAnfragePausiert = true
        sensorManager.unregisterListener(this)
        Kalibrator.bildschirmSichtbar = false
        // App verlassen → laufenden Schritt abbrechen (nicht, wenn das Handy steuert – dann misst die Uhr im Hintergrund weiter)
        if (Kalibrator.laeuft && !Kalibrator.vonHandy) Kalibrator.abbrechen()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        // Vom Dienst geöffnet (Verdacht/Alarm) → Überwachungsanzeige zeigen
        if (Waechter.zustand == Zustand.VERDACHT) phase = Phase.UEBERWACHUNG
        if (intent.getBooleanExtra(MedPlaner.EXTRA_MED_OEFFNEN, false)) { medStand++; phase = Phase.MED_ERINNERUNG }
    }

    /** Ist ein Handy verbunden, auf dem die EpiEye-App fehlt? (Fähigkeit „epiwatch_handy“, mobile/res/values/wear.xml) */
    private fun handyAppPruefen() {
        val w = com.google.android.gms.wearable.Wearable.getNodeClient(this)
        w.connectedNodes.addOnSuccessListener { knoten ->
            if (knoten.isEmpty()) { handyOhneApp = null; return@addOnSuccessListener }
            com.google.android.gms.wearable.Wearable.getCapabilityClient(this)
                .getCapability(Pfade.FAEHIGKEIT_HANDY, com.google.android.gms.wearable.CapabilityClient.FILTER_REACHABLE)
                .addOnSuccessListener { f -> handyOhneApp = if (f.nodes.isEmpty()) knoten.first().id else null }
        }
    }

    /** Download-Seite (GitHub-Release) im Browser des Handys öffnen. */
    private fun downloadAmHandy(knoten: String) {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(Pfade.DOWNLOAD))
            .addCategory(android.content.Intent.CATEGORY_BROWSABLE)
        try {
            // Erfolg erst melden, wenn das Handy es bestätigt hat (die Antwort kommt später)
            val antwort = androidx.wear.remote.interactions.RemoteActivityHelper(this).startRemoteActivity(intent, knoten)
            antwort.addListener({
                val ok = try { antwort.get(); true } catch (_: Exception) { false }
                Toast.makeText(this, if (ok) T("Am Handy geöffnet") else T("Konnte am Handy nichts öffnen"),
                    if (ok) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
            }, mainExecutor)
        } catch (_: Exception) {
            Toast.makeText(this, T("Konnte am Handy nichts öffnen"), Toast.LENGTH_LONG).show()
        }
    }

    /** Fragt die Ausnahme vom Tiefschlaf an – direkt per Dialog, sonst über die Einstellungen, sonst Hinweis. */
    @android.annotation.SuppressLint("BatteryLife")
    private fun tiefschlafAusnahmeAnfragen() {
        val versuche = listOf(
            android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                .setData(android.net.Uri.parse("package:$packageName")),
            android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        )
        ausnahmeAngefragt = true
        seitAnfragePausiert = false
        for (intent in versuche) {
            try {
                startActivity(intent)
                // Galaxy Watch: der Aufruf „gelingt“, es erscheint aber nichts. Bleibt die App im Vordergrund,
                // hat sich kein Dialog geöffnet → Fehlschlag melden.
                android.os.Handler(mainLooper).postDelayed({
                    if (ausnahmeAngefragt && !seitAnfragePausiert) ausnahmeFehlgeschlagen()
                }, 1500)
                return
            } catch (_: android.content.ActivityNotFoundException) {
            }
        }
        ausnahmeFehlgeschlagen()
    }

    /** Knopf hat nichts bewirkt: sichtbar sagen und auf den PC-Befehl verweisen. */
    private fun ausnahmeFehlgeschlagen() {
        ausnahmeAngefragt = false
        tiefschlafHilfe = true
        Toast.makeText(this, T("Hat nicht geklappt – die Uhr erlaubt das nur per PC-Befehl (siehe unten)"), Toast.LENGTH_LONG).show()
    }

    /** Zurück aus dem Dialog/den Einstellungen: Ausnahme jetzt da? Sonst Fehlschlag melden. */
    private fun ausnahmeNachpruefen() {
        if (!ausnahmeAngefragt || !seitAnfragePausiert) return
        ausnahmeAngefragt = false
        if (!tiefschlafAusnahme) ausnahmeFehlgeschlagen()
    }

    private fun rechtePruefen() {
        rechteFehlen = BENOETIGTE_RECHTE.any {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        staerke = sqrt(x * x + y * y + z * z)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // wird nicht gebraucht
    }

    // ---------- Kalibrierung (Ablauf in Kalibrator) ----------

    private fun kalibrierungOeffnen(art: KalibArt, zurueckZu: Phase) {
        kalibZurueck = zurueckZu
        Kalibrator.oeffnen(this, art, handy = false)
        phase = Phase.KALIB
    }

    private fun kalibrierungSchliessen(zu: Phase = kalibZurueck) {
        Kalibrator.schliessen()
        phase = zu
    }

    // ---------- Überwachung (läuft im Hintergrunddienst) ----------

    private fun ueberwachungStarten() {
        UeberwachungsDienst.senden(this, UeberwachungsDienst.AKTION_START)
        stoppFragen = false
        phase = Phase.UEBERWACHUNG
    }

    private fun ueberwachungStoppen() {
        UeberwachungsDienst.senden(this, UeberwachungsDienst.AKTION_STOPP)
        stoppFragen = false
        phase = Phase.MENUE
    }

    /** "Mir geht's gut" – im Countdown oder nachdem Hilfe gerufen wurde. */
    private fun mirGehtsGut() {
        UeberwachungsDienst.senden(this, UeberwachungsDienst.AKTION_GUT)
        phase = Phase.UEBERWACHUNG
    }

    // ---------- Kontaktauswahl ----------

    private fun kontaktAuswahlStarten(index: Int) {
        kontaktZiel = index
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            kontaktAuswahlOeffnen()
        } else {
            kontakteRecht.launch(Manifest.permission.READ_CONTACTS)
        }
    }

    private fun kontaktAuswahlOeffnen() {
        telefonbuchLaden()
        kontaktSuche = ""
        phase = Phase.KONTAKT_WAEHLEN
    }

    /** Liest alle Kontakte mit Telefonnummer, die auf der Uhr gespeichert sind. */
    private fun telefonbuchLaden() {
        val liste = mutableListOf<Kontakt>()
        try {
            contentResolver.query(
                Phone.CONTENT_URI,
                arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
                null, null,
                "${Phone.DISPLAY_NAME} COLLATE LOCALIZED ASC"
            )?.use { c ->
                val spalteName = c.getColumnIndexOrThrow(Phone.DISPLAY_NAME)
                val spalteNummer = c.getColumnIndexOrThrow(Phone.NUMBER)
                while (c.moveToNext()) {
                    // Leerzeichen, Bindestriche usw. entfernen – nur Ziffern und "+" behalten
                    val nummer = (c.getString(spalteNummer) ?: "").filter { it.isDigit() || it == '+' }
                    if (nummer.isNotEmpty()) {
                        liste.add(Kontakt(c.getString(spalteName) ?: "", nummer))
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("EpiEye", "Kontakte konnten nicht gelesen werden", e)
        }
        telefonbuch.clear()
        telefonbuch.addAll(liste.distinct())
    }

    private fun kontaktUebernehmen(kontakt: Kontakt) {
        if (kontaktZiel < 0) {
            einstellungen.kontaktHinzufuegen(kontakt)
            phase = Phase.EINST_KONTAKTE
        } else {
            einstellungen.kontaktSetzen(kontaktZiel, kontakt)
            phase = Phase.EINST_KONTAKT
        }
    }

    /** Neuen, leeren Kontakt anlegen und direkt zum Eintippen öffnen. */
    private fun kontaktEintippen() {
        einstellungen.kontaktHinzufuegen()
        kontaktBearbeiten(einstellungen.kontakte.size - 1)
    }

    private fun kontaktBearbeiten(index: Int) {
        bearbeitenIndex = index
        loeschenFragen = false
        phase = Phase.EINST_KONTAKT
    }

    /** Zurück zur Kontaktliste – ein komplett leerer Kontakt wird dabei automatisch entfernt. */
    private fun kontaktFertig() {
        val k = einstellungen.kontakte.getOrNull(bearbeitenIndex)
        if (k != null && k.name.isBlank() && k.nummer.isBlank()) {
            einstellungen.kontaktEntfernen(bearbeitenIndex)
        }
        phase = Phase.EINST_KONTAKTE
    }

    /** Zurück-Taste bzw. Wischen: eine Ebene zurück statt die App zu schließen. */
    private fun zurueck() {
        if (Waechter.imAlarm) return               // im Alarm bewusst nichts tun
        phase = when (phase) {
            Phase.EINST_KONTAKT -> { kontaktFertig(); return }
            Phase.KONTAKT_WAEHLEN -> if (kontaktZiel < 0) Phase.EINST_KONTAKTE else Phase.EINST_KONTAKT
            Phase.EINST_KONTAKTE, Phase.EINST_ALARM, Phase.EINST_ERKENNUNG, Phase.EINST_STURZ, Phase.EINST_KALIB, Phase.EINST_AKKU -> Phase.EINSTELLUNGEN
            Phase.EINST_ANFALLSARTEN -> { einstellungen.anfallsartGefragt = true; anfallsartenZurueck }
            Phase.EINST_ERKENNER, Phase.EINST_PULS -> unterZurueck
            Phase.UEBER -> Phase.EINSTELLUNGEN
            Phase.MEDIKAMENTE -> Phase.EINSTELLUNGEN
            Phase.ALLTAG_WAHL -> Phase.EINST_KALIB
            Phase.KALIB -> { Kalibrator.schliessen(); kalibZurueck }
            Phase.MED_BEARBEITEN -> { medBearbeitung = null; Phase.MEDIKAMENTE }
            Phase.UEBERWACHUNG -> Phase.MENUE      // Überwachung läuft im Hintergrund weiter
            else -> Phase.MENUE
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrieren(effekt: VibrationEffect) {
        val vibrator = getSystemService(VIBRATOR_SERVICE) as? Vibrator ?: return
        vibrator.vibrate(effekt)
    }

    // ---------- Bildschirme ----------

    private val weiss = TextStyle(color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
    private val grau = weiss.copy(color = Color.LightGray, fontSize = 12.sp)

    @Composable
    private fun Anzeige() {
        // Bildschirm nur bei Kalibrierung und Verdacht/Alarm anlassen – sonst spart die Uhr Akku
        val anlassen = phase == Phase.KALIB ||
                Waechter.imAlarm || Waechter.zustand == Zustand.VERDACHT || Waechter.zustand == Zustand.FRAGE
        LaunchedEffect(anlassen) {
            if (anlassen) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        // Kalibrierung vom Handy geöffnet/geschlossen → Uhr zeigt denselben Ablauf
        LaunchedEffect(Kalibrator.offen) {
            if (Kalibrator.offen && phase != Phase.KALIB && !Waechter.imAlarm) {
                kalibZurueck = Phase.EINST_KALIB
                phase = Phase.KALIB
            } else if (!Kalibrator.offen && phase == Phase.KALIB) {
                phase = kalibZurueck
            }
        }

        // Verdacht beginnt, während eine andere Seite offen ist → zur Überwachungsanzeige wechseln
        LaunchedEffect(Waechter.zustand) {
            if (Waechter.zustand == Zustand.VERDACHT && phase != Phase.KALIB) {
                phase = Phase.UEBERWACHUNG
            }
        }

        // Zurück-Taste der Uhr: eine Ebene zurück (im Hauptmenü schließt sie die App wie gewohnt)
        BackHandler(enabled = phase != Phase.MENUE) { zurueck() }

        // Die Kontaktliste kann lang sein und bekommt eine eigene, scrollbare Liste
        if (phase == Phase.KONTAKT_WAEHLEN && !Waechter.imAlarm && Waechter.zustand != Zustand.FRAGE) {
            KontaktAuswahl()
            return
        }
        // Das Protokoll kann lang sein → eigene, scrollbare Liste
        if (phase == Phase.PROTOKOLL && !Waechter.imAlarm && Waechter.zustand != Zustand.FRAGE) {
            ProtokollSeite()
            return
        }

        val hintergrund = if (Waechter.imAlarm) ROT else Color.Black

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(hintergrund)
                // Jede Seite startet oben (eigener Scroll-Zustand je Seite)
                .verticalScroll(key(phase) { rememberScrollState() })
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (sensor == null) {
                BasicText(T("Kein Bewegungssensor gefunden"), style = weiss)
                return@Column
            }

            // Alarm hat immer Vorrang – egal, welche Seite gerade offen ist
            if (Waechter.zustand == Zustand.ALARM) { AlarmCountdown(); return@Column }
            if (Waechter.zustand == Zustand.FRAGE) { AllesOkFrage(); return@Column }
            if (Waechter.zustand == Zustand.HILFE) { HilfeGerufen(); return@Column }

            // Sicherheitshinweis – nie über Überwachung, Kalibrierung oder Medikamenten-Erinnerung
            if (!hinweisOk && phase !in listOf(Phase.UEBERWACHUNG, Phase.KALIB, Phase.MED_ERINNERUNG)) {
                HinweisKurz(); return@Column
            }

            when (phase) {
                Phase.MENUE -> Menue()
                Phase.EINSTELLUNGEN -> EinstellungenSeite()
                Phase.EINST_KONTAKTE -> KontakteSeite()
                Phase.EINST_KONTAKT -> KontaktSeite()
                Phase.EINST_ALARM -> AlarmSeite()
                Phase.EINST_ERKENNUNG -> ErkennungSeite()
                Phase.EINST_STURZ -> SturzSeite()
                Phase.EINST_KALIB -> KalibEinstellungenSeite()
                Phase.EINST_AKKU -> AkkuSeite()
                Phase.EINST_ANFALLSARTEN -> AnfallsartenSeite()
                Phase.EINST_ERKENNER -> ErkennerSeite(erkennerId)
                Phase.EINST_PULS -> PulsSeite()
                Phase.KALIB -> Kalibrierung()
                Phase.ALLTAG_WAHL -> AlltagWahlSeite()
                Phase.MEDIKAMENTE -> MedikamenteSeite()
                Phase.MED_BEARBEITEN -> MedBearbeitenSeite()
                Phase.MED_ERINNERUNG -> MedErinnerungSeite()
                Phase.KONTAKT_WAEHLEN -> {}   // wird oben separat angezeigt
                Phase.UEBERWACHUNG -> Ueberwachung()
                Phase.PROTOKOLL -> {}   // wird oben separat angezeigt
                Phase.UEBER -> UeberSeite()
            }
        }
    }

    @Composable
    private fun Menue() {
        BasicText("EpiEye", style = weiss.copy(fontSize = 22.sp))
        BasicText("v" + Sicherheitshinweis.versionLang(this@MainActivity), style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(10.dp))
        if (Waechter.laeuft && Waechter.pausiert.isNotEmpty()) {
            BasicText("⏸ " + T("Pausiert: {0}", Waechter.pausiert), style = weiss.copy(color = ORANGE, fontSize = 12.sp))
            Spacer(Modifier.height(4.dp))
        }

        if (einstellungen.aktiveKontakte().isEmpty()) {
            BasicText(T("⚠ Keine Notfallkontakte"), style = weiss.copy(color = ORANGE, fontSize = 12.sp))
            Spacer(Modifier.height(4.dp))
        }
        if (rechteFehlen) {
            BasicText(T("⚠ Berechtigungen fehlen"), style = weiss.copy(color = ORANGE, fontSize = 12.sp))
            Spacer(Modifier.height(4.dp))
            Knopf(T("Erlauben"), ORANGE) { rechteAnfrage.launch(BENOETIGTE_RECHTE) }
            Spacer(Modifier.height(8.dp))
        }

        if (tiefschlafAusnahme) {
            BasicText(T("✓ Tiefschlaf-Ausnahme aktiv"), style = weiss.copy(color = GRUEN, fontSize = 12.sp))
            Spacer(Modifier.height(4.dp))
        } else {
            BasicText(T("⚠ Tiefschlaf-Ausnahme fehlt – Sturzalarm kann sich verzögern"),
                style = weiss.copy(color = ORANGE, fontSize = 12.sp))
            Spacer(Modifier.height(4.dp))
            Knopf(T("Ausnahme erlauben"), ORANGE) { tiefschlafAusnahmeAnfragen() }
            // Galaxy Watch: der Dialog öffnet sich oft gar nicht → Befehl immer zeigen
            run {
                Spacer(Modifier.height(4.dp))
                BasicText(
                    (if (tiefschlafHilfe) T("✗ Hat nicht geklappt – die Uhr bietet dafür keinen Dialog. Am PC einmalig ausführen:")
                     else T("Passiert nichts? Am PC einmalig ausführen (kabelloses Debugging):")) + "\n" +
                        "adb shell dumpsys deviceidle whitelist +$packageName",
                    style = if (tiefschlafHilfe) grau.copy(fontSize = 10.sp, color = ORANGE) else grau.copy(fontSize = 10.sp)
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        if (energiesparmodus) {
            BasicText(T("⚠ Energiesparmodus der Uhr ist an – Überwachung kann eingeschränkt sein"),
                style = weiss.copy(color = ORANGE, fontSize = 12.sp))
            Spacer(Modifier.height(8.dp))
        }

        // Überwachung soll laufen, läuft aber nicht (z. B. von Android beendet)
        if (einstellungen.ueberwachungAn && !Waechter.laeuft) {
            BasicText(T("⚠ Überwachung sollte laufen, ist aber aus"), style = weiss.copy(color = ROT, fontSize = 12.sp))
            Spacer(Modifier.height(4.dp))
            Knopf(T("Neu starten"), ROT) { ueberwachungStarten() }
            Spacer(Modifier.height(8.dp))
        }
        // Handy verbunden, aber ohne EpiEye: optional, die Uhr funktioniert auch allein
        handyOhneApp?.let { knoten ->
            BasicText(T("Handy-App fehlt (optional)"), style = grau.copy(fontSize = 11.sp))
            Spacer(Modifier.height(4.dp))
            Knopf(T("Am Handy öffnen"), Color.DarkGray) { downloadAmHandy(knoten) }
            Spacer(Modifier.height(8.dp))
        }
        // Weder Handy noch Mobilfunk → Notruf nur als Alarmton
        if (Waechter.netzWarnung.isNotBlank()) {
            BasicText("⚠ " + Waechter.netzWarnung, style = weiss.copy(color = ORANGE, fontSize = 12.sp))
            Spacer(Modifier.height(8.dp))
        }

        // Offene Medikamenten-Einnahmen
        val offen = remember(medStand) { MedPlaner.offene(this@MainActivity) }
        if (offen.isNotEmpty()) {
            Knopf(if (offen.size == 1) T("💊 1 Einnahme offen") else T("💊 {0} Einnahmen offen", offen.size), ORANGE) { phase = Phase.MED_ERINNERUNG }
            Spacer(Modifier.height(8.dp))
        }

        if (Waechter.laeuft) {
            BasicText(T("● Überwachung läuft"), style = weiss.copy(color = GRUEN, fontSize = 12.sp))
            Spacer(Modifier.height(4.dp))
            Knopf(T("Überwachung anzeigen"), GRUEN) { phase = Phase.UEBERWACHUNG }
        } else {
            Knopf(T("Überwachung starten"), GRUEN) { ueberwachungStarten() }
        }
        Spacer(Modifier.height(8.dp))
        Knopf(T("Protokoll"), Color.DarkGray) { protokollLeerenFragen = false; phase = Phase.PROTOKOLL }
        Spacer(Modifier.height(8.dp))
        Knopf(T("Einstellungen"), Color.DarkGray) { phase = Phase.EINSTELLUNGEN }
        // Erster Start: einmal nach den Anfallsarten fragen (bis auf Uhr oder Handy gewählt / übersprungen)
        if (!einstellungen.anfallsartGefragt) {
            Spacer(Modifier.height(8.dp))
            Knopf(T("Meine Anfallsarten wählen"), BLAU) { anfallsartenZurueck = Phase.MENUE; phase = Phase.EINST_ANFALLSARTEN }
        }
    }

    @Composable
    private fun Ueberwachung() {
        if (Waechter.benennenId != 0L && Waechter.zustand == Zustand.OK) { Benennen(); return }
        if (!Waechter.laeuft) {
            BasicText(T("Überwachung ist aus"), style = weiss.copy(fontSize = 16.sp))
            Spacer(Modifier.height(10.dp))
            Knopf(T("Starten"), GRUEN) { ueberwachungStarten() }
            Spacer(Modifier.height(8.dp))
            Knopf(T("‹ Menü"), Color.DarkGray) { phase = Phase.MENUE }
            return
        }

        BasicText(T("Überwachung aktiv"), style = grau)
        Spacer(Modifier.height(4.dp))
        if (Waechter.zustand == Zustand.VERDACHT) {
            BasicText(T("Verdacht"), style = weiss.copy(fontSize = 26.sp, color = ORANGE))
            BasicText(
                "${Waechter.verdachtSekunden} / ${Waechter.verdachtZiel} s",
                style = weiss.copy(color = ORANGE)
            )
            if (Waechter.erkenner.isNotEmpty()) BasicText(Waechter.erkenner, style = grau.copy(fontSize = 11.sp))
        } else if (Waechter.pausiert.isNotEmpty()) {
            BasicText("⏸", style = weiss.copy(fontSize = 32.sp, color = ORANGE))
            BasicText(T("Pausiert: {0}", Waechter.pausiert), style = weiss.copy(fontSize = 12.sp, color = ORANGE))
            BasicText(T("geht weiter, sobald du die Uhr wieder trägst"), style = grau.copy(fontSize = 10.sp))
        } else {
            BasicText("OK", style = weiss.copy(fontSize = 32.sp, color = GRUEN))
        }
        Spacer(Modifier.height(6.dp))
        BasicText("Ø %.1f · %.1f Hz".format(Waechter.fensterMittel, Waechter.fensterHz), style = grau)
        if (Waechter.puls > 0) BasicText("❤ ${Waechter.puls} bpm" +
            (if (Waechter.ruhePuls > 0) " · " + T("Ruhe {0}", Waechter.ruhePuls) else ""), style = weiss.copy(color = ROT))
        BasicText(T("läuft auch bei geschlossener App weiter"), style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(10.dp))

        Knopf(T("‹ Menü"), Color.DarkGray) { phase = Phase.MENUE }
        Spacer(Modifier.height(6.dp))
        // Stoppen mit Sicherheitsabfrage, damit es nicht versehentlich passiert
        if (!stoppFragen) {
            Knopf(T("Stopp"), ROT) { stoppFragen = true }
        } else {
            BasicText(T("Überwachung wirklich stoppen?"), style = weiss.copy(fontSize = 12.sp))
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniKnopf(T("Ja, stoppen"), ROT) { ueberwachungStoppen() }
                MiniKnopf(T("Nein"), Color.DarkGray) { stoppFragen = false }
            }
        }
    }

    /** Ansprech-Test: sanft „Alles ok?“ – großer Knopf, darunter die verbleibenden Sekunden bis zum Countdown. */
    @Composable
    private fun AllesOkFrage() {
        BasicText(T("Alles ok?"), style = weiss.copy(fontSize = 24.sp, color = ORANGE))
        Spacer(Modifier.height(6.dp))
        Knopf(T("Alles ok"), GRUEN) { mirGehtsGut() }
        Spacer(Modifier.height(6.dp))
        BasicText(T("Sonst Countdown in {0} s", Waechter.countdown), style = grau.copy(fontSize = 11.sp))
        if (Waechter.erkenner.isNotEmpty()) BasicText(Waechter.erkenner, style = grau.copy(fontSize = 10.sp))
        if (Waechter.puls > 0) BasicText("❤ ${Waechter.puls} bpm", style = grau.copy(fontSize = 11.sp))
    }

    @Composable
    private fun AlarmCountdown() {
        BasicText(if (Waechter.grund == "STURZ") T("STURZ ERKANNT?") else T("ANFALL ERKANNT?"), style = weiss.copy(fontSize = 20.sp))
        if (Waechter.erkenner.isNotEmpty()) BasicText(Waechter.erkenner, style = weiss.copy(fontSize = 11.sp))
        BasicText("${Waechter.countdown}", style = weiss.copy(fontSize = 44.sp))
        BasicText(T("Dann wird Hilfe gerufen"), style = weiss.copy(fontSize = 12.sp))
        if (Waechter.puls > 0) BasicText("❤ ${Waechter.puls} bpm", style = weiss.copy(fontSize = 12.sp))
        Spacer(Modifier.height(10.dp))
        Knopf(T("Mir geht's gut"), Color.White, Color.Black) { mirGehtsGut() }
    }

    /** Nach einem abgebrochenen Alarm: Was war es? → Beispiel für die Aktivitäten-Bibliothek. */
    @Composable
    private fun Benennen() {
        val id = Waechter.benennenId
        fun fertig(name: String, art: AktArt) {
            Aktivitaeten.umbenennen(this, id, name, art)
            Protokoll.schreiben(this, T("Fehlalarm benannt: {0}", T(name)), Art.SYSTEM)
            Waechter.benennenId = 0L
        }
        BasicText(T("Was war es?"), style = weiss.copy(fontSize = 18.sp))
        BasicText(T("Hilft der Uhr, Fehlalarme zu lernen"), style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(6.dp))
        for (n in Aktivitaeten.namen()) {
            MiniKnopf(T(n), Color.DarkGray) { fertig(n, AktArt.ALLTAG) }
            Spacer(Modifier.height(3.dp))
        }
        MiniKnopf(T("Doch ein Anfall"), ROT) { fertig(Aktivitaeten.ANFALL_NAME, AktArt.ANFALL) }
        Spacer(Modifier.height(3.dp))
        MiniKnopf(T("＋ Später am Handy benennen"), BLAU) { Waechter.benennenId = 0L }
        Spacer(Modifier.height(3.dp))
        MiniKnopf(T("Nicht speichern"), Color.DarkGray) {
            Aktivitaeten.loeschen(this, id)
            Waechter.benennenId = 0L
        }
    }

    @Composable
    private fun HilfeGerufen() {
        BasicText(T("HILFE WIRD GERUFEN"), style = weiss.copy(fontSize = 17.sp))
        if (Waechter.puls > 0) BasicText("❤ ${Waechter.puls} bpm", style = weiss.copy(fontSize = 12.sp))
        Spacer(Modifier.height(6.dp))
        if (Waechter.protokoll.isEmpty()) {
            BasicText("…", style = weiss.copy(fontSize = 13.sp))
        }
        // Die letzten Meldungen untereinander anzeigen
        for (zeile in Waechter.protokoll.takeLast(6)) {
            BasicText(zeile, style = weiss.copy(fontSize = 12.sp))
        }
        Spacer(Modifier.height(10.dp))
        Knopf(T("Mir geht's gut"), Color.White, Color.Black) { mirGehtsGut() }
        Spacer(Modifier.height(4.dp))
        BasicText(T("(schickt Entwarnung)"), style = weiss.copy(fontSize = 11.sp))
    }

    /**
     * Kalibrierung (Anfall oder Sturz): je Schritt ein animiertes Bild, mehrere Durchläufe
     * (jeder einzeln gemessen, Piepton + Vibration bei Start und Ende), danach Ergebnis je Durchlauf
     * und Zusammenfassung – der Schritt kann wiederholt werden.
     */
    @Composable
    private fun Kalibrierung() {
        val e = einstellungen
        val k = Kalibrator
        val schritte = k.schritte
        val schritt = k.schritt
        val schrittNummer = k.schrittNummer
        val sekunden = k.sekunden
        val laeufeJetzt = k.laeufeJetzt
        val sturz = k.art == KalibArt.STURZ

        if (k.vonHandy) BasicText(T("📱 vom Handy gesteuert"), style = grau.copy(fontSize = 10.sp, color = BLAU))
        if (k.fehler.isNotEmpty()) BasicText(k.fehler, style = grau.copy(fontSize = 11.sp, color = ORANGE))

        when (k.stufe) {
            KalibStufe.ANLEITUNG -> {
                BasicText(T("Kalibrierung {0} von {1}", schrittNummer + 1, schritte.size), style = grau)
                if (sturz) {
                    BasicText(
                        if (schritt.soll) T("Soll auslösen") else T("Darf NICHT auslösen"),
                        style = grau.copy(color = if (schritt.soll) ORANGE else GRUEN)
                    )
                }
                KalibBildGross(schritt.bild)
                if (k.art == KalibArt.ANFALL && istAnfallSchritt(schritt.name)) {
                    MiniKnopf(if (schritt.bild == Bild.LIEGEN) T("Liegend · antippen: sitzend") else T("Sitzend · antippen: liegend"),
                        Color.DarkGray) { k.haltungWechseln() }
                }
                BasicText(T(schritt.name), style = weiss.copy(fontSize = 20.sp))
                Spacer(Modifier.height(4.dp))
                BasicText(anleitungText(schritt.anleitung), style = weiss.copy(fontSize = 12.sp))
                Spacer(Modifier.height(4.dp))
                BasicText(
                    T("{0} × {1} s, Pause {2} s – Piepton bei Start und Ende",
                        e.kalibDurchlaeufe, e.kalibDauerSekunden, e.kalibPauseSekunden),
                    style = grau.copy(fontSize = 10.sp)
                )
                Spacer(Modifier.height(10.dp))
                Knopf(T("Start")) { k.starten() }
            }

            KalibStufe.VORLAUF -> {
                BasicText(T("Gleich geht's los"), style = grau)
                KalibBildGross(schritt.bild)
                BasicText("$sekunden", style = weiss.copy(fontSize = 40.sp))
                BasicText(T(schritt.name), style = grau)
            }

            KalibStufe.AUFNAHME -> {
                BasicText(T("{0} · Durchlauf {1} von {2}", T(schritt.name), k.durchlaufNummer + 1, e.kalibDurchlaeufe), style = grau)
                KalibBildGross(schritt.bild)
                BasicText("$sekunden", style = weiss.copy(fontSize = 40.sp, color = GRUEN))
                BasicText(
                    if (sturz) T("stärkster Stoß: {0} g", "%.1f".format(k.maxG))
                    else T("Stärke: {0}", "%.1f".format(k.staerke)),
                    style = weiss
                )
            }

            KalibStufe.PAUSE -> {
                BasicText(T("Pause – gleich Durchlauf {0} von {1}", k.durchlaufNummer + 2, e.kalibDurchlaeufe), style = grau)
                BasicText("$sekunden", style = weiss.copy(fontSize = 40.sp, color = ORANGE))
                laeufeJetzt.lastOrNull()?.let {
                    BasicText(T("Durchlauf {0}: {1}", laeufeJetzt.size, durchlaufText(it)), style = weiss.copy(fontSize = 12.sp))
                }
                KalibBildGross(schritt.bild)
            }

            KalibStufe.SCHRITT_FERTIG -> {
                BasicText(T("{0} – fertig", T(schritt.name)), style = weiss.copy(fontSize = 17.sp))
                Spacer(Modifier.height(4.dp))
                laeufeJetzt.forEachIndexed { i, d ->
                    val zuSchwach = sturz && schritt.soll && d.max < STURZ_MIN_G
                    BasicText(
                        "${i + 1}) " + durchlaufText(d) + if (zuSchwach) " ⚠ " + T("zu schwach") else "",
                        style = weiss.copy(fontSize = 12.sp, color = if (zuSchwach) ORANGE else Color.White)
                    )
                }
                Spacer(Modifier.height(4.dp))
                BasicText(zusammenfassung(laeufeJetzt), style = weiss.copy(fontSize = 12.sp, color = GRUEN))
                Spacer(Modifier.height(8.dp))
                Knopf(if (schrittNummer < schritte.size - 1) T("Weiter") else T("Auswerten"), GRUEN) { k.uebernehmen() }
                Spacer(Modifier.height(4.dp))
                MiniKnopf(T("Schritt wiederholen"), Color.DarkGray) { k.wiederholen() }
            }

            KalibStufe.ERGEBNIS -> when (k.art) {
                KalibArt.STURZ -> SturzErgebnis()
                KalibArt.ANFALL -> AnfallErgebnis()
                KalibArt.AKTIVITAET -> {
                    BasicText(T("Gespeichert: {0} Beispiele für „{1}“", k.laeufe.lastOrNull()?.size ?: 0, T(k.aktivName)), style = weiss)
                    Spacer(Modifier.height(8.dp))
                    Knopf(T("Fertig"), GRUEN) { kalibrierungSchliessen() }
                }
            }
        }
    }

    /** Animiertes Anleitungs-Bild über die ganze Breite (bis an den Displayrand, wie bei Samsung). */
    @Composable
    private fun KalibBildGross(bild: Bild) {
        KalibAnimation(
            bild,
            hinweis = if (bild == Bild.ZITTERN || bild == Bild.SITZEN || bild == Bild.LIEGEN) T("Anfall nachstellen") else "",
            modifier = Modifier.layout { messbar, grenzen ->
                val rand = 24.dp.roundToPx()
                val breite = grenzen.maxWidth + 2 * rand
                val p = messbar.measure(grenzen.copy(minWidth = breite, maxWidth = breite))
                layout(grenzen.maxWidth, p.height) { p.place(-rand, 0) }
            }
        )
    }

    /** Ein Durchlauf als kurze Zeile. */
    private fun durchlaufText(d: Durchlauf): String =
        if (Kalibrator.art == KalibArt.STURZ) "%.1f g".format(d.max)
        else "Ø %.1f · Max %.1f · %.1f Hz".format(d.mittel, d.max, d.hz)

    /** Zusammenfassung mehrerer Durchläufe: Mittelwert ± Streuung. */
    private fun zusammenfassung(l: List<Durchlauf>): String {
        if (l.isEmpty()) return ""
        return if (Kalibrator.art == KalibArt.STURZ) {
            val g = l.map { it.max }
            T("Ø {0} ± {1} g · stärkster {2} g", "%.1f".format(mittelwert(g)), "%.1f".format(streuung(g)), "%.1f".format(g.max()))
        } else {
            val m = l.map { it.mittel }
            val hz = l.map { it.hz }
            T("Ø {0} ± {1} · {2} ± {3} Hz", "%.1f".format(mittelwert(m)), "%.1f".format(streuung(m)),
                "%.1f".format(mittelwert(hz)), "%.1f".format(streuung(hz)))
        }
    }

    @Composable
    private fun AnfallErgebnis() {
        val e = einstellungen
        BasicText(T("Kalibrierung fertig"), style = weiss.copy(fontSize = 18.sp))
        Spacer(Modifier.height(6.dp))
        val schritte = Kalibrator.schritte
        schritte.forEachIndexed { i, s ->
            val l = Kalibrator.laeufe.getOrNull(i) ?: return@forEachIndexed
            BasicText(T(s.name), style = weiss)
            BasicText(zusammenfassung(l), style = grau)
            Spacer(Modifier.height(4.dp))
        }
        val weg = Kalibrator.weggelassen()
        if (weg.isNotEmpty()) {
            BasicText(T("Aus der Aktivitäten-Liste übernommen: {0}", weg.joinToString(", ") { T(it) }), style = grau.copy(fontSize = 10.sp))
        }
        // Passt die eingestellte Grenze zu den Messungen? (weggelassene Schritte: Werte aus der Bibliothek)
        val zitternNr = schritte.indexOfFirst { istAnfallSchritt(it.name) }.coerceAtLeast(0)
        val alltag = maxOf((0 until zitternNr).mapNotNull { Kalibrator.laeufe.getOrNull(it) }.flatten().maxOfOrNull { it.mittel } ?: 0f,
            Kalibrator.alltagAusBibliothek())
        val zittern = Kalibrator.laeufe.getOrNull(zitternNr).orEmpty()
        val zitternAb = zittern.minOfOrNull { it.mittel } ?: 0f
        val zitternHz = mittelwert(zittern.map { it.hz })
        val g = e.schwelleStaerke
        val ok = alltag < g && zitternAb >= g
        // Vorschlag: näher am Alltag als am nachgestellten Anfall (lieber empfindlicher)
        val vorschlag = if (zitternAb > alltag) (alltag + (zitternAb - alltag) * 0.4f).roundToInt().coerceIn(1, 60).toFloat() else 0f
        if (vorschlag > 0f && vorschlag != g) {
            MiniKnopf(T("Grenze {0} übernehmen", "%.0f".format(vorschlag)), GRUEN) {
                e.schwelleStaerke = vorschlag
                Protokoll.schreiben(this, T("Stärke-Grenze aus der Kalibrierung übernommen: {0} (vorher {1})",
                    "%.0f".format(vorschlag), "%.0f".format(g)), Art.SYSTEM)
            }
            Spacer(Modifier.height(4.dp))
        }
        BasicText(
            if (ok) T("✓ Grenze {0} liegt zwischen Alltag (bis {1}) und Anfall (ab {2})",
                "%.0f".format(g), "%.1f".format(alltag), "%.1f".format(zitternAb))
            else T("⚠ Grenze {0} passt nicht: Alltag bis {1}, Anfall ab {2}",
                "%.0f".format(g), "%.1f".format(alltag), "%.1f".format(zitternAb)),
            style = grau.copy(fontSize = 11.sp, color = if (ok) GRUEN else ORANGE)
        )
        if (zittern.isNotEmpty() && (zitternHz < e.rhythmusMinHz || zitternHz > e.rhythmusMaxHz)) {
            BasicText(
                T("⚠ Rhythmus beim nachgestellten Anfall {0} Hz liegt außerhalb {1}–{2} Hz",
                    "%.1f".format(zitternHz), "%.1f".format(e.rhythmusMinHz), "%.1f".format(e.rhythmusMaxHz)),
                style = grau.copy(fontSize = 11.sp, color = ORANGE)
            )
        }
        Spacer(Modifier.height(8.dp))
        Knopf(T("Fertig"), GRUEN) { kalibrierungSchliessen() }
        Spacer(Modifier.height(4.dp))
        MiniKnopf(T("Neu kalibrieren"), Color.DarkGray) { kalibrierungOeffnen(KalibArt.ANFALL, kalibZurueck) }
    }

    @Composable
    private fun SturzErgebnis() {
        val e = einstellungen
        val (a, f) = Kalibrator.sturzAuswertung()
        BasicText(T("Ergebnis"), style = weiss.copy(fontSize = 17.sp))
        Spacer(Modifier.height(4.dp))
        STURZ_SCHRITTE.forEachIndexed { i, s ->
            val l = Kalibrator.laeufe.getOrNull(i) ?: return@forEachIndexed
            BasicText(T(s.name) + ": " + l.joinToString(" / ") { "%.1f".format(it.max) } + " g", style = weiss.copy(fontSize = 12.sp))
        }
        Spacer(Modifier.height(4.dp))
        BasicText(T("Alltag: {0} g · Sturz: {1} g", "%.1f".format(a), "%.1f".format(f)), style = weiss)
        Spacer(Modifier.height(6.dp))
        if (f >= STURZ_MIN_G) {
            val grenze = e.sturzSchwelleG(1, f)
            BasicText(T("Grenze bei „Mittel“: {0} g", "%.1f".format(grenze)), style = grau)
            BasicText(T("aus dem schwächsten Sturz – so wird auch ein leichterer Sturz erkannt"), style = grau.copy(fontSize = 10.sp))
            if (a > grenze) {
                BasicText(
                    T("Alltagsstöße erreichen die Grenze auch – sie werden durch „danach ruhig + Lage geändert“ herausgefiltert."),
                    style = grau.copy(fontSize = 10.sp)
                )
            }
            Spacer(Modifier.height(8.dp))
            Knopf(T("Übernehmen"), GRUEN) { Kalibrator.sturzUebernehmen(); phase = Phase.EINST_STURZ }
        } else {
            BasicText(
                T("Kein deutlicher Aufprall gemessen – bitte wiederholen."),
                style = weiss.copy(fontSize = 12.sp, color = ORANGE)
            )
        }
        Spacer(Modifier.height(6.dp))
        MiniKnopf(T("Wiederholen"), Color.DarkGray) { kalibrierungOeffnen(KalibArt.STURZ, kalibZurueck) }
        Spacer(Modifier.height(4.dp))
        MiniKnopf(T("Abbrechen"), Color.DarkGray) { kalibrierungSchliessen() }
    }

    /** Wohin „Zurück“ von den Anfallsarten führt (Menü beim ersten Start, sonst Einstellungen). */
    private var anfallsartenZurueck by mutableStateOf(Phase.EINSTELLUNGEN)
    /** Anfallsarten nach Beschreibung statt nach Name zeigen. */
    private var anfallsartNachSymptom by mutableStateOf(false)

    /** „Meine Anfallsarten“: Auswahl nach Name oder Beschreibung, Hinweise, empfohlene Einstellungen. */
    @Composable
    private fun AnfallsartenSeite() {
        val e = einstellungen
        val gewaehlt = e.anfallsarten
        BasicText(T("Meine Anfallsarten"), style = weiss.copy(fontSize = 18.sp))
        Spacer(Modifier.height(4.dp))
        BasicText(T("Was passiert bei deinen Anfällen? Mehrere möglich."), style = grau.copy(fontSize = 11.sp))
        Spacer(Modifier.height(6.dp))
        Auswahl(T("Anzeigen"), if (anfallsartNachSymptom) T("nach Beschreibung") else T("nach Name"), "") {
            anfallsartNachSymptom = !anfallsartNachSymptom
        }
        for (a in Anfallsarten.ALLE) {
            val an = a.id in gewaehlt
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (an) Color(0xFF1B3A1D) else FELD)
                    .clickable {
                        e.anfallsarten = Anfallsarten.umschalten(gewaehlt, a.id)
                        e.anfallsartGefragt = true
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicText(if (an) "☑" else "☐", style = weiss.copy(fontSize = 16.sp, color = if (an) GRUEN else Color.LightGray))
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    if (anfallsartNachSymptom) {
                        BasicText(T(a.symptome), style = weiss.copy(fontSize = 12.sp, textAlign = TextAlign.Start))
                        BasicText(T(a.name), style = grau.copy(fontSize = 10.sp, textAlign = TextAlign.Start))
                    } else {
                        BasicText(T(a.name), style = weiss.copy(fontSize = 13.sp, textAlign = TextAlign.Start))
                    }
                    if (an) BasicText(T(a.hinweis), style = grau.copy(fontSize = 10.sp, textAlign = TextAlign.Start, color = ORANGE))
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        // Erkennung je Anfallsart: „Allgemein“ läuft immer, gewählte Arten mit eigenem Erkenner zusätzlich
        Spacer(Modifier.height(6.dp))
        BasicText(T("Erkennung je Anfallsart"), style = weiss.copy(fontSize = 14.sp))
        BasicText(T("Allgemein (läuft immer): {0}", e.erkenner(Anfallsarten.ALLGEMEIN).kurz()), style = grau.copy(fontSize = 10.sp))
        for (id in Anfallsarten.MIT_ERKENNER.filter { it in gewaehlt }) {
            MenueZeile(T(Anfallsarten.art(id)?.name ?: id), e.erkenner(id).kurz()) {
                erkennerId = id; unterZurueck = Phase.EINST_ANFALLSARTEN; phase = Phase.EINST_ERKENNER
            }
        }
        if (Anfallsarten.PULS_ART in gewaehlt) {
            MenueZeile(T("Puls-Alarm"), pulsKurz(), warnung = !e.pulsDauerhaft) {
                unterZurueck = Phase.EINST_ANFALLSARTEN; phase = Phase.EINST_PULS
            }
        }
        val empf = Anfallsarten.empfehlungen(e, gewaehlt)
        if (empf.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            BasicText(T("Empfohlene Einstellungen"), style = weiss.copy(fontSize = 14.sp))
            for (x in empf) BasicText("• " + x.text, style = grau.copy(fontSize = 11.sp, textAlign = TextAlign.Start))
            Spacer(Modifier.height(4.dp))
            Knopf(T("Übernehmen"), GRUEN) { empf.forEach { it.anwenden() } }
        }
        Spacer(Modifier.height(6.dp))
        BasicText(T("Die genaue Anfallsart kennt deine Neurologin oder dein Neurologe."), style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(8.dp))
        Knopf(T("‹ Zurück"), Color.DarkGray) { e.anfallsartGefragt = true; phase = anfallsartenZurueck }
    }

    /** Wohin „Zurück“ von Erkenner- und Puls-Seite führt. */
    private var unterZurueck by mutableStateOf(Phase.EINSTELLUNGEN)
    /** Welcher Erkenner auf der Erkenner-Seite bearbeitet wird. */
    private var erkennerId by mutableStateOf("fm")

    /** Kurzfassung der Puls-Einstellungen. */
    private fun pulsKurz(): String {
        val e = einstellungen
        return (if (Waechter.pulsTest()) T("Test ohne Puls") + " · " else "") +
            (if (e.pulsDauerhaft) T("dauerhaft") else if (e.pulsStichprobeMin > 0) T("Ruhepuls alle {0} min", e.pulsStichprobeMin) else T("nur bei Verdacht")) +
            " · " + T("bestätigt ab +{0} %", e.pulsProzent) +
            (if (Waechter.ruhePuls > 0) " · " + T("Ruhe {0}", Waechter.ruhePuls) else "")
    }

    /** Eigener Erkenner einer Anfallsart (fokal motorisch, hyperkinetisch). */
    @Composable
    private fun ErkennerSeite(id: String) {
        val e = einstellungen
        val w = e.erkenner(id)
        fun setzen(n: ErkennerWerte) = e.erkennerSetzen(id, n)
        BasicText(T(Anfallsarten.art(id)?.name ?: id), style = weiss.copy(fontSize = 18.sp))
        BasicText(Anfallsarten.erkennerHinweis(id), style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(6.dp))
        Zahl(T("Stärke ab"), "%.0f".format(w.staerke),
            minus = { setzen(w.copy(staerke = w.staerke - 1f)) }, plus = { setzen(w.copy(staerke = w.staerke + 1f)) })
        Zahl(T("Rhythmus ab"), "%.1f Hz".format(w.hzMin),
            minus = { setzen(w.copy(hzMin = runde(w.hzMin - 0.5f))) },
            plus = { setzen(w.copy(hzMin = runde((w.hzMin + 0.5f).coerceAtMost(w.hzMax - 0.5f)))) })
        Zahl(T("Rhythmus bis"), "%.1f Hz".format(w.hzMax),
            minus = { setzen(w.copy(hzMax = runde((w.hzMax - 0.5f).coerceAtLeast(w.hzMin + 0.5f)))) },
            plus = { setzen(w.copy(hzMax = runde(w.hzMax + 0.5f))) })
        Zahl(T("Alarm nach"), "${w.alarmNach} s",
            minus = { setzen(w.copy(alarmNach = w.alarmNach - 1)) }, plus = { setzen(w.copy(alarmNach = w.alarmNach + 1)) })
        Schalter(T("Schritte als Filter"), w.schritte) { setzen(w.copy(schritte = it)) }
        if (w.schritte) Schalter(T("Schritt-Filter auch nachts"), w.schritteNachts) { setzen(w.copy(schritteNachts = it)) }
        Schalter(T("Aus Beispielen lernen"), w.lernen) { setzen(w.copy(lernen = it)) }
        Schalter(T("Puls bestätigt Anfall"), w.puls) { setzen(w.copy(puls = it)) }
        Spacer(Modifier.height(4.dp))
        Knopf(T("Empfehlung wiederherstellen"), Color.DarkGray) { setzen(Anfallsarten.standard(id)) }
        Spacer(Modifier.height(8.dp))
        Knopf(T("‹ Zurück"), Color.DarkGray) { phase = unterZurueck }
    }

    /** Puls: dauerhaft messen, Anstieg, Puls-Alarm (fokal mit Bewusstseinsstörung). */
    @Composable
    private fun PulsSeite() {
        val e = einstellungen
        BasicText(T("Puls"), style = weiss.copy(fontSize = 18.sp))
        Spacer(Modifier.height(6.dp))
        BasicText(
            if (Waechter.ruhePuls > 0) T("Ruhepuls: {0} bpm", Waechter.ruhePuls) else T("Ruhepuls: wird noch ermittelt (einige Minuten Ruhe)"),
            style = weiss.copy(fontSize = 12.sp)
        )
        Zahl(T("Ruhepuls messen alle"), if (e.pulsStichprobeMin == 0) T("aus") else "${e.pulsStichprobeMin} min",
            minus = { e.pulsStichprobeMin = (e.pulsStichprobeMin - 5).coerceAtLeast(0) },
            plus = { e.pulsStichprobeMin = (e.pulsStichprobeMin + 5).coerceAtMost(60) })
        BasicText(T("Kurzmessung (ca. 40 s), wenn die Uhr ruhig ist – kostet kaum Akku. Bei Verdacht und Alarm misst die Uhr immer."),
            style = grau.copy(fontSize = 10.sp))
        Zahl(T("Bestätigt ab"), "+${e.pulsProzent} %",
            minus = { e.pulsProzent = (e.pulsProzent - 5).coerceAtLeast(10) },
            plus = { e.pulsProzent = (e.pulsProzent + 5).coerceAtMost(50) })
        BasicText(T("„Puls bestätigt Anfall“: Puls so viel über dem Ruhepuls oder über 100 bpm (Studien: Anfall-Tachykardie ab 20 % bzw. 100 bpm)."),
            style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(4.dp))
        Schalter(T("Puls dauerhaft messen"), e.pulsDauerhaft) { e.pulsDauerhaft = it }
        BasicText(
            if (e.pulsDauerhaft) T("Kostet zusätzlich Akku (noch nicht gemessen). Nötig für den Puls-Alarm.")
            else T("Nur für den Puls-Alarm nötig (fokal mit Bewusstseinsstörung)."),
            style = (if (e.pulsDauerhaft) weiss.copy(color = ORANGE) else grau).copy(fontSize = 10.sp)
        )
        Spacer(Modifier.height(4.dp))
        if (Waechter.pulsTest()) {
            BasicText(T("Test ohne Puls bis {0}", java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY).format(java.util.Date(e.pulsTestBis))),
                style = weiss.copy(fontSize = 12.sp, color = ORANGE))
            Knopf(T("Test ohne Puls beenden"), Color.DarkGray) { e.pulsTestBis = 0L; Sync.einstellungenSenden(this@MainActivity) }
        } else {
            Knopf(T("Erkennung ohne Puls testen (1 h)"), Color.DarkGray) {
                e.pulsTestBis = System.currentTimeMillis() + Einstellungen.PULS_TEST_MIN * 60_000L; Sync.einstellungenSenden(this@MainActivity)
            }
        }
        BasicText(T("Zum Nachstellen: Der Puls ist dabei normal – so prüfst du nur die Bewegung. Endet nach 1 h von selbst."),
            style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(6.dp))
        BasicText(T("Puls-Alarm"), style = weiss.copy(fontSize = 14.sp))
        BasicText(
            if (Anfallsarten.PULS_ART in e.anfallsarten)
                T("Für „Fokal mit Bewusstseinsstörung“: Puls plötzlich erhöht, kaum Bewegung, vorher keine Schritte → Countdown. Wer reagiert, drückt „Mir geht's gut“.")
            else T("Nur aktiv, wenn „Fokal mit Bewusstseinsstörung“ gewählt ist."),
            style = grau.copy(fontSize = 10.sp)
        )
        if (Anfallsarten.PULS_ART in e.anfallsarten && !e.pulsDauerhaft)
            BasicText(T("⚠ Braucht „Puls dauerhaft messen“."), style = weiss.copy(fontSize = 11.sp, color = ORANGE))
        Zahl(T("Puls-Alarm ab"), "+${e.pulsAnstieg} bpm",
            minus = { e.pulsAnstieg = (e.pulsAnstieg - 5).coerceAtLeast(10) },
            plus = { e.pulsAnstieg = (e.pulsAnstieg + 5).coerceAtMost(60) })
        Zahl(T("Puls-Alarm nach"), "${e.pulsAlarmSekunden} s",
            minus = { e.pulsAlarmSekunden = (e.pulsAlarmSekunden - 5).coerceAtLeast(10) },
            plus = { e.pulsAlarmSekunden = (e.pulsAlarmSekunden + 5).coerceAtMost(120) })
        Zahl(T("Ohne Schritte seit"), "${e.pulsOhneSchritteMinuten} min",
            minus = { e.pulsOhneSchritteMinuten = (e.pulsOhneSchritteMinuten - 1).coerceAtLeast(1) },
            plus = { e.pulsOhneSchritteMinuten = (e.pulsOhneSchritteMinuten + 1).coerceAtMost(15) })
        BasicText(T("Nach Gehen oder Sport bleibt der Puls eine Weile hoch – so lange gibt es keinen Puls-Alarm."),
            style = grau.copy(fontSize = 10.sp))
        Knopf(T("Empfehlung wiederherstellen"), Color.DarkGray) { e.pulsZuruecksetzen() }
        Spacer(Modifier.height(8.dp))
        Knopf(T("‹ Zurück"), Color.DarkGray) { phase = unterZurueck }
    }

    /** Energiesparen: Wake-Lock, Abhol-Abstand, Erreichbarkeits-Prüfung, Messrate Sturz. */
    @Composable
    private fun AkkuSeite() {
        val e = einstellungen
        BasicText(T("Energiesparen"), style = weiss.copy(fontSize = 18.sp))
        Spacer(Modifier.height(8.dp))
        if (energiesparmodus) {
            BasicText(T("⚠ Energiesparmodus der Uhr ist an – Überwachung kann eingeschränkt sein"),
                style = weiss.copy(color = ORANGE, fontSize = 12.sp))
            Spacer(Modifier.height(6.dp))
        }
        Zahl(T("Messwerte abholen alle"), "${e.akkuAbholenSekunden} s",
            minus = { e.akkuAbholenSekunden = (e.akkuAbholenSekunden - 1).coerceAtLeast(1) },
            plus = { e.akkuAbholenSekunden = (e.akkuAbholenSekunden + 1).coerceAtMost(10) })
        if (!e.akkuWachHalten) {
            Zahl(T("Zeit-Wecker alle"), "${e.akkuWeckerSekunden} s",
                minus = { e.akkuWeckerSekunden = (e.akkuWeckerSekunden - 5).coerceAtLeast(10) },
                plus = { e.akkuWeckerSekunden = (e.akkuWeckerSekunden + 5).coerceAtMost(60) })
            BasicText(T("spätestens so oft wird die Uhr geweckt – so lange kann ein Alarm höchstens später kommen"),
                style = grau.copy(fontSize = 10.sp))
        }
        Zahl(T("Handy-Erreichbarkeit prüfen alle"), "${e.akkuErreichbarMinuten} min",
            minus = { e.akkuErreichbarMinuten = (e.akkuErreichbarMinuten - 1).coerceAtLeast(1) },
            plus = { e.akkuErreichbarMinuten = (e.akkuErreichbarMinuten + 1).coerceAtMost(15) })
        Auswahl(T("Messrate Sturzerkennung"), "${e.akkuSturzRate} / s",
            T("25 spart Akku – erst nach erfolgreichem Sturztest wählen")) {
            e.akkuSturzRate = if (e.akkuSturzRate == 50) 25 else 50
        }
        BasicText(
            T("Tipp: Energiesparmodus der Uhr aus lassen, Bluetooth zum Handy an lassen."),
            style = grau.copy(fontSize = 10.sp)
        )
        Spacer(Modifier.height(6.dp))
        Schalter(T("Pause, wenn nicht getragen"), e.pauseAbgenommen) { e.pauseAbgenommen = it }
        Schalter(T("Pause beim Laden"), e.pauseLaden) { e.pauseLaden = it }
        if (e.pauseAbgenommen) Zahl(T("Erinnern nach"), if (e.erinnernMinuten == 0) T("nie") else "${e.erinnernMinuten} min",
            minus = { e.erinnernMinuten = (e.erinnernMinuten - 15).coerceAtLeast(0) },
            plus = { e.erinnernMinuten = (e.erinnernMinuten + 15).coerceAtMost(120) })
        BasicText(T("Abgenommen (nach 5 s) oder am Ladegerät: keine Messung, kein Puls – geht von selbst weiter, sobald du die Uhr wieder trägst."),
            style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(6.dp))
        Knopf(T("Empfehlung wiederherstellen"), Color.DarkGray) { e.akkuZuruecksetzen() }
        Spacer(Modifier.height(10.dp))
        // Nur zur Fehlersuche – kostet viel Akku, daher unten und mit Warnung
        Schalter(T("Diagnose: Uhr ständig wach halten"), e.akkuWachHalten) { e.akkuWachHalten = it }
        BasicText(
            if (e.akkuWachHalten) T("⚠ An: Prozessor immer wach – kostet ca. 3 % Akku pro Stunde. Nur zur Fehlersuche.")
            else T("Aus (empfohlen): „Schlafen + Wecken“ – die Uhr schläft, der Sensor sammelt, Wecker holen die Werte ab."),
            style = (if (e.akkuWachHalten) weiss.copy(color = ORANGE) else grau).copy(fontSize = 10.sp)
        )
        Spacer(Modifier.height(10.dp))
        Knopf(T("‹ Zurück"), Color.DarkGray) { phase = Phase.EINSTELLUNGEN }
    }

    /** Einstellungen der Kalibrierung (gelten für Anfall und Sturz) + Einstieg in beide Kalibrierungen. */
    @Composable
    private fun AlltagWahlSeite() {
        BasicText(T("Alltag aufnehmen"), style = weiss.copy(fontSize = 18.sp))
        BasicText(T("Bewegung wählen und nachstellen – wird als „kein Anfall“ gelernt. Neue Namen am Handy anlegen."),
            style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(6.dp))
        Aktivitaeten.laden(this)
        for (n in Aktivitaeten.namen()) {
            MiniKnopf(T(n), Color.DarkGray) {
                kalibZurueck = Phase.EINST_KALIB
                Kalibrator.aufnehmen(this@MainActivity, n, handy = false)
                phase = Phase.KALIB
            }
            Spacer(Modifier.height(3.dp))
        }
    }

    @Composable
    private fun KalibEinstellungenSeite() {
        val e = einstellungen
        BasicText(T("Kalibrierung"), style = weiss.copy(fontSize = 18.sp))
        Spacer(Modifier.height(8.dp))
        Zahl(T("Durchläufe"), "${e.kalibDurchlaeufe}",
            minus = { e.kalibDurchlaeufe = (e.kalibDurchlaeufe - 1).coerceAtLeast(1) },
            plus = { e.kalibDurchlaeufe = (e.kalibDurchlaeufe + 1).coerceAtMost(5) })
        Zahl(T("Dauer je Durchlauf"), "${e.kalibDauerSekunden} s",
            minus = { e.kalibDauerSekunden = (e.kalibDauerSekunden - if (e.kalibDauerSekunden > 30) 15 else 5).coerceAtLeast(5) },
            plus = { e.kalibDauerSekunden = (e.kalibDauerSekunden + if (e.kalibDauerSekunden >= 30) 15 else 5).coerceAtMost(180) })
        Zahl(T("Pause dazwischen"), "${e.kalibPauseSekunden} s",
            minus = { e.kalibPauseSekunden = (e.kalibPauseSekunden - 1).coerceAtLeast(3) },
            plus = { e.kalibPauseSekunden = (e.kalibPauseSekunden + 1).coerceAtMost(30) })
        BasicText(
            T("Jeder Durchlauf wird einzeln gemessen. Piepton + Vibration bei Start und Ende."),
            style = grau.copy(fontSize = 10.sp)
        )
        Spacer(Modifier.height(6.dp))
        MenueZeile(T("Anfall kalibrieren"), anfallKurz().ifEmpty { T("Anfall nachstellen") }) {
            kalibrierungOeffnen(KalibArt.ANFALL, Phase.EINST_KALIB)
        }
        MenueZeile(T("Alltag aufnehmen (kein Anfall)"), T("Bewegung wählen und nachstellen")) { phase = Phase.ALLTAG_WAHL }
        MenueZeile(
            T("Sturz kalibrieren"),
            if (e.sturzKalibriert) T("Alltag {0} g · Sturz {1} g", "%.1f".format(e.sturzAlltagG), "%.1f".format(e.sturzFallG))
            else T("Klatschen · Tisch · Sturz")
        ) { kalibrierungOeffnen(KalibArt.STURZ, Phase.EINST_KALIB) }
        Knopf(T("Empfehlung wiederherstellen"), Color.DarkGray) { e.kalibrierungZuruecksetzen() }
        Spacer(Modifier.height(10.dp))
        Knopf(T("‹ Zurück"), Color.DarkGray) { phase = Phase.EINSTELLUNGEN }
    }

    /** Letzte gespeicherte Anfall-Kalibrierung kurz, z. B. „Ruhig 0 · Gehen 4 · …“ – leer, wenn noch nie kalibriert. */
    private fun anfallKurz(): String = try {
        val l = JSONArray(einstellungen.kalibAnfallJson)
        (0 until l.length()).joinToString(" · ") {
            val o = l.getJSONObject(it)
            "%s %.0f".format(T(o.getString("name")), o.getDouble("mittel"))
        }
    } catch (_: Exception) {
        ""
    }

    // ---------- Einstellungen ----------

    /** Übersicht: Bereiche mit kurzer Zusammenfassung – antippen zum Öffnen. */
    @Composable
    private fun EinstellungenSeite() {
        val e = einstellungen
        val anzahl = e.aktiveKontakte().size

        BasicText(T("Einstellungen"), style = weiss.copy(fontSize = 20.sp))
        Spacer(Modifier.height(10.dp))

        MenueZeile(
            T("Notfallkontakte"),
            if (anzahl == 0) T("Noch keine – bitte eintragen") else if (anzahl == 1) T("1 Kontakt") else T("{0} Kontakte", anzahl),
            warnung = anzahl == 0
        ) { phase = Phase.EINST_KONTAKTE }

        MenueZeile(
            T("Alarm"),
            listOfNotNull(
                if (e.ueberHandy) T("über Handy") else T("nur Uhr"),
                if (e.alleBenachrichtigen) T("alle") else T("bis jemand abnimmt"),
                "${e.countdownSekunden} s"
            ).joinToString(" · ")
        ) { phase = Phase.EINST_ALARM }

        MenueZeile(T("Meine Anfallsarten"), Anfallsarten.kurz(e.anfallsarten), warnung = e.anfallsarten.isEmpty()) {
            anfallsartenZurueck = Phase.EINSTELLUNGEN; phase = Phase.EINST_ANFALLSARTEN
        }

        MenueZeile(
            T("Erkennung"),
            T("Stärke {0} · {1}–{2} Hz · {3} s", "%.0f".format(e.schwelleStaerke),
                "%.1f".format(e.rhythmusMinHz), "%.1f".format(e.rhythmusMaxHz), e.alarmNachSekunden)
        ) { phase = Phase.EINST_ERKENNUNG }

        MenueZeile(T("Puls"), pulsKurz()) { unterZurueck = Phase.EINSTELLUNGEN; phase = Phase.EINST_PULS }

        val med = e.medikamente.size
        MenueZeile(T("Medikamente"),
            if (med == 0) T("Noch keine Medikamente") else if (med == 1) T("1 Medikament") else T("{0} Medikamente", med)
        ) { phase = Phase.MEDIKAMENTE }

        MenueZeile(
            T("Sturzerkennung"),
            if (!e.sturzAn) T("aus")
            else T("{0} · ab {1} g · {2}", e.sturzStufeName(), "%.1f".format(e.sturzSchwelleG()),
                if (e.sturzKalibriert) T("kalibriert") else T("Standard"))
        ) { phase = Phase.EINST_STURZ }

        MenueZeile(
            T("Kalibrierung"),
            T("{0} × {1} s · Pause {2} s", e.kalibDurchlaeufe, e.kalibDauerSekunden, e.kalibPauseSekunden)
        ) { phase = Phase.EINST_KALIB }

        MenueZeile(
            T("Energiesparen"),
            (if (e.akkuWachHalten) T("⚠ ständig wach") + " · " else "") +
                T("alle {0} s · {1} min · Sturz {2}/s", e.akkuAbholenSekunden, e.akkuErreichbarMinuten, e.akkuSturzRate),
            warnung = energiesparmodus || e.akkuWachHalten
        ) { phase = Phase.EINST_AKKU }

        // Sprache: "" = wie System, sonst feste Sprache – wird mit dem Handy abgeglichen
        val sprachen = listOf("") + Sprache.entries.map { it.code }
        Auswahl(
            T("Sprache"),
            if (e.sprache.isBlank()) T("Wie System ({0})", Sprache.system().anzeige) else I18n.aktuell.anzeige,
            T("antippen zum Wechseln")
        ) {
            e.sprache = sprachen[(sprachen.indexOf(e.sprache).coerceAtLeast(0) + 1) % sprachen.size]
            Sync.einstellungenSenden(this@MainActivity)
        }

        MenueZeile(T("Über EpiEye"), T("Kein Medizinprodukt · Lizenz")) { phase = Phase.UEBER }

        Spacer(Modifier.height(10.dp))
        Knopf(T("Fertig"), GRUEN) { phase = Phase.MENUE }
    }

    /** Kurzer Sicherheitshinweis nach jedem Neustart (ausführlich: Einstellungen › Über EpiEye und am Handy). */
    @Composable
    private fun HinweisKurz() {
        BasicText("⚠ " + T("Wichtiger Sicherheitshinweis"), style = weiss.copy(fontSize = 15.sp, color = ORANGE))
        Spacer(Modifier.height(8.dp))
        for (p in Sicherheitshinweis.KURZ) {
            BasicText(T(p), style = weiss.copy(fontSize = 13.sp))
            Spacer(Modifier.height(6.dp))
        }
        BasicText(T("Ausführlich: Einstellungen › Über EpiEye und am Handy"), style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(10.dp))
        Knopf(T("Verstanden"), GRUEN) {
            Sicherheitshinweis.bestaetigen(this@MainActivity)
            hinweisOk = true
        }
    }

    /** Über EpiEye: ausführlicher Hinweis, Version, Copyright, Lizenz. */
    @Composable
    private fun UeberSeite() {
        BasicText(T("Über EpiEye"), style = weiss.copy(fontSize = 18.sp))
        BasicText(T("Version {0}", Sicherheitshinweis.versionLang(this@MainActivity)), style = grau.copy(fontSize = 11.sp))
        Ueberschrift("⚠ " + T("Wichtiger Sicherheitshinweis"))
        for (p in Sicherheitshinweis.PUNKTE) {
            BasicText("• " + T(p), style = weiss.copy(fontSize = 12.sp, textAlign = TextAlign.Start))
            Spacer(Modifier.height(5.dp))
        }
        var immer by remember { mutableStateOf(Sicherheitshinweis.immerZeigen(this@MainActivity)) }
        Schalter(T("Bei jedem Start erinnern"), immer) {
            immer = it
            Sicherheitshinweis.immerZeigenSetzen(this@MainActivity, it)
            Sync.einstellungenSenden(this@MainActivity)   // auch am Handy übernehmen
        }
        BasicText(T("Aus = nur noch, wenn sich der Hinweis ändert."), style = grau.copy(fontSize = 10.sp))
        Ueberschrift(T("Lizenz"))
        BasicText(Sicherheitshinweis.COPYRIGHT, style = grau)
        BasicText(
            T("Freie Software unter der GNU General Public License v3. Du darfst sie nutzen, ändern und weitergeben – ohne jede Gewährleistung. Lizenztext: {0}", Sicherheitshinweis.LIZENZ_LINK),
            style = grau.copy(fontSize = 11.sp)
        )
        val am = Sicherheitshinweis.bestaetigtAm(this@MainActivity)
        if (am > 0) {
            Spacer(Modifier.height(4.dp))
            BasicText(
                T("Hinweis bestätigt am {0}", java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(am))),
                style = grau.copy(fontSize = 10.sp)
            )
        }
        Spacer(Modifier.height(10.dp))
        Knopf(T("Zurück"), Color.DarkGray) { phase = Phase.EINSTELLUNGEN }
    }

    /** Kompakte Liste: eine Zeile pro Kontakt. Antippen = bearbeiten. */
    @Composable
    private fun KontakteSeite() {
        val e = einstellungen

        BasicText(T("Notfallkontakte"), style = weiss.copy(fontSize = 18.sp))
        BasicText(T("in dieser Reihenfolge · antippen zum Ändern"), style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(8.dp))

        if (e.kontakte.isEmpty()) {
            BasicText(T("Noch keine Kontakte"), style = weiss.copy(color = ORANGE, fontSize = 13.sp))
            Spacer(Modifier.height(6.dp))
        }

        for (i in e.kontakte.indices) {
            val k = e.kontakte[i]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(FELD)
                    .clickable { kontaktBearbeiten(i) }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Nummer im Kreis = Position in der Reihenfolge
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(BLAU)
                        .padding(horizontal = 7.dp, vertical = 1.dp)
                ) {
                    BasicText("${i + 1}", style = weiss.copy(fontSize = 12.sp))
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp)
                ) {
                    BasicText(
                        k.name.ifBlank { T("(ohne Name)") },
                        style = weiss.copy(fontSize = 13.sp, textAlign = TextAlign.Start),
                        maxLines = 1
                    )
                    if (k.nummer.isBlank()) {
                        BasicText(T("Nummer fehlt"), style = grau.copy(color = ORANGE, fontSize = 11.sp, textAlign = TextAlign.Start))
                    } else {
                        BasicText(k.nummer, style = grau.copy(fontSize = 11.sp, textAlign = TextAlign.Start), maxLines = 1)
                    }
                }
                BasicText("›", style = grau.copy(fontSize = 18.sp))
            }
            Spacer(Modifier.height(5.dp))
        }

        if (e.kontakte.size < Einstellungen.MAX_KONTAKTE) {
            Spacer(Modifier.height(6.dp))
            Knopf(T("+ Hinzufügen"), BLAU) { kontaktAuswahlStarten(-1) }
        }
        Spacer(Modifier.height(8.dp))
        Knopf(T("‹ Zurück"), Color.DarkGray) { phase = Phase.EINSTELLUNGEN }
    }

    /** Ein Kontakt im Detail: ändern, verschieben, ersetzen, entfernen. */
    @Composable
    private fun KontaktSeite() {
        val e = einstellungen
        val i = bearbeitenIndex
        val k = e.kontakte.getOrNull(i)
        if (k == null) {
            phase = Phase.EINST_KONTAKTE
            return
        }

        BasicText(T("Kontakt {0} von {1}", i + 1, e.kontakte.size), style = grau)
        Spacer(Modifier.height(6.dp))
        Eingabe(k.name, T("Name")) { e.kontaktSetzen(i, k.copy(name = it)) }
        Spacer(Modifier.height(4.dp))
        Eingabe(k.nummer, "+49 …", telefon = true) { e.kontaktSetzen(i, k.copy(nummer = it)) }
        Spacer(Modifier.height(8.dp))

        // Reihenfolge ändern
        if (e.kontakte.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (i > 0) MiniKnopf(T("▲ früher"), Color.DarkGray) { e.kontaktNachVorne(i); bearbeitenIndex = i - 1 }
                if (i < e.kontakte.size - 1) MiniKnopf(T("▼ später"), Color.DarkGray) { e.kontaktNachHinten(i); bearbeitenIndex = i + 1 }
            }
            Spacer(Modifier.height(6.dp))
        }
        MiniKnopf(T("Aus Telefonbuch ersetzen"), BLAU) { kontaktAuswahlStarten(i) }
        Spacer(Modifier.height(6.dp))
        // SMS-Sprache dieses Kontakts ("" = wie System)
        val smsSprachen = listOf("") + Sprache.entries.map { it.code }
        Auswahl(
            T("SMS-Sprache"),
            if (k.sprache.isBlank()) T("Wie System ({0})", Sprache.system().anzeige) else k.smsSprache.anzeige,
            T("Sprache der Notfall-SMS an diesen Kontakt")
        ) {
            e.kontaktSetzen(i, k.copy(sprache = smsSprachen[(smsSprachen.indexOf(k.sprache).coerceAtLeast(0) + 1) % smsSprachen.size]))
        }
        Spacer(Modifier.height(10.dp))

        // Entfernen mit Sicherheitsabfrage
        if (!loeschenFragen) {
            Knopf(T("Entfernen"), ROT) { loeschenFragen = true }
        } else {
            BasicText(T("{0} wirklich entfernen?", k.anzeige.ifBlank { T("Kontakt") }), style = weiss.copy(fontSize = 12.sp))
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniKnopf(T("Ja, entfernen"), ROT) {
                    e.kontaktEntfernen(i)
                    loeschenFragen = false
                    phase = Phase.EINST_KONTAKTE
                }
                MiniKnopf(T("Nein"), Color.DarkGray) { loeschenFragen = false }
            }
        }
        Spacer(Modifier.height(10.dp))
        Knopf(T("Fertig"), GRUEN) { kontaktFertig() }
    }

    @Composable
    private fun AlarmSeite() {
        val e = einstellungen

        BasicText(T("Alarm"), style = weiss.copy(fontSize = 18.sp))
        Spacer(Modifier.height(8.dp))

        BasicText(T("Dein Name (für die SMS)"), style = grau)
        Eingabe(e.name, T("z. B. Max")) { e.name = it }
        Spacer(Modifier.height(8.dp))

        // Reihenfolge wie im Ernstfall: Countdown → wer/wie → SMS → Anrufe → niemand erreicht
        Gruppe(T("Countdown"))
        Zahl(T("Countdown"), "${e.countdownSekunden} s",
            minus = { e.countdownSekunden = (e.countdownSekunden - 5).coerceAtLeast(5) },
            plus = { e.countdownSekunden = (e.countdownSekunden + 5).coerceAtMost(120) })
        Auswahl(T("Ton im Countdown"), Klang.NAMEN[e.countdownKlang.coerceIn(0, Klang.NAMEN.size - 1)],
            if (Klang.stumm(this@MainActivity)) T("⚠ Wecker-Lautstärke der Uhr ist 0") else T("antippen: nächster Ton (wird vorgespielt)")) {
            e.countdownKlang = (e.countdownKlang + 1) % Klang.NAMEN.size
            Klang.spielen(this@MainActivity, e.countdownKlang)
        }

        Gruppe(T("Benachrichtigen"))
        Auswahl(
            titel = T("Benachrichtigen"),
            wert = if (e.alleBenachrichtigen) T("Alle Kontakte") else T("Bis jemand abnimmt"),
            erklaerung = if (e.alleBenachrichtigen)
                T("Alle bekommen sofort die SMS und werden nacheinander angerufen.")
            else
                T("Erst SMS, dann Anruf – Kontakt für Kontakt. Schluss, sobald jemand abnimmt.")
        ) { e.alleBenachrichtigen = !e.alleBenachrichtigen }
        Schalter(T("Über Handy (wenn erreichbar)"), e.ueberHandy) { e.ueberHandy = it }

        Gruppe(T("SMS"))
        Schalter(T("SMS mit Standort"), e.smsSenden) { e.smsSenden = it }
        if (e.smsSenden) {
            Schalter(T("Puls in Notfall-SMS"), e.pulsInSms) { e.pulsInSms = it }
            BasicText(
                T("Letzter gemessener Puls in der Alarm-SMS (in der Sprache des Kontakts). Bei starkem Zittern oft ungenau."),
                style = grau.copy(fontSize = 10.sp)
            )
            BasicText(T("Medikamentenliste: unter Medikamente"), style = grau.copy(fontSize = 10.sp))
            Spacer(Modifier.height(4.dp))
        }

        Gruppe(T("Anrufe"))
        Schalter(T("Anrufen"), e.anrufen) { e.anrufen = it }
        if (e.anrufen) {
            Zahl(T("Klingeldauer"), "${e.klingelSekunden} s",
                minus = { e.klingelSekunden = (e.klingelSekunden - 5).coerceAtLeast(10) },
                plus = { e.klingelSekunden = (e.klingelSekunden + 5).coerceAtMost(60) })
            Zahl(T("Anrufrunden"), "${e.anrufRunden}",
                minus = { e.anrufRunden = (e.anrufRunden - 1).coerceAtLeast(1) },
                plus = { e.anrufRunden = (e.anrufRunden + 1).coerceAtMost(5) })
            BasicText(
                T("ab Wählen – danach wird aufgelegt und der Nächste angerufen. Kürzer einstellen als die Mailbox deiner Kontakte."),
                style = grau.copy(fontSize = 10.sp)
            )
            Spacer(Modifier.height(4.dp))
        }
        if (e.anrufen && e.smsSenden && !e.alleBenachrichtigen) {
            Zahl(T("Warten auf SMS"), "${e.smsWarteSekunden} s",
                minus = { e.smsWarteSekunden = (e.smsWarteSekunden - 5).coerceAtLeast(0) },
                plus = { e.smsWarteSekunden = (e.smsWarteSekunden + 5).coerceAtMost(30) })
            BasicText(
                T("vor jedem Anruf: wartet, bis die SMS zugestellt ist – höchstens so lange. 0 = sofort anrufen."),
                style = grau.copy(fontSize = 10.sp)
            )
            Spacer(Modifier.height(4.dp))
        }

        Gruppe(T("Niemand erreicht"))
        Schalter(T("Alarmton, wenn niemand erreicht"), e.alarmTon) { e.alarmTon = it }
        BasicText(
            T("Geht keine SMS raus und nimmt niemand ab: lauter Ton + Vibration, damit jemand in der Nähe hilft."),
            style = grau.copy(fontSize = 10.sp)
        )

        Spacer(Modifier.height(10.dp))
        Knopf(T("‹ Zurück"), Color.DarkGray) { phase = Phase.EINSTELLUNGEN }
    }

    @Composable
    private fun ErkennungSeite() {
        val e = einstellungen

        BasicText(T("Erkennung"), style = weiss.copy(fontSize = 18.sp))
        BasicText(T("Allgemein (tonisch-klonisch) – läuft immer. Eigene Werte je Anfallsart unter „Meine Anfallsarten“."),
            style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(8.dp))

        // Kalibrierung: misst deine typischen Bewegungen als Grundlage für die Grenzwerte
        val letzte = anfallKurz()
        MenueZeile(
            if (letzte.isEmpty()) T("Kalibrieren") else T("Neu kalibrieren"),
            if (letzte.isEmpty()) T("Anfall nachstellen ({0} × {1} s)", e.kalibDurchlaeufe, e.kalibDauerSekunden)
            else T("Letzte Messung: {0}", letzte)
        ) { kalibrierungOeffnen(KalibArt.ANFALL, Phase.EINST_ERKENNUNG) }

        BasicText(T("Grenzwerte – nur ändern, wenn es Fehlalarme gibt oder Anfälle übersehen werden."), style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(6.dp))

        Zahl(T("Stärke ab"), "%.0f".format(e.schwelleStaerke),
            minus = { e.schwelleStaerke = (e.schwelleStaerke - 1f).coerceAtLeast(1f) },
            plus = { e.schwelleStaerke = (e.schwelleStaerke + 1f).coerceAtMost(60f) })
        Zahl(T("Rhythmus ab"), "%.1f Hz".format(e.rhythmusMinHz),
            minus = { e.rhythmusMinHz = runde((e.rhythmusMinHz - 0.5f).coerceAtLeast(0.5f)) },
            plus = { e.rhythmusMinHz = runde((e.rhythmusMinHz + 0.5f).coerceAtMost(e.rhythmusMaxHz - 0.5f)) })
        Zahl(T("Rhythmus bis"), "%.1f Hz".format(e.rhythmusMaxHz),
            minus = { e.rhythmusMaxHz = runde((e.rhythmusMaxHz - 0.5f).coerceAtLeast(e.rhythmusMinHz + 0.5f)) },
            plus = { e.rhythmusMaxHz = runde((e.rhythmusMaxHz + 0.5f).coerceAtMost(15f)) })
        Schalter(T("Zuck-Erkennung"), e.zuckenAn) { e.zuckenAn = it }
        BasicText(T("Schwächer als die Grenze, aber harte Einzelstöße mit Pausen – so sehen echte Anfälle aus."),
            style = grau.copy(fontSize = 10.sp))
        if (e.zuckenAn) {
            Zahl(T("Zucken: Stärke ab"), "%.1f".format(e.zuckStaerke),
                minus = { e.zuckStaerke = runde((e.zuckStaerke - 0.5f).coerceAtLeast(1f)) },
                plus = { e.zuckStaerke = runde((e.zuckStaerke + 0.5f).coerceAtMost(30f)) })
            Zahl(T("Zucken: Rhythmus ab"), "%.1f Hz".format(e.zuckHzMin),
                minus = { e.zuckHzMin = runde((e.zuckHzMin - 0.5f).coerceAtLeast(0.5f)) },
                plus = { e.zuckHzMin = runde((e.zuckHzMin + 0.5f).coerceAtMost(e.zuckHzMax - 0.5f)) })
            Zahl(T("Zucken: Rhythmus bis"), "%.1f Hz".format(e.zuckHzMax),
                minus = { e.zuckHzMax = runde((e.zuckHzMax - 0.5f).coerceAtLeast(e.zuckHzMin + 0.5f)) },
                plus = { e.zuckHzMax = runde((e.zuckHzMax + 0.5f).coerceAtMost(12f)) })
            Zahl(T("Zucken: Spitzigkeit ab"), "%.1f".format(e.zuckSpitz),
                minus = { e.zuckSpitz = (Math.round((e.zuckSpitz - 0.1f) * 10f) / 10f).coerceAtLeast(1.5f) },
                plus = { e.zuckSpitz = (Math.round((e.zuckSpitz + 0.1f) * 10f) / 10f).coerceAtMost(8f) })
        }
        Schalter(T("Schritte als Filter"), e.schritteFiltern) { e.schritteFiltern = it }
        BasicText(T("Zählt die Uhr gerade Schritte und ist der Rhythmus langsam (bis {0} Hz), ist es Gehen – kein Verdacht.", "%.1f".format(SCHRITT_HZ_MAX)),
            style = grau.copy(fontSize = 10.sp))
        if (e.schritteFiltern) Schalter(T("Schritt-Filter auch nachts"), e.schritteNachts) { e.schritteNachts = it }
        Zahl(T("Nacht von"), "${e.nachtVon}:00",
            minus = { e.nachtVon = (e.nachtVon + 23) % 24 }, plus = { e.nachtVon = (e.nachtVon + 1) % 24 })
        Zahl(T("Nacht bis"), "${e.nachtBis}:00",
            minus = { e.nachtBis = (e.nachtBis + 23) % 24 }, plus = { e.nachtBis = (e.nachtBis + 1) % 24 })
        Spacer(Modifier.height(6.dp))
        Schalter(T("Stille danach prüfen"), e.stilleDanach) { e.stilleDanach = it }
        if (e.stilleDanach) Zahl(T("Stille"), "${e.stilleSekunden} s",
            minus = { e.stilleSekunden = (e.stilleSekunden - 5).coerceAtLeast(10) },
            plus = { e.stilleSekunden = (e.stilleSekunden + 5).coerceAtMost(60) })
        BasicText(T("Hat das Lernen einen Verdacht zurückgehalten und liegt der Arm danach still (wie nach einem Anfall) → „Alles ok?“."),
            style = grau.copy(fontSize = 10.sp))
        Schalter(T("Ansprech-Test „Alles ok?“"), e.ansprechTest) { e.ansprechTest = it }
        if (e.ansprechTest) Zahl(T("Zeit zum Antippen"), "${e.ansprechSekunden} s",
            minus = { e.ansprechSekunden = (e.ansprechSekunden - 5).coerceAtLeast(5) },
            plus = { e.ansprechSekunden = (e.ansprechSekunden + 5).coerceAtMost(60) })
        BasicText(T("Vor Alarmen ohne eindeutige Bewegung (Puls-Alarm, Stille danach) erst sanft vibrieren – ohne Antippen folgt der Countdown."),
            style = grau.copy(fontSize = 10.sp))
        Zahl(T("Alarm nach"), "${e.alarmNachSekunden} s",
            minus = { e.alarmNachSekunden = (e.alarmNachSekunden - 1).coerceAtLeast(3) },
            plus = { e.alarmNachSekunden = (e.alarmNachSekunden + 1).coerceAtMost(60) })
        Schalter(T("Puls bestätigt Anfall"), e.pulsBestaetigt) { e.pulsBestaetigt = it }
        BasicText(T("Ist der Puls deutlich erhöht, hält das Lernen den Alarm nicht zurück."), style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(6.dp))
        Schalter(T("Aus Beispielen lernen"), e.lernenAn) { e.lernenAn = it }
        if (e.lernenAn) {
            Zahl(T("Beispiele mindestens"), "${e.lernenMinBeispiele}",
                minus = { e.lernenMinBeispiele = (e.lernenMinBeispiele - 1).coerceAtLeast(1) },
                plus = { e.lernenMinBeispiele = (e.lernenMinBeispiele + 1).coerceAtMost(10) })
            Zahl(T("Unregelmäßig ab"), "%.2f".format(e.lernUnregel / 100f),
                minus = { e.lernUnregel = (e.lernUnregel - 2).coerceAtLeast(20) },
                plus = { e.lernUnregel = (e.lernUnregel + 2).coerceAtMost(100) })
            BasicText(T("So unregelmäßige Bewegung (Stöße schwanken stark wie beim Anfall) hält das Lernen nie zurück. Gemessen: Anfälle 0,43–1,04, Klatschen/Gehen/Putzen unter 0,40."),
                style = grau.copy(fontSize = 10.sp))
            Zahl(T("Immer Alarm nach"), "${e.immerAlarmNachSekunden} s",
                minus = { e.immerAlarmNachSekunden = (e.immerAlarmNachSekunden - 5).coerceAtLeast(10) },
                plus = { e.immerAlarmNachSekunden = (e.immerAlarmNachSekunden + 5).coerceAtMost(120) })
            BasicText(T("Ähnelt ein Verdacht klar einer benannten Aktivität, kommt (noch) kein Alarm. Sehr stark oder so lange → immer Alarm."),
                style = grau.copy(fontSize = 10.sp))
            Aktivitaeten.laden(this)
            for (w in Aktivitaeten.widersprueche()) BasicText("⚠ $w", style = grau.copy(fontSize = 10.sp, color = ORANGE))
        }
        // Eigene Anfall-Profile: Lagen, in denen Anfälle kommen → dort niedrigere Grenze (bearbeiten am Handy)
        Aktivitaeten.laden(this)
        if (Aktivitaeten.profile.isNotEmpty()) {
            BasicText(T("Anfall-Profile"), style = weiss.copy(fontSize = 13.sp))
            for (p in Aktivitaeten.profile) {
                BasicText("${if (p.an) "●" else "○"} ${p.name} · ${p.prozent} %" + if (p.lage == null) " · " + T("Lage fehlt") else "",
                    style = grau.copy(fontSize = 11.sp, color = if (p.lage == null) ORANGE else Color.LightGray))
                MiniKnopf(T("Lage jetzt aufnehmen"), Color.DarkGray) { Aktivitaeten.profilLageAufnehmen(this, p.id) }
                Spacer(Modifier.height(3.dp))
            }
        }
        Auswahl(T("Uhr am Arm"), when (e.uhrArm) { "L" -> T("links"); "R" -> T("rechts"); else -> "–" },
            T("nur zur Information – wird bei Beispielen mitgespeichert")) {
            e.uhrArm = when (e.uhrArm) { "" -> "L"; "L" -> "R"; else -> "" }
        }
        Zahl(T("Messwerte aufheben"), "${e.aufzeichnungStunden} h",
            minus = { e.aufzeichnungStunden = (e.aufzeichnungStunden - 6).coerceAtLeast(6) },
            plus = { e.aufzeichnungStunden = (e.aufzeichnungStunden + 6).coerceAtMost(168) })
        BasicText(T("Ein Wert je Sekunde – zum Benennen von Fehlalarmen, Nachtragen verpasster Anfälle und Lernen."),
            style = grau.copy(fontSize = 10.sp))
        Knopf(T("Empfehlung wiederherstellen"), Color.DarkGray) { e.erkennungZuruecksetzen() }

        Spacer(Modifier.height(10.dp))
        Knopf(T("‹ Zurück"), Color.DarkGray) { phase = Phase.EINSTELLUNGEN }
    }

    // =====================================================================
    // Medikamente
    // =====================================================================

    /** Wird hochgezählt, damit die Liste offener Einnahmen neu gelesen wird. */
    private var medStand by mutableIntStateOf(0)
    private var medBearbeitung by mutableStateOf<Medikament?>(null)
    private var medLoeschenFragen by mutableStateOf(false)

    @Composable
    private fun MedikamenteSeite() {
        val e = einstellungen
        BasicText(T("Medikamente"), style = weiss.copy(fontSize = 18.sp))
        BasicText(T("antippen zum Ändern"), style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(8.dp))
        if (e.medikamente.isEmpty()) {
            BasicText(T("Noch keine Medikamente"), style = weiss.copy(color = ORANGE, fontSize = 13.sp))
            Spacer(Modifier.height(6.dp))
        }
        for (m in e.medikamente) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(FELD)
                    .clickable { medBearbeitung = m; medLoeschenFragen = false; phase = Phase.MED_BEARBEITEN }
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                BasicText(
                    (if (m.ohneZeit) "📋 " else if (m.aktiv) "💊 " else "⏸ ") + m.name.ifBlank { T("(ohne Name)") },
                    style = weiss.copy(fontSize = 13.sp, textAlign = TextAlign.Start, color = if (m.aktiv) Color.White else Color.Gray),
                    maxLines = 1
                )
                BasicText(
                    listOf(m.zeitenText, m.tageText, m.hinweisLang(), if (m.ohneZeit) m.notiz else "")
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    style = grau.copy(fontSize = 11.sp, textAlign = TextAlign.Start)
                )
            }
            Spacer(Modifier.height(5.dp))
        }
        Spacer(Modifier.height(4.dp))
        Knopf(T("+ Hinzufügen")) { medBearbeitung = Medikament(name = ""); medLoeschenFragen = false; phase = Phase.MED_BEARBEITEN }

        Spacer(Modifier.height(10.dp))
        BasicText(T("Erinnern"), style = grau)
        Zahl(T("Später"), "${e.medSpaeterMinuten} min",
            minus = { e.medSpaeterMinuten = (e.medSpaeterMinuten - 5).coerceAtLeast(5) },
            plus = { e.medSpaeterMinuten = (e.medSpaeterMinuten + 5).coerceAtMost(60) })
        Zahl(T("Nachhaken nach"), "${e.medNachhakenMinuten} min",
            minus = { e.medNachhakenMinuten = (e.medNachhakenMinuten - 10).coerceAtLeast(10) },
            plus = { e.medNachhakenMinuten = (e.medNachhakenMinuten + 10).coerceAtMost(120) })
        Zahl(T("Nachhaken"), "${e.medNachhakenAnzahl}×",
            minus = { e.medNachhakenAnzahl = (e.medNachhakenAnzahl - 1).coerceAtLeast(0) },
            plus = { e.medNachhakenAnzahl = (e.medNachhakenAnzahl + 1).coerceAtMost(5) })
        BasicText(T("ohne Bestätigung danach: „verpasst“ im Protokoll"), style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(6.dp))
        Auswahl(T("Ton"), Klang.NAMEN[e.medKlang.coerceIn(0, Klang.NAMEN.size - 1)],
            if (Klang.stumm(this@MainActivity)) T("⚠ Wecker-Lautstärke der Uhr ist 0") else T("antippen: nächster Ton (wird vorgespielt)")) {
            e.medKlang = (e.medKlang + 1) % Klang.NAMEN.size
            Klang.spielen(this@MainActivity, e.medKlang)
        }
        Schalter(T("Liste in Notfall-SMS"), e.medikamenteInSms) { e.medikamenteInSms = it }
        Schalter(T("Verpasst → SMS"), e.medVerpasstSms) { e.medVerpasstSms = it }
        BasicText(T("an den 1. Notfallkontakt, wenn eine Einnahme als „verpasst“ gilt"),
            style = grau.copy(fontSize = 10.sp))
        BasicText(T("Beim Notruf bekommen die Kontakte eine extra SMS mit allen Medikamenten – Info für Helfer."),
            style = grau.copy(fontSize = 10.sp))
        Spacer(Modifier.height(10.dp))
        Knopf(T("‹ Zurück"), Color.DarkGray) { phase = Phase.EINSTELLUNGEN }
    }

    @Composable
    private fun MedBearbeitenSeite() {
        val m = medBearbeitung ?: run { phase = Phase.MEDIKAMENTE; return }
        val neu = einstellungen.medikamente.none { it.id == m.id }
        fun aendern(n: Medikament) { medBearbeitung = n }

        BasicText(if (neu) T("Neues Medikament") else T("Medikament"), style = weiss.copy(fontSize = 17.sp))
        Spacer(Modifier.height(6.dp))
        Eingabe(m.name, T("z. B. Levetiracetam 500 mg")) { aendern(m.copy(name = it)) }
        Spacer(Modifier.height(8.dp))

        BasicText(T("Uhrzeiten"), style = grau)
        m.zeiten.forEachIndexed { i, z ->
            ZeitWahl(z) { neueZeit -> aendern(m.copy(zeiten = m.zeiten.toMutableList().also { it[i] = neueZeit })) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MiniKnopf(T("+ Uhrzeit"), Color.DarkGray) {
                val letzte = m.zeiten.lastOrNull() ?: (8 * 60)
                aendern(m.copy(zeiten = m.zeiten + ((letzte + 12 * 60) % (24 * 60))))
            }
            if (m.zeiten.isNotEmpty()) MiniKnopf(T("− Uhrzeit"), Color.DarkGray) { aendern(m.copy(zeiten = m.zeiten.dropLast(1))) }
        }
        if (m.zeiten.isEmpty()) {
            BasicText(T("Ohne Uhrzeit: keine Erinnerung – nur gespeichert (z. B. bei Bedarf). Bedingung als Notiz eintragen."),
                style = grau.copy(fontSize = 10.sp))
        }
        Spacer(Modifier.height(6.dp))

        Auswahl(T("Einnahme"), T(Medikament.HINWEISE[m.hinweis]), T("antippen zum Ändern")) {
            aendern(m.copy(hinweis = (m.hinweis + 1) % Medikament.HINWEISE.size))
        }
        if (m.zeiten.isNotEmpty()) Auswahl(T("Tage"), m.tageText, T("täglich · Mo–Fr · Sa–So – einzelne Tage am Handy")) {
            aendern(m.copy(tage = when (m.tage) {
                Medikament.TAEGLICH -> 31
                31 -> 96
                else -> Medikament.TAEGLICH
            }))
        }
        Eingabe(m.notiz, if (m.zeiten.isEmpty()) T("z. B. wenn Blutdruck über 140") else T("Notiz (optional)")) { aendern(m.copy(notiz = it)) }
        Spacer(Modifier.height(4.dp))
        if (m.zeiten.isNotEmpty()) Schalter(T("Erinnerung aktiv"), m.aktiv) { aendern(m.copy(aktiv = it)) }

        Spacer(Modifier.height(8.dp))
        if (m.name.isBlank()) BasicText(T("Bitte einen Namen eingeben"), style = grau.copy(color = ORANGE))
        else Knopf(T("Speichern"), GRUEN) {
            einstellungen.medikamentSetzen(m)
            medBearbeitung = null
            phase = Phase.MEDIKAMENTE
        }
        if (!neu) {
            Spacer(Modifier.height(6.dp))
            if (!medLoeschenFragen) MiniKnopf(T("Entfernen"), ROT) { medLoeschenFragen = true }
            else {
                BasicText(T("Wirklich entfernen?"), style = weiss)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MiniKnopf(T("Ja, entfernen"), ROT) {
                        einstellungen.medikamentEntfernen(m.id)
                        medBearbeitung = null
                        phase = Phase.MEDIKAMENTE
                    }
                    MiniKnopf(T("Nein"), Color.DarkGray) { medLoeschenFragen = false }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Knopf(T("Abbrechen"), Color.DarkGray) { medBearbeitung = null; phase = Phase.MEDIKAMENTE }
    }

    /** Uhrzeit einstellen: Stunde ± 1, Minute ± 15. */
    @Composable
    private fun ZeitWahl(minuten: Int, onChange: (Int) -> Unit) {
        val tag = 24 * 60
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            KleinerKnopf("−") { onChange((minuten - 60 + tag) % tag) }
            BasicText("%02d".format(minuten / 60), style = weiss.copy(fontSize = 18.sp), modifier = Modifier.padding(horizontal = 4.dp))
            KleinerKnopf("+") { onChange((minuten + 60) % tag) }
            BasicText(":", style = weiss.copy(fontSize = 18.sp), modifier = Modifier.padding(horizontal = 3.dp))
            KleinerKnopf("−") { onChange((minuten - 15 + tag) % tag) }
            BasicText("%02d".format(minuten % 60), style = weiss.copy(fontSize = 18.sp), modifier = Modifier.padding(horizontal = 4.dp))
            KleinerKnopf("+") { onChange((minuten + 15) % tag) }
        }
    }

    /** Offene Einnahmen mit großen Knöpfen „Genommen“ / „Später“. */
    @Composable
    private fun MedErinnerungSeite() {
        val offen = remember(medStand) { MedPlaner.offene(this@MainActivity) }
        BasicText(T("💊 Einnahme"), style = weiss.copy(fontSize = 18.sp))
        Spacer(Modifier.height(8.dp))
        if (offen.isEmpty()) {
            BasicText(T("Keine offenen Einnahmen"), style = grau)
        }
        for (o in offen) {
            BasicText(o.med.name, style = weiss.copy(fontSize = 17.sp))
            val hinweis = o.med.hinweisLang()
            if (hinweis.isNotBlank()) BasicText(hinweis, style = weiss.copy(color = ORANGE, fontSize = 13.sp))
            if (o.med.notiz.isNotBlank()) BasicText(o.med.notiz, style = grau)
            BasicText(T("geplant {0}", MedPlaner.zeitText(o.geplantMs)), style = grau)
            Spacer(Modifier.height(6.dp))
            Knopf(T("Genommen ✓"), GRUEN) { MedPlaner.genommen(this@MainActivity, o.med.id, o.geplantMs); medStand++ }
            Spacer(Modifier.height(4.dp))
            MiniKnopf(T("Später ({0} min)", einstellungen.medSpaeterMinuten), Color.DarkGray) {
                MedPlaner.spaeter(this@MainActivity, o.med.id, o.geplantMs); medStand++
            }
            Spacer(Modifier.height(12.dp))
        }
        Knopf(T("‹ Zurück"), Color.DarkGray) { phase = Phase.MENUE }
    }

    // =====================================================================
    // Sturzerkennung: Einstellungen + Kalibrierung
    // =====================================================================

    @Composable
    private fun SturzSeite() {
        val e = einstellungen
        BasicText(T("Sturzerkennung"), style = weiss.copy(fontSize = 18.sp))
        Spacer(Modifier.height(8.dp))
        Schalter(T("Sturzerkennung"), e.sturzAn) { e.sturzAn = it }
        if (e.sturzAn) {
            Auswahl(
                titel = T("Empfindlichkeit"),
                wert = e.sturzStufeName(),
                erklaerung = when (e.sturzStufe) {
                    0 -> T("Niedrig: nur harte Stürze – weniger Fehlalarme.")
                    2 -> T("Hoch: auch leichtere Stürze – evtl. mehr Fehlalarme.")
                    else -> T("Mittel: Mitte zwischen Alltag und Sturz.")
                }
            ) { e.sturzStufe = (e.sturzStufe + 1) % 3 }
            Zahl(T("Ruhe danach"), "${e.sturzRuheSekunden} s",
                minus = { e.sturzRuheSekunden = (e.sturzRuheSekunden - 5).coerceAtLeast(5) },
                plus = { e.sturzRuheSekunden = (e.sturzRuheSekunden + 5).coerceAtMost(30) })
            BasicText(T("so lange muss der Arm nach dem Aufprall still liegen"), style = grau.copy(fontSize = 10.sp))
            Schalter(T("Nach Aufprall empfindlicher"), e.nachSturzEmpfindlich) { e.nachSturzEmpfindlich = it }
            if (e.nachSturzEmpfindlich) {
                Zahl(T("Grenze danach"), "${e.nachSturzProzent} %",
                    minus = { e.nachSturzProzent = (e.nachSturzProzent - 10).coerceAtLeast(30) },
                    plus = { e.nachSturzProzent = (e.nachSturzProzent + 10).coerceAtMost(100) })
                Zahl(T("für"), "${e.nachSturzSekunden} s",
                    minus = { e.nachSturzSekunden = (e.nachSturzSekunden - 10).coerceAtLeast(10) },
                    plus = { e.nachSturzSekunden = (e.nachSturzSekunden + 10).coerceAtMost(300) })
                BasicText(T("Sturz, danach Anfall: Zucken mit eingeklemmtem Arm ist oft schwächer – nach einem Aufprall gilt eine niedrigere Stärke-Grenze."),
                    style = grau.copy(fontSize = 10.sp))
            }
            Spacer(Modifier.height(6.dp))
            BasicText(
                T("Grenze: {0} g ({1})", "%.1f".format(e.sturzSchwelleG()), if (e.sturzKalibriert) T("kalibriert") else T("Standard")),
                style = grau
            )
            MenueZeile(
                if (e.sturzKalibriert) T("Neu kalibrieren") else T("Kalibrieren"),
                if (e.sturzKalibriert) T("Alltag {0} g · Sturz {1} g", "%.1f".format(e.sturzAlltagG), "%.1f".format(e.sturzFallG))
                else T("3 Schritte, je {0} × {1} s – empfohlen", e.kalibDurchlaeufe, e.kalibDauerSekunden)
            ) { kalibrierungOeffnen(KalibArt.STURZ, Phase.EINST_STURZ) }
        }
        Spacer(Modifier.height(10.dp))
        Knopf(T("‹ Zurück"), Color.DarkGray) { phase = Phase.EINSTELLUNGEN }
    }

    /** Kleine Zwischenüberschrift innerhalb einer Einstellungs-Seite. */
    @Composable
    private fun Gruppe(text: String) {
        Spacer(Modifier.height(8.dp))
        BasicText(text.uppercase(), style = grau.copy(fontSize = 10.sp, color = BLAU, textAlign = TextAlign.Start),
            modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(2.dp))
    }

    /** Eine antippbare Zeile in der Einstellungs-Übersicht. */
    @Composable
    private fun MenueZeile(titel: String, zusammenfassung: String, warnung: Boolean = false, onClick: () -> Unit) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(FELD)
                .clickable { onClick() }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(titel, style = weiss.copy(fontSize = 14.sp, textAlign = TextAlign.Start))
                BasicText(
                    zusammenfassung,
                    style = grau.copy(
                        fontSize = 11.sp,
                        textAlign = TextAlign.Start,
                        color = if (warnung) ORANGE else Color.LightGray
                    )
                )
            }
            BasicText("›", style = grau.copy(fontSize = 18.sp))
        }
        Spacer(Modifier.height(6.dp))
    }

    private fun runde(wert: Float) = (wert * 2).roundToInt() / 2f

    // ---------- Protokoll: Bildschirm ----------

    private fun artFarbe(e: Protokoll.Eintrag): Color = when {
        e.art == Art.ALARM -> ROT
        e.art == Art.VERDACHT -> ORANGE
        e.text.contains("✓") -> GRUEN
        e.code in setOf(Code.SMS_FEHLER, Code.NICHT_ERREICHT, Code.NIEMAND_ERREICHT) -> ORANGE
        e.text.contains(T("fehlgeschlagen")) || e.text.contains(T("verpasst")) || e.text.contains("⚠") -> ORANGE
        else -> Color.White
    }

    /**
     * Verlauf: nach Tagen gruppiert, neuester Tag und neuestes Ereignis oben. Nur der neueste Tag ist offen.
     * Verdacht/Alarm als Karte – antippen klappt Messwerte und alle Ereignisse auf.
     */
    @Composable
    private fun ProtokollSeite() {
        val zeilen = verlaufAufbauen(Protokoll.eintraege.toList(), protokollFilter)
        val liste = rememberLazyListState()

        val tage = nachTagen(zeilen)
        // Neueste Einträge stehen oben – beim Filterwechsel wieder nach oben
        LaunchedEffect(protokollFilter) { liste.scrollToItem(0) }

        LazyColumn(
            state = liste,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            item { BasicText(T("Verlauf"), style = weiss.copy(fontSize = 18.sp)) }
            item {
                // Filter: antippen schaltet weiter
                Auswahl(
                    titel = T("Filter"),
                    wert = protokollFilter.titel,
                    erklaerung = T("antippen zum Wechseln")
                ) {
                    val alle = VerlaufFilter.entries
                    protokollFilter = alle[(alle.indexOf(protokollFilter) + 1) % alle.size]
                }
            }
            if (zeilen.isEmpty()) {
                item { BasicText(T("Keine Einträge"), style = grau) }
            }
            for (tag in tage) {
                val offen = (tag.schluessel == tage.first().schluessel) != (tag.schluessel in umgeschalteteTage)
                item(key = "tag_" + tag.schluessel) {
                    TagKopf(tag, offen) {
                        if (tag.schluessel in umgeschalteteTage) umgeschalteteTage.remove(tag.schluessel)
                        else umgeschalteteTage.add(tag.schluessel)
                    }
                }
                if (offen) items(tag.zeilen) { z ->
                    when (z) {
                        is VerlaufZeile.Einzel -> EinzelEintrag(z.eintrag)
                        is VerlaufZeile.Gruppe -> GruppenKarte(z)
                    }
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                Knopf(T("‹ Zurück"), Color.DarkGray) { phase = Phase.MENUE }
            }
            if (Protokoll.eintraege.isNotEmpty()) {
                item {
                    if (!protokollLeerenFragen) {
                        MiniKnopf(T("Verlauf löschen"), Color.DarkGray) { protokollLeerenFragen = true }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            BasicText(T("Wirklich alles löschen?"), style = weiss.copy(fontSize = 12.sp))
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MiniKnopf(T("Ja, löschen"), ROT) {
                                    Protokoll.leeren(this@MainActivity)
                                    protokollLeerenFragen = false
                                }
                                MiniKnopf(T("Nein"), Color.DarkGray) { protokollLeerenFragen = false }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Kopf eines Tages im Verlauf – antippen klappt auf/zu. */
    @Composable
    private fun TagKopf(tag: VerlaufTag, offen: Boolean, umschalten: () -> Unit) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF161616))
                .clickable { umschalten() }
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    tag.titel, modifier = Modifier.weight(1f),
                    style = weiss.copy(fontSize = 13.sp, color = if (tag.hatAlarm) ROT else Color.White, textAlign = TextAlign.Start)
                )
                BasicText(if (offen) "▾" else "▸", style = grau.copy(fontSize = 13.sp))
            }
            BasicText(tag.zusammenfassung, style = grau.copy(fontSize = 10.sp, textAlign = TextAlign.Start))
        }
    }

    @Composable
    private fun EinzelEintrag(e: Protokoll.Eintrag) {
        val (kopf, details) = kopfUndDetails(e.text)
        val offen = details.isNotEmpty() && e.zeit in geoeffneteDetails
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (details.isEmpty()) Modifier else Modifier.clickable {
                    if (e.zeit in geoeffneteDetails) geoeffneteDetails.remove(e.zeit) else geoeffneteDetails.add(e.zeit)
                })
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            BasicText(
                e.uhrzeit.substringAfter(" ") + if (details.isEmpty()) "" else if (offen) "  ▾" else "  ▸ " + T("Details"),
                style = grau.copy(fontSize = 9.sp, textAlign = TextAlign.Start)
            )
            BasicText(kopf, style = weiss.copy(fontSize = 11.sp, color = artFarbe(e), textAlign = TextAlign.Start))
            if (offen) BasicText(details, style = grau.copy(fontSize = 8.sp, textAlign = TextAlign.Start))
        }
    }

    @Composable
    private fun GruppenKarte(g: VerlaufZeile.Gruppe) {
        val offen = g.id in geoeffneteGruppen
        val farbe = if (g.istAlarm) ROT else ORANGE

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(FELD)
                .clickable { if (offen) geoeffneteGruppen.remove(g.id) else geoeffneteGruppen.add(g.id) }
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            // Kopf: Datum/Uhrzeit · Titel · Zusammenfassung
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    g.start.uhrzeit,
                    modifier = Modifier.weight(1f),
                    style = grau.copy(fontSize = 10.sp, textAlign = TextAlign.Start)
                )
                BasicText(if (offen) "▾" else "▸", style = grau.copy(fontSize = 13.sp))
            }
            BasicText(g.titel, style = weiss.copy(fontSize = 15.sp, color = farbe, textAlign = TextAlign.Start))
            if (g.zusammenfassung.isNotBlank()) {
                BasicText(g.zusammenfassung, style = grau.copy(fontSize = 10.sp, textAlign = TextAlign.Start))
            }

            if (offen) {
                // Messwerte
                g.messwerte?.let { m ->
                    Spacer(Modifier.height(6.dp))
                    BasicText(T("Messwerte"), style = weiss.copy(fontSize = 11.sp, color = BLAU, textAlign = TextAlign.Start))
                    val wert = grau.copy(fontSize = 10.sp, textAlign = TextAlign.Start)
                    if (m.has("aufprall")) {
                        // Sturz
                        BasicText(T("Aufprall {0} g (Grenze {1} g)",
                            "%.1f".format(m.optDouble("aufprall")), "%.1f".format(m.optDouble("grenzeG"))), style = wert)
                        val w = m.optDouble("winkel")
                        BasicText((if (w >= 0) T("Lage {0}° verändert", "%.0f".format(w)) + " · " else "") +
                            T("{0} s ruhig", m.optInt("ruhe")), style = wert)
                        BasicText(T("Empfindlichkeit {0} · {1}", T(m.optString("stufe")),
                            if (m.optBoolean("kalibriert")) T("kalibriert") else T("Standard")), style = wert)
                    } else {
                    BasicText(T("Ø Stärke {0} (ab {1}) · max {2}", "%.1f".format(m.optDouble("staerke")),
                        "%.0f".format(m.optDouble("schwelle")), "%.1f".format(m.optDouble("maxStaerke"))), style = wert)
                    BasicText(T("Rhythmus {0} Hz ({1}–{2})", "%.1f".format(m.optDouble("hz")),
                        "%.1f".format(m.optDouble("hzMin")), "%.1f".format(m.optDouble("hzMax"))), style = wert)
                    BasicText(T("Verdacht {0} s · Alarm ab {1} s",
                        m.optInt("sekunden"), m.optInt("alarmNach")), style = wert)
                    }
                    // Sekunde für Sekunde
                    val v = m.optJSONArray("verlauf")
                    if (v != null && v.length() > 0) {
                        Spacer(Modifier.height(3.dp))
                        for (k in 0 until minOf(v.length(), 30)) {
                            val p = v.getJSONArray(k)
                            BasicText(
                                "+%ds  Ø %.1f · %.1f Hz".format(p.getInt(0), p.getDouble(1), p.getDouble(2)),
                                style = grau.copy(fontSize = 9.sp, textAlign = TextAlign.Start)
                            )
                        }
                    }
                }

                // Ereignisse der Reihe nach
                Spacer(Modifier.height(6.dp))
                BasicText(T("Ablauf"), style = weiss.copy(fontSize = 11.sp, color = BLAU, textAlign = TextAlign.Start))
                for (e in g.sichtbar) {
                    BasicText(
                        e.uhrzeit.substringAfter(" "),
                        style = grau.copy(fontSize = 9.sp, textAlign = TextAlign.Start)
                    )
                    BasicText(e.text, style = weiss.copy(fontSize = 11.sp, color = artFarbe(e), textAlign = TextAlign.Start))
                }
            }
        }
    }

    // ---------- Kontaktauswahl: Bildschirm ----------

    @Composable
    private fun KontaktAuswahl() {
        val treffer = telefonbuch.filter {
            kontaktSuche.isBlank() ||
                it.name.contains(kontaktSuche, ignoreCase = true) ||
                it.nummer.contains(kontaktSuche)
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item {
                BasicText(
                    if (kontaktZiel < 0) T("Kontakt hinzufügen") else T("Kontakt {0} wählen", kontaktZiel + 1),
                    style = weiss.copy(fontSize = 16.sp)
                )
            }
            item {
                Eingabe(kontaktSuche, T("Suchen …")) { kontaktSuche = it }
            }
            if (kontaktZiel < 0) {
                item {
                    Knopf(T("✎ Nummer eintippen"), Color.DarkGray) { kontaktEintippen() }
                }
            }
            if (telefonbuch.isEmpty()) {
                item {
                    BasicText(
                        T("Keine Kontakte auf der Uhr gefunden. Am Handy in der Galaxy-Wearable-App die Synchronisierung der Kontakte prüfen."),
                        style = grau
                    )
                }
            } else if (treffer.isEmpty()) {
                item { BasicText(T("Keine Treffer"), style = grau) }
            }
            items(treffer) { k ->
                // Schon eingetragene Kontakte sind markiert und lassen sich nicht doppelt hinzufügen
                val schonDa = einstellungen.kontakte.any { it.nummer == k.nummer }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (schonDa) Color(0xFF1B3A1E) else FELD)
                        .clickable(enabled = !schonDa) { kontaktUebernehmen(k) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    BasicText(
                        (if (schonDa) "✓ " else "") + k.name.ifBlank { T("(ohne Name)") },
                        style = weiss.copy(textAlign = TextAlign.Start)
                    )
                    BasicText(k.nummer, style = grau.copy(textAlign = TextAlign.Start))
                }
            }
            item {
                Spacer(Modifier.height(6.dp))
                Knopf(T("Abbrechen"), Color.DarkGray) { zurueck() }
            }
        }
    }

    // ---------- Bausteine ----------

    @Composable
    private fun MiniKnopf(text: String, farbe: Color, onClick: () -> Unit) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(farbe)
                .clickable { onClick() }
                .padding(horizontal = 10.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            BasicText(text, style = weiss.copy(fontSize = 11.sp))
        }
    }

    @Composable
    private fun Ueberschrift(text: String) {
        Spacer(Modifier.height(12.dp))
        BasicText(text, style = weiss.copy(fontSize = 15.sp, color = BLAU))
        Spacer(Modifier.height(4.dp))
    }

    @Composable
    private fun Eingabe(
        wert: String,
        platzhalter: String,
        telefon: Boolean = false,
        onChange: (String) -> Unit
    ) {
        val links = weiss.copy(textAlign = TextAlign.Start)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(FELD)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            if (wert.isEmpty()) BasicText(platzhalter, style = links.copy(color = Color.Gray))
            BasicTextField(
                value = wert,
                onValueChange = onChange,
                singleLine = true,
                textStyle = links,
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (telefon) KeyboardType.Phone else KeyboardType.Text
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    @Composable
    private fun Auswahl(titel: String, wert: String, erklaerung: String, onClick: () -> Unit) {
        // Zum Umschalten antippen
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(FELD)
                .clickable { onClick() }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BasicText(titel, style = grau)
            BasicText("◀  $wert  ▶", style = weiss.copy(fontSize = 15.sp, color = GRUEN))
            BasicText(erklaerung, style = grau.copy(fontSize = 10.sp))
        }
        Spacer(Modifier.height(4.dp))
    }

    @Composable
    private fun Schalter(text: String, an: Boolean, onChange: (Boolean) -> Unit) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { onChange(!an) }
                .padding(vertical = 6.dp, horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // weight(1f): Text nimmt nur den Platz, der übrig bleibt → Schalter bleibt sichtbar
            BasicText(
                text,
                modifier = Modifier.weight(1f).padding(end = 6.dp),
                style = weiss.copy(textAlign = TextAlign.Start)
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (an) GRUEN else Color.DarkGray)
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                BasicText(if (an) T("An") else T("Aus"), style = weiss.copy(fontSize = 12.sp))
            }
        }
    }

    @Composable
    private fun Zahl(text: String, wert: String, minus: () -> Unit, plus: () -> Unit) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                text,
                modifier = Modifier.weight(1f),
                style = weiss.copy(fontSize = 13.sp, textAlign = TextAlign.Start)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                KleinerKnopf("−", minus)
                Box(Modifier.width(52.dp), contentAlignment = Alignment.Center) {
                    BasicText(wert, style = weiss.copy(fontSize = 13.sp))
                }
                KleinerKnopf("+", plus)
            }
        }
    }

    @Composable
    private fun KleinerKnopf(text: String, onClick: () -> Unit) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(FELD)
                .clickable { onClick() }
                .padding(horizontal = 10.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            BasicText(text, style = weiss.copy(fontSize = 16.sp))
        }
    }

    @Composable
    private fun Knopf(
        text: String,
        farbe: Color = BLAU,
        textFarbe: Color = Color.White,
        onClick: () -> Unit
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(farbe)
                .clickable { onClick() }
                .padding(horizontal = 22.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            BasicText(text, style = weiss.copy(fontSize = 15.sp, color = textFarbe))
        }
    }
}
