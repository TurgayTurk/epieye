package com.example.epiwatch.mobile

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import com.example.epiwatch.mobile.ui.theme.EpiEyeTheme
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageClient
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val GRUEN = Color(0xFF2E7D32)
private val ORANGE = Color(0xFFEF6C00)
private val ROT = Color(0xFFC62828)

/**
 * Handy-App mit drei Bereichen:
 *  - Status: Berechtigungen, Akku, verbundene Uhr, Überwachung an/aus
 *  - Einstellungen: alle Einstellungen der Uhr bequem am Handy bearbeiten
 *  - Verlauf: das Protokoll der Uhr mit genauer Uhrzeit
 *
 * Die eigentliche Notruf-Arbeit läuft im Hintergrund – die App muss im Notfall NICHT geöffnet sein.
 */
class MainActivity : ComponentActivity() {

    private var rechteOk by mutableStateOf(false)
    private var akkuOk by mutableStateOf(false)
    /** Anruf-Erkennung: als Begleit-App der Uhr gekoppelt (siehe AnrufErkennung). */
    private var anrufErkennungOk by mutableStateOf(false)
    /** Einstellungen: geöffneter Bereich (null = Übersicht wie das Einstellungs-Menü der Uhr). */
    private var einstBereich by mutableStateOf<String?>(null)

    /** Dialog des Systems „EpiEye darf … verwalten?“ – Ergebnis sichtbar melden (kein stiller Fehlschlag). */
    private val koppelDialog =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { ergebnis ->
            pruefen()
            if (ergebnis.resultCode != RESULT_OK) {
                // Beim nächsten Versuch alle Geräte zeigen (falls der Bluetooth-Name anders lautet als der Uhr-Name)
                koppelAlleZeigen = true
                android.widget.Toast.makeText(this, T("Anmeldung abgebrochen – Anruf-Erkennung bleibt aus. Beim nächsten „Anmelden“ werden alle Geräte gezeigt."),
                    android.widget.Toast.LENGTH_LONG).show()
            }
        }
    /** Nach einem Abbruch: Kopplungs-Dialog ohne Namensfilter (alle Bluetooth-Geräte). */
    private var koppelAlleZeigen = false

    /** Sicherung aus einer Datei: erst prüfen und bestätigen lassen. */
    private var sicherungPruefen by mutableStateOf<org.json.JSONObject?>(null)
    private val sicherungWaehlen = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try { sicherungPruefen = Sicherung.ausDatei(this, uri) }
        catch (e: Exception) { meldung(e.message ?: e.javaClass.simpleName) }
    }

    init { Sicherheitshinweis.beiAenderung = { an -> daten?.let { aendern(it.copy(hinweisImmer = an)) } } }

    private fun meldung(text: String) = android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show()

    private fun sicherungEinspielen(s: org.json.JSONObject) {
        Sicherung.wiederherstellen(this, s) { fehler ->
            meldung(if (fehler == null) T("An die Uhr geschickt – Kontakte und Medikamente erscheinen gleich")
                else T("Wiederherstellen fehlgeschlagen: {0}", fehler))
        }
    }

    /** Statusseite: Uhr ist leer, aber es gibt eine gemerkte Sicherung → Wiederherstellen anbieten. */
    @Composable
    private fun WiederherstellenKarte() {
        val zeit = Sicherung.angebotZeit(this, daten) ?: return
        val s = Sicherung.gemerkt(this) ?: return
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(T("Uhr ohne Kontakte und Medikamente – neu installiert?"), fontWeight = FontWeight.Bold, color = ORANGE)
                Text(T("Sicherung vom {0} wiederherstellen: {1}, dazu Einstellungen, Kalibrierung und Anfall-Profile.",
                    Sicherung.datum(zeit), Sicherung.inhalt(s)), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { sicherungEinspielen(s) }) { Text(T("Wiederherstellen")) }
                    TextButton(onClick = { Sicherung.ablehnen(this@MainActivity) }) { Text(T("Nein, neu anfangen")) }
                }
            }
        }
    }

    /** „Geräte in der Nähe“ – damit EpiEye die gekoppelte Uhr direkt findet (ohne Liste mit Adressen). */
    private val btRecht = registerForActivityResult(ActivityResultContracts.RequestPermission()) { anrufErkennungKoppeln(nachRecht = true) }

    private fun anrufErkennungKoppeln(nachRecht: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 31 && !nachRecht && !koppelAlleZeigen &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            btRecht.launch(Manifest.permission.BLUETOOTH_CONNECT)
            return
        }
        // Genau die gekoppelte Uhr (Adresse), sonst Name des Wear-OS-Knotens; nach einem Abbruch alle Geräte
        val name = if (koppelAlleZeigen || !uhrVerbunden) "" else uhren.split(", ").firstOrNull().orEmpty()
        val adresse = if (koppelAlleZeigen) null else AnrufErkennung.uhrAdresse(this, name)
        AnrufErkennung.koppeln(this, name, adresse, { sender ->
            koppelDialog.launch(androidx.activity.result.IntentSenderRequest.Builder(sender).build())
        }) { ok, fehler ->
            pruefen()
            android.widget.Toast.makeText(this,
                if (ok) T("Angemeldet ✓ – Anruf-Erkennung ist an")
                else T("Anmeldung nicht möglich: {0}", fehler ?: "?"),
                android.widget.Toast.LENGTH_LONG).show()
        }
    }
    private var uhren by mutableStateOf("…")
    private var uhrVerbunden by mutableStateOf(false)
    /** Uhr verbunden, aber dort keine EpiEye-App (Fähigkeit „epiwatch_uhr“ fehlt). */
    private var uhrOhneApp by mutableStateOf(false)

    /** Einstellungen der Uhr (null = noch nichts von der Uhr erhalten). */
    private var daten by mutableStateOf<UhrDaten?>(null)

    /** Schriftgröße nur für die Handy-App (0 Klein = Standard, 1 Normal = wie Handy, 2 Groß, 3 Sehr groß). */
    private var schriftStufe by mutableIntStateOf(0)
    private val anzeigePrefs by lazy { getSharedPreferences("anzeige", MODE_PRIVATE) }
    private var protokoll by mutableStateOf<List<ProtokollEintrag>>(emptyList())
    private var letzterAbgleich by mutableStateOf(0L)

    // Änderungen am Handy kurz sammeln, dann an die Uhr schicken
    private val handler = Handler(Looper.getMainLooper())
    private var zuletztGeaendert = 0L
    private val sendeAufgabe = Runnable { daten?.let { anUhrSenden(it) } }

    private val rechte: Array<String>
        get() = buildList {
            add(Manifest.permission.SEND_SMS)
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.READ_CALL_LOG)
            add(Manifest.permission.ANSWER_PHONE_CALLS)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            // Geräte in der Nähe: gekoppelte Uhr für die Anruf-Erkennung finden (gleich mit den anderen Rechten)
            if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
        }.toTypedArray()

    private val rechteAnfrage =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            pruefen()
            // Direkt im Anschluss: EpiEye als App der Uhr anmelden (Anruf-Erkennung) – ein Bestätigungs-Dialog
            if (AnrufErkennung.moeglich() && !AnrufErkennung.gekoppelt(this) && uhrVerbunden) anrufErkennungKoppeln()
        }

    /** Kontakt aus dem Telefonbuch des Handys wählen. */
    private var kontaktErsetzenIndex = -1          // -1 = neuen hinzufügen
    private val kontaktWahl =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { ergebnis ->
            val uri = ergebnis.data?.data ?: return@registerForActivityResult
            contentResolver.query(uri, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val neu = Kontakt(
                        c.getString(0) ?: "",
                        (c.getString(1) ?: "").filter { it.isDigit() || it == '+' }
                    )
                    val d = daten ?: return@use
                    val liste = d.kontakte.toMutableList()
                    // Beim Ersetzen die SMS-Sprache des bisherigen Kontakts behalten
                    val k = liste.getOrNull(kontaktErsetzenIndex)?.let { neu.copy(sprache = it.sprache) } ?: neu
                    if (kontaktErsetzenIndex in liste.indices) liste[kontaktErsetzenIndex] = k
                    else if (liste.none { it.nummer == k.nummer }) liste.add(k)
                    aendern(d.copy(kontakte = liste.take(UhrDaten.MAX_KONTAKTE)))
                }
            }
        }

    /** Empfängt Einstellungen und Protokoll von der Uhr, solange die App offen ist. */
    private val datenHorcher = DataClient.OnDataChangedListener { ereignisse ->
        for (e in ereignisse) if (e.type == DataEvent.TYPE_CHANGED) verarbeiten(e.dataItem)
    }

    /** Aktivitäten-Bibliothek der Uhr (null = noch nichts erhalten). */
    private var aktiv by mutableStateOf<AktivDaten?>(null)

    /** Kalibrierung, die gerade an der Uhr läuft (vom Handy gesteuert), null = keine. */
    private var kalib by mutableStateOf<KalibStatus?>(null)
    /** Befehl „öffnen“ geschickt, Antwort der Uhr steht noch aus. */
    private var kalibWarten by mutableStateOf(false)

    /** Zustand der Kalibrierung von der Uhr (Nachricht, kommt nur solange die App offen ist). */
    private val nachrichtHorcher = MessageClient.OnMessageReceivedListener { n ->
        if (n.path != Pfade.KALIB_STATUS) return@OnMessageReceivedListener
        val json = String(n.data, Charsets.UTF_8)
        handler.post {
            try {
                val k = KalibStatus.ausJson(json)
                kalib = k
                if (k.offen || kalibWarten) kalibWarten = false
            } catch (_: Exception) {}
        }
    }

    // ---------- Health Connect (Samsung Health) ----------

    /** Wartet auf die Erlaubnis: danach lesen. */
    private var gesundheitDanach: (() -> Unit)? = null
    private val gesundheitRechte =
        registerForActivityResult(androidx.health.connect.client.PermissionController.createRequestPermissionResultContract()) { erteilt ->
            val weiter = gesundheitDanach
            gesundheitDanach = null
            if (erteilt.containsAll(Gesundheit.RECHTE)) weiter?.invoke()
            else gesundheitFertig?.invoke(Gesundheit.Ergebnis(fehler = T("Keine Erlaubnis für Health Connect")))
        }
    private var gesundheitFertig: ((Gesundheit.Ergebnis) -> Unit)? = null

    /** Puls, Schritte, Schlaf im Zeitraum lesen – fragt beim ersten Mal nach der Erlaubnis. */
    private fun gesundheitHolen(von: Long, bis: Long, fertig: (Gesundheit.Ergebnis) -> Unit) {
        if (!Gesundheit.verfuegbar(this)) {
            fertig(Gesundheit.Ergebnis(fehler = T("Health Connect ist auf diesem Handy nicht verfügbar")))
            return
        }
        gesundheitFertig = fertig
        val lesen = {
            lifecycleScope.launch { fertig(Gesundheit.lesen(this@MainActivity, von, bis)) }
            Unit
        }
        lifecycleScope.launch {
            if (Gesundheit.erlaubt(this@MainActivity)) lesen()
            else {
                gesundheitDanach = lesen
                gesundheitRechte.launch(Gesundheit.RECHTE)
            }
        }
    }

    /** Befehl an die Kalibrierung der Uhr. */
    private fun kalibBefehl(befehl: String) {
        if (befehl.startsWith("oeffnen") || befehl.startsWith("aufnehmen")) kalibWarten = kalib?.offen != true
        if (befehl == "schliessen") { kalib = kalib?.copy(offen = false); kalibWarten = false }
        anUhrNachricht(Pfade.KALIB, befehl.toByteArray(Charsets.UTF_8))
    }

    /** Gewählter Tab: 0 Status, 1 Einstellungen, 2 Verlauf, 3 Handy, 4 Medikamente. */
    private var tab by mutableIntStateOf(0)

    /** Sicherheitshinweis: nach jedem Neustart der App einmal; [hinweisAnsehen] = aus den Einstellungen geöffnet. */
    private var hinweisOk by mutableStateOf(true)
    private var hinweisAnsehen by mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasExtra(MedHandy.EXTRA_TAB)) tab = intent.getIntExtra(MedHandy.EXTRA_TAB, tab)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (intent?.hasExtra(MedHandy.EXTRA_TAB) == true) tab = intent.getIntExtra(MedHandy.EXTRA_TAB, 0)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        I18n.laden(this)      // zuletzt von der Uhr übernommene Sprache
        NotrufAblauf.protokollVorbereiten(this)
        Absturz.einrichten(this)   // Absturz vom letzten Mal / unerwartete Beendigung → Handy-Verlauf
        pruefen()
        if (!rechteOk) rechteAnfrage.launch(rechte)

        schriftStufe = anzeigePrefs.getInt("schrift", 0)
        hinweisOk = !Sicherheitshinweis.faellig(this)
        setContent {
            EpiEyeTheme {
            // Arabisch: Oberfläche von rechts nach links
            CompositionLocalProvider(
                LocalLayoutDirection provides if (I18n.aktuell.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            ) {
            MitSchrift(schriftFaktor(schriftStufe)) {
                if (!hinweisOk || hinweisAnsehen) {
                    androidx.activity.compose.BackHandler(enabled = hinweisAnsehen) { hinweisAnsehen = false }
                    SicherheitshinweisSeite(ansehen = hinweisOk) {
                        Sicherheitshinweis.gezeigt = true
                        hinweisOk = true
                        hinweisAnsehen = false
                    }
                } else
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    bottomBar = {
                        // Schlanke Leiste: ein Wort pro Tab, einzeilig, kleinere Schrift
                        // Schlanke Leiste nur mit Symbolen; Hintergrund bis ganz unten,
                        // Symbole immer oberhalb der Systemleiste des Handys
                        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                            Row(
                                Modifier.fillMaxWidth().navigationBarsPadding().height(52.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Tab(tab == 0, "●", T("Status")) { tab = 0 }
                                // Medikamente liegen unter Einstellungen (tab 4 = Unterseite, Benachrichtigungen öffnen sie direkt)
                                Tab(tab == 1 || tab == 4, "⚙", T("Einstellungen")) { tab = 1 }
                                Tab(tab == 2, "☰", T("Verlauf")) { tab = 2 }
                                Tab(tab == 3, "📱", T("Handy")) { tab = 3 }
                            }
                        }
                    }
                ) { innen ->
                    val m = Modifier.padding(innen)
                    val k = kalib
                    // Während der Kalibrierung Bildschirm anlassen; Zurück = abbrechen bzw. beenden
                    val kalibAktiv = kalibWarten || k?.offen == true
                    LaunchedEffect(kalibAktiv) {
                        if (kalibAktiv) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    androidx.activity.compose.BackHandler(enabled = kalibAktiv) {
                        if (k != null && k.stufe in listOf("VORLAUF", "AUFNAHME", "PAUSE")) kalibBefehl("abbrechen")
                        else kalibBefehl("schliessen")
                    }
                    if (k?.offen == true) KalibAnsicht(m, k, daten, grenzeSetzen = { g -> daten?.let { aendern(it.copy(staerke = g)) } }) { kalibBefehl(it) }
                    else if (kalibWarten) KalibWarten(m) { kalibBefehl("schliessen") }
                    else when (tab) {
                        0 -> if (uhrOhneApp) UhrAppFehlt(m, uhren, { pruefen() }) {
                            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Pfade.DOWNLOAD))) } catch (_: Exception) {}
                        } else StatusSeite(m)
                        1 -> EinstellungenSeite(m)
                        2 -> VerlaufSeite(m)
                        4 -> MedikamenteSeite(m)
                        else -> HandyProtokollSeite(m)
                    }
                }
            }
            }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        pruefen()
        Updates.pruefen(this, manuell = false)   // höchstens einmal am Tag, Schalter unter „Über EpiEye“
        val dc = Wearable.getDataClient(this)
        dc.addListener(datenHorcher)
        Wearable.getMessageClient(this).addListener(nachrichtHorcher)
        // Läuft an der Uhr gerade eine Kalibrierung? (die Uhr antwortet mit ihrem Zustand)
        anUhrNachricht(Pfade.KALIB, "status".toByteArray(Charsets.UTF_8))
        // Was die Uhr zuletzt geschickt hat, sofort anzeigen …
        dc.dataItems.addOnSuccessListener { puffer ->
            for (item in puffer) verarbeiten(item)
            puffer.release()
        }
        // … und die Uhr bitten, den aktuellen Stand zu schicken
        anUhrNachricht(Pfade.SYNC, ByteArray(0))
    }

    override fun onPause() {
        super.onPause()
        Wearable.getDataClient(this).removeListener(datenHorcher)
        Wearable.getMessageClient(this).removeListener(nachrichtHorcher)
        // Noch nicht gesendete Änderungen jetzt sofort schicken
        if (handler.hasCallbacks(sendeAufgabe)) {
            handler.removeCallbacks(sendeAufgabe)
            sendeAufgabe.run()
        }
    }

    // ---------- Abgleich mit der Uhr ----------

    private fun verarbeiten(item: DataItem) {
        val json = try {
            DataMapItem.fromDataItem(item).dataMap.getString("json")
        } catch (_: Exception) {
            null
        } ?: return
        when (item.uri.path) {
            Pfade.EINSTELLUNGEN -> {
                Sicherung.merkenEinstellungen(this, json)   // letzter Stand mit Kontakten/Medikamenten = Sicherung
                // Während man am Handy gerade tippt, nicht mit dem älteren Stand der Uhr überschreiben
                if (System.currentTimeMillis() - zuletztGeaendert > 3000) {
                    try {
                        daten = UhrDaten.ausJson(json)
                        daten?.let { Sicherheitshinweis.immerZeigenSetzen(this, it.hinweisImmer) }   // Schalter wie auf der Uhr
                        daten?.let { I18n.merken(this, it.sprache) }   // Sprache kommt von der Uhr
                    } catch (_: Exception) {}
                }
                letzterAbgleich = System.currentTimeMillis()
            }
            Pfade.PROTOKOLL -> try { protokoll = protokollAusJson(json) } catch (_: Exception) {}
            Pfade.AKTIVITAETEN -> { Sicherung.merkenAktiv(this, json); try { aktiv = AktivDaten.ausJson(json) } catch (_: Exception) {} }
        }
    }

    /** Lokale Änderung übernehmen und nach kurzer Pause an die Uhr schicken. */
    private fun aendern(neu: UhrDaten) {
        daten = neu
        if (neu.sprache != I18n.code) I18n.merken(this, neu.sprache)
        zuletztGeaendert = System.currentTimeMillis()
        handler.removeCallbacks(sendeAufgabe)
        handler.postDelayed(sendeAufgabe, 700)
    }

    /** Als Datenobjekt – kommt auch an, wenn die Uhr gerade nicht verbunden ist (sobald sie es wieder ist). */
    private fun anUhrSenden(d: UhrDaten) {
        val anfrage = PutDataMapRequest.create(Pfade.EINSTELLUNGEN_VOM_HANDY).apply {
            dataMap.putString("json", d.alsJson())
            dataMap.putLong("zeit", System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(this).putDataItem(anfrage)
    }

    private fun anUhrNachricht(pfad: String, inhalt: ByteArray) {
        Wearable.getNodeClient(this).connectedNodes.addOnSuccessListener { knoten ->
            for (k in knoten) Wearable.getMessageClient(this).sendMessage(k.id, pfad, inhalt)
        }
    }

    private fun pruefen() {
        rechteOk = rechte.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        akkuOk = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        anrufErkennungOk = AnrufErkennung.gekoppelt(this)
        Wearable.getNodeClient(this).connectedNodes
            .addOnSuccessListener { knoten ->
                uhrVerbunden = knoten.isNotEmpty()
                uhren = if (knoten.isEmpty()) T("nicht verbunden") else knoten.joinToString { it.displayName }
                if (knoten.isEmpty()) uhrOhneApp = false
                else Wearable.getCapabilityClient(this)
                    .getCapability(Pfade.FAEHIGKEIT_UHR, com.google.android.gms.wearable.CapabilityClient.FILTER_REACHABLE)
                    .addOnSuccessListener { f -> uhrOhneApp = f.nodes.isEmpty() }
            }
            .addOnFailureListener { uhren = T("Fehler: {0}", it.message) }
    }

    @SuppressLint("BatteryLife")
    private fun akkuOptimierungAus() {
        startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                .setData(Uri.parse("package:$packageName"))
        )
    }

    private fun kontaktAusTelefonbuch(ersetzen: Int) {
        kontaktErsetzenIndex = ersetzen
        kontaktWahl.launch(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI))
    }

    @Composable
    private fun RowScope.Tab(
        gewaehlt: Boolean, symbol: String, beschreibung: String, onClick: () -> Unit
    ) {
        Box(
            Modifier.weight(1f).fillMaxHeight()
                .clickable(onClick = onClick)
                .semantics { contentDescription = beschreibung },   // für Vorlesefunktion
            contentAlignment = Alignment.Center
        ) {
            // Gewählter Tab: farbige "Pille" hinter dem Symbol
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(if (gewaehlt) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    symbol, fontSize = 20.sp,
                    color = if (gewaehlt) MaterialTheme.colorScheme.onSecondaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    // =====================================================================
    // Status
    // =====================================================================

    @Composable
    private fun StatusSeite(modifier: Modifier) {
        // Anruf-Erkennung: einmal von selbst anbieten, sobald die Uhr verbunden ist (danach nur noch per „Anmelden“)
        LaunchedEffect(uhrVerbunden, anrufErkennungOk) {
            val p = getSharedPreferences("anruf", MODE_PRIVATE)
            if (uhrVerbunden && AnrufErkennung.moeglich() && !anrufErkennungOk && !p.getBoolean("auto_gefragt", false)) {
                p.edit().putBoolean("auto_gefragt", true).apply()
                anrufErkennungKoppeln()
            }
        }
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("EpiEye", style = MaterialTheme.typography.headlineMedium)
            Text("v" + Sicherheitshinweis.versionLang(this@MainActivity), style = MaterialTheme.typography.labelSmall)
            Text(
                T("Empfängt Alarme von der Uhr und verschickt SMS und Anrufe über das Handy. Die App muss dafür nicht geöffnet sein."),
                style = MaterialTheme.typography.bodyMedium
            )

            Zeile(T("Berechtigungen"), rechteOk, T("Erlauben")) { rechteAnfrage.launch(rechte) }
            Zeile(T("Akku-Optimierung aus"), akkuOk, T("Ausschalten")) { akkuOptimierungAus() }
            if (AnrufErkennung.moeglich()) {
                Zeile(T("Anruf-Erkennung"), anrufErkennungOk, T("Anmelden")) { anrufErkennungKoppeln() }
                if (!anrufErkennungOk) Text(
                    T("Ohne sie legt das Handy nach der Klingeldauer auf – auch wenn schon jemand spricht. Uhr und Handy sind schon per Bluetooth verbunden; „Anmelden“ meldet zusätzlich EpiEye bei Android als App deiner Uhr an – nur dann verrät Android, wann ein Anruf angenommen wird. Wähle im Dialog deine Uhr. Android gibt dabei ein festes Rechte-Paket frei (u. a. Kalender), das EpiEye nicht nutzt."),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Zeile(T("Uhr: {0}", uhren), uhrVerbunden, null) {}
            val uv = daten?.uhrVersion.orEmpty()
            val hv = Sicherheitshinweis.version(this@MainActivity)
            Text(T("Version: Handy {0} · Uhr {1}", Sicherheitshinweis.versionLang(this@MainActivity), uv.ifBlank { "?" }), style = MaterialTheme.typography.bodySmall)
            if (uv.isNotBlank() && uv != hv) Text(
                T("⚠ Uhr und Handy haben verschiedene Versionen – bitte beide APKs aus demselben Release installieren."),
                style = MaterialTheme.typography.bodySmall, color = ORANGE
            )
            UpdateKarte(uv)
            WiederherstellenKarte()

            HorizontalDivider()

            val d = daten
            Text(T("Überwachung"), style = MaterialTheme.typography.titleMedium)
            if (d == null) {
                Text(T("Noch keine Daten von der Uhr. Uhr-App einmal öffnen, dann erscheint der Stand hier."))
            } else {
                val pause = when (d.pausiert) {
                    "" -> ""
                    "laden" -> T("Uhr lädt")
                    "keinpuls" -> T("Uhr nicht getragen (kein Puls)")
                    else -> T("Uhr nicht getragen")
                }
                Text(
                    if (!d.ueberwachung) T("○ aus") else if (pause.isNotEmpty()) "⏸ " + T("Pausiert: {0}", pause) else T("● läuft"),
                    color = if (d.ueberwachung && pause.isEmpty()) GRUEN else ORANGE,
                    fontWeight = FontWeight.Bold
                )
                if (d.ueberwachung && pause.isNotEmpty()) Text(
                    T("geht weiter, sobald du die Uhr wieder trägst"), style = MaterialTheme.typography.bodySmall
                )
                if (d.ueberwachung) {
                    OutlinedButton(onClick = { anUhrNachricht(Pfade.UEBERWACHUNG, "aus".toByteArray()) }) {
                        Text(T("Überwachung stoppen"))
                    }
                } else {
                    Button(onClick = { anUhrNachricht(Pfade.UEBERWACHUNG, "an".toByteArray()) }) {
                        Text(T("Überwachung starten"))
                    }
                    Text(
                        T("Falls sie nicht startet: Android erlaubt das manchmal nur direkt auf der Uhr."),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (d.kontakte.none { it.nummer.isNotBlank() }) {
                    Text(T("⚠ Keine Notfallkontakte eingetragen"), color = ORANGE)
                }
                // Erster Start: einmal nach den Anfallsarten fragen (bis auf Uhr oder Handy gewählt / übersprungen)
                if (!d.anfallsartGefragt) {
                    HorizontalDivider()
                    Text(T("Meine Anfallsarten"), style = MaterialTheme.typography.titleMedium)
                    AnfallsartenBereich(d) { aendern(it) }
                    OutlinedButton(onClick = { aendern(d.copy(anfallsartGefragt = true)) }) {
                        Text(if (d.anfallsarten.isEmpty()) T("Später") else T("Fertig"))
                    }
                    Text(T("Später ändern: Einstellungen → Meine Anfallsarten"), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (letzterAbgleich > 0) {
                Text(
                    T("Zuletzt abgeglichen: {0}", SimpleDateFormat("HH:mm:ss", Locale.GERMANY).format(Date(letzterAbgleich))),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }

    @Composable
    private fun Zeile(text: String, ok: Boolean, knopf: String?, onClick: () -> Unit) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                (if (ok) "✓  " else "✗  ") + text,
                color = if (ok) GRUEN else MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f)
            )
            if (!ok && knopf != null) Button(onClick = onClick) { Text(knopf) }
        }
    }

    // =====================================================================
    // Einstellungen
    // =====================================================================

    @Composable
    private fun EinstellungenSeite(modifier: Modifier) {
        val d = daten
        if (d == null) {
            Column(modifier.fillMaxSize().padding(16.dp)) {
                Text(T("Einstellungen"), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                Text(T("Noch keine Daten von der Uhr. Bitte die Uhr-App einmal öffnen – Uhr und Handy müssen verbunden sein."))
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = { hinweisAnsehen = true }) { Text(T("Sicherheitshinweis und Lizenz")) }
            }
            return
        }

        var bearbeiten by remember { mutableStateOf<Int?>(null) }      // Index oder -1 = neu
        var entfernen by remember { mutableStateOf<Int?>(null) }
        val b = einstBereich
        androidx.activity.compose.BackHandler(enabled = b != null) { einstBereich = null }

        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(16.dp)
                .verticalScroll(androidx.compose.runtime.key(b) { rememberScrollState() }),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (b == null) {
                // Übersicht – gleiche Reihenfolge und Kurzfassungen wie im Einstellungs-Menü der Uhr
                Text(T("Einstellungen der Uhr"), style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (uhrVerbunden) T("Änderungen werden sofort an die Uhr geschickt.")
                    else T("Uhr nicht verbunden – Änderungen werden nachgeholt, sobald sie verbunden ist."),
                    style = MaterialTheme.typography.bodySmall
                )
                EinstellungenUebersicht(d)
            } else {
                TextButton(onClick = { einstBereich = null }, contentPadding = PaddingValues(0.dp)) { Text("‹ " + T("Einstellungen")) }
            }

            // ---------- Notfallkontakte ----------
            if (b == "kontakte") {
            Ueberschrift(T("Notfallkontakte"))
            Text(T("Werden in dieser Reihenfolge benachrichtigt."), style = MaterialTheme.typography.bodySmall)
            if (d.kontakte.isEmpty()) Text(T("Noch keine Kontakte"), color = ORANGE)

            d.kontakte.forEachIndexed { i, k ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 2.dp)) {
                        // Zeile 1: Position + Name (ganze Breite, wird bei Überlänge gekürzt)
                        Text(
                            "${i + 1}.  " + k.name.ifBlank { T("(ohne Name)") },
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        // Zeile 2: Telefonnummer
                        Text(
                            k.nummer.ifBlank { T("Nummer fehlt") } +
                                (if (k.nummer.isNotBlank() && k.sprache.isNotBlank()) "  · SMS: " + k.smsSprache.anzeige else ""),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (k.nummer.isBlank()) ORANGE else Color.Unspecified,
                            modifier = Modifier.padding(start = 22.dp)
                        )
                        // Zeile 3: Bearbeiten · Reihenfolge · Entfernen
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { bearbeiten = i }) { Text(T("✎ Ändern")) }
                            Spacer(Modifier.weight(1f))
                            TextButton(
                                enabled = i > 0,
                                onClick = {
                                    val l = d.kontakte.toMutableList(); l.add(i - 1, l.removeAt(i))
                                    aendern(d.copy(kontakte = l))
                                }
                            ) { Text("▲") }
                            TextButton(
                                enabled = i < d.kontakte.size - 1,
                                onClick = {
                                    val l = d.kontakte.toMutableList(); l.add(i + 1, l.removeAt(i))
                                    aendern(d.copy(kontakte = l))
                                }
                            ) { Text("▼") }
                            TextButton(onClick = { entfernen = i }) { Text("✕", color = ROT) }
                        }
                    }
                }
            }
            if (d.kontakte.size < UhrDaten.MAX_KONTAKTE) {
                Button(onClick = { bearbeiten = -1 }, modifier = Modifier.fillMaxWidth()) {
                    Text(T("+ Kontakt hinzufügen"))
                }
            }

            Feld(T("Dein Name (für die SMS)"), d.name) { aendern(d.copy(name = it)) }

            }

            // ---------- Alarm ----------
            if (b == "alarm") {
            Ueberschrift(T("Alarm"))
            // Reihenfolge wie im Ernstfall: Countdown → wer/wie → SMS → Anrufe → niemand erreicht
            Gruppe(T("Countdown"))
            Zahl(T("Countdown zum Abbrechen"), "${d.countdown} s",
                { aendern(d.copy(countdown = (d.countdown - 5).coerceAtLeast(5))) },
                { aendern(d.copy(countdown = (d.countdown + 5).coerceAtMost(120))) })
            TonWahl(T("Ton im Countdown"), d.countdownKlang) { aendern(d.copy(countdownKlang = it)) }

            Gruppe(T("Benachrichtigen"))
            Umschalter(listOf(T("Bis jemand abnimmt"), T("Alle Kontakte")), if (d.alle) 1 else 0) {
                aendern(d.copy(alle = it == 1))
            }
            Text(
                if (d.alle) T("Alle bekommen sofort die SMS und werden nacheinander angerufen.")
                else T("Erst SMS, dann Anruf – Kontakt für Kontakt. Schluss, sobald jemand abnimmt."),
                style = MaterialTheme.typography.bodySmall
            )
            Schalter(T("Über Handy (wenn erreichbar)"), d.ueberHandy) { aendern(d.copy(ueberHandy = it)) }

            Gruppe(T("SMS"))
            Schalter(T("SMS mit Standort"), d.sms) { aendern(d.copy(sms = it)) }
            if (d.sms) {
                Schalter(T("Puls in Notfall-SMS"), d.pulsInSms) { aendern(d.copy(pulsInSms = it)) }
                Text(
                    T("Letzter gemessener Puls in der Alarm-SMS (in der Sprache des Kontakts). Bei starkem Zittern oft ungenau."),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(T("Medikamentenliste: unter Medikamente"), style = MaterialTheme.typography.bodySmall)
            }

            Gruppe(T("Anrufe"))
            Schalter(T("Anrufen"), d.anrufen) { aendern(d.copy(anrufen = it)) }
            if (d.anrufen) {
                Zahl(T("Klingeldauer (ab Wählen)"), "${d.klingeln} s",
                    { aendern(d.copy(klingeln = (d.klingeln - 5).coerceAtLeast(10))) },
                    { aendern(d.copy(klingeln = (d.klingeln + 5).coerceAtMost(60))) })
                Zahl(T("Anrufrunden"), "${d.runden}",
                    { aendern(d.copy(runden = (d.runden - 1).coerceAtLeast(1))) },
                    { aendern(d.copy(runden = (d.runden + 1).coerceAtMost(5))) })
                Text(T("Nimmt niemand ab, wird die Liste so oft angerufen (SMS nur einmal)."), style = MaterialTheme.typography.bodySmall)
            }
            if (d.anrufen && d.sms && !d.alle) {
                Zahl(T("Warten auf SMS vor dem Anruf (höchstens)"), "${d.smsWarten} s",
                    { aendern(d.copy(smsWarten = (d.smsWarten - 5).coerceAtLeast(0))) },
                    { aendern(d.copy(smsWarten = (d.smsWarten + 5).coerceAtMost(30))) })
            }

            Gruppe(T("Niemand erreicht"))
            Schalter(T("Alarmton, wenn niemand erreicht"), d.alarmTon) { aendern(d.copy(alarmTon = it)) }
            Text(
                T("Geht keine SMS raus und nimmt niemand ab, spielt die Uhr einen lauten Ton und vibriert, bis „Mir geht's gut“ gedrückt wird – damit jemand in der Nähe hilft."),
                style = MaterialTheme.typography.bodySmall
            )

            }

            // ---------- Meine Anfallsarten ----------
            if (b == "anfallsarten") {
            Ueberschrift(T("Meine Anfallsarten"))
            AnfallsartenBereich(d) { aendern(it) }
            // Eigene Erkenner der gewählten Arten (Allgemein = „Erkennung“ unten, läuft immer)
            Text(T("Allgemein (läuft immer): {0}", ErkennerWerte(d.staerke, d.hzMin, d.hzMax, d.alarmNach, d.schritte, d.lernen, d.pulsBestaetigt, d.schritteNachts).kurz()),
                style = MaterialTheme.typography.bodySmall)
            for (id in Anfallsarten.MIT_ERKENNER.filter { it in d.anfallsarten }) {
                Gruppe(T("Erkennung: {0}", T(Anfallsarten.art(id)?.name ?: id)))
                ErkennerBereich(id, d) { aendern(it) }
            }

            }

            // ---------- Puls ----------
            if (b == "puls") {
            Ueberschrift(T("Puls"))
            PulsBereich(d) { aendern(it) }

            }

            // ---------- Erkennung ----------
            if (b == "erkennung") {
            Ueberschrift(T("Erkennung"))
            Text(
                T("Nur ändern, wenn es Fehlalarme gibt oder Anfälle übersehen werden."),
                style = MaterialTheme.typography.bodySmall
            )
            Zahl(T("Stärke ab"), "%.0f".format(d.staerke),
                { aendern(d.copy(staerke = (d.staerke - 1f).coerceAtLeast(1f))) },
                { aendern(d.copy(staerke = (d.staerke + 1f).coerceAtMost(60f))) })
            Zahl(T("Rhythmus ab"), "%.1f Hz".format(d.hzMin),
                { aendern(d.copy(hzMin = halb(d.hzMin - 0.5f).coerceAtLeast(0.5f))) },
                { aendern(d.copy(hzMin = halb(d.hzMin + 0.5f).coerceAtMost(d.hzMax - 0.5f))) })
            Zahl(T("Rhythmus bis"), "%.1f Hz".format(d.hzMax),
                { aendern(d.copy(hzMax = halb(d.hzMax - 0.5f).coerceAtLeast(d.hzMin + 0.5f))) },
                { aendern(d.copy(hzMax = halb(d.hzMax + 0.5f).coerceAtMost(15f))) })
            Schalter(T("Zuck-Erkennung"), d.zucken) { aendern(d.copy(zucken = it)) }
            Text(T("Echte Anfälle sind oft schwächer als die Grenze oben, bestehen aber aus einzelnen harten Stößen mit Pausen und einem langsamen Rhythmus. Diese Regel erkennt sie – Gehen, Tanzen und Zähneputzen sind gleichmäßiger."),
                style = MaterialTheme.typography.bodySmall)
            if (d.zucken) {
                Zahl(T("Zucken: Stärke ab"), "%.1f".format(d.zuckStaerke),
                    { aendern(d.copy(zuckStaerke = halb(d.zuckStaerke - 0.5f).coerceAtLeast(1f))) },
                    { aendern(d.copy(zuckStaerke = halb(d.zuckStaerke + 0.5f).coerceAtMost(30f))) })
                Zahl(T("Zucken: Rhythmus ab"), "%.1f Hz".format(d.zuckHzMin),
                    { aendern(d.copy(zuckHzMin = halb(d.zuckHzMin - 0.5f).coerceAtLeast(0.5f))) },
                    { aendern(d.copy(zuckHzMin = halb(d.zuckHzMin + 0.5f).coerceAtMost(d.zuckHzMax - 0.5f))) })
                Zahl(T("Zucken: Rhythmus bis"), "%.1f Hz".format(d.zuckHzMax),
                    { aendern(d.copy(zuckHzMax = halb(d.zuckHzMax - 0.5f).coerceAtLeast(d.zuckHzMin + 0.5f))) },
                    { aendern(d.copy(zuckHzMax = halb(d.zuckHzMax + 0.5f).coerceAtMost(12f))) })
                Zahl(T("Zucken: Spitzigkeit ab"), "%.1f".format(d.zuckSpitz),
                    { aendern(d.copy(zuckSpitz = (Math.round((d.zuckSpitz - 0.1f) * 10f) / 10f).coerceAtLeast(1.5f))) },
                    { aendern(d.copy(zuckSpitz = (Math.round((d.zuckSpitz + 0.1f) * 10f) / 10f).coerceAtMost(8f))) })
            }
            Schalter(T("Schritte als Filter"), d.schritte) { aendern(d.copy(schritte = it)) }
            Text(T("Zählt die Uhr gerade Schritte und ist der Rhythmus langsam (bis {0} Hz), ist es Gehen – kein Verdacht.", "3.5"),
                style = MaterialTheme.typography.bodySmall)
            if (d.schritte) Schalter(T("Schritt-Filter auch nachts"), d.schritteNachts) { aendern(d.copy(schritteNachts = it)) }
            Zahl(T("Nacht von"), "${d.nachtVon}:00",
                { aendern(d.copy(nachtVon = (d.nachtVon + 23) % 24)) }, { aendern(d.copy(nachtVon = (d.nachtVon + 1) % 24)) })
            Zahl(T("Nacht bis"), "${d.nachtBis}:00",
                { aendern(d.copy(nachtBis = (d.nachtBis + 23) % 24)) }, { aendern(d.copy(nachtBis = (d.nachtBis + 1) % 24)) })
            Schalter(T("Stille danach prüfen"), d.stilleDanach) { aendern(d.copy(stilleDanach = it)) }
            if (d.stilleDanach) Zahl(T("Stille"), "${d.stilleSek} s",
                { aendern(d.copy(stilleSek = (d.stilleSek - 5).coerceAtLeast(10))) },
                { aendern(d.copy(stilleSek = (d.stilleSek + 5).coerceAtMost(60))) })
            Text(T("Hat das Lernen einen Verdacht zurückgehalten und liegt der Arm danach still (wie nach einem Anfall) → „Alles ok?“."),
                style = MaterialTheme.typography.bodySmall)
            Schalter(T("Ansprech-Test „Alles ok?“"), d.ansprechTest) { aendern(d.copy(ansprechTest = it)) }
            if (d.ansprechTest) Zahl(T("Zeit zum Antippen"), "${d.ansprechSek} s",
                { aendern(d.copy(ansprechSek = (d.ansprechSek - 5).coerceAtLeast(5))) },
                { aendern(d.copy(ansprechSek = (d.ansprechSek + 5).coerceAtMost(60))) })
            Text(T("Vor Alarmen ohne eindeutige Bewegung (Puls-Alarm, Stille danach) erst sanft vibrieren – ohne Antippen folgt der Countdown."),
                style = MaterialTheme.typography.bodySmall)
            Zahl(T("Alarm nach"), "${d.alarmNach} s",
                { aendern(d.copy(alarmNach = (d.alarmNach - 1).coerceAtLeast(3))) },
                { aendern(d.copy(alarmNach = (d.alarmNach + 1).coerceAtMost(60))) })
            Schalter(T("Puls bestätigt Anfall"), d.pulsBestaetigt) { aendern(d.copy(pulsBestaetigt = it)) }
            Text(T("Ist der Puls deutlich erhöht, hält das Lernen den Alarm nicht zurück."), style = MaterialTheme.typography.bodySmall)
            Zahl(T("Messwerte aufheben"), "${d.aufzeichnung} h",
                { aendern(d.copy(aufzeichnung = (d.aufzeichnung - 6).coerceAtLeast(6))) },
                { aendern(d.copy(aufzeichnung = (d.aufzeichnung + 6).coerceAtMost(168))) })
            Text(T("Ein Wert je Sekunde – zum Benennen von Fehlalarmen, Nachtragen verpasster Anfälle und Lernen."),
                style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = {
                aendern(d.copy(countdown = 15, staerke = 10f, hzMin = 2f, hzMax = 8f, alarmNach = 5,
                    zucken = true, zuckStaerke = 4f, zuckHzMin = 1f, zuckHzMax = 3f, zuckSpitz = 3.2f, schritte = true, pulsBestaetigt = true,
                    schritteNachts = true, ansprechTest = true, ansprechSek = 15, stilleDanach = true, stilleSek = 20, nachtVon = 22, nachtBis = 7))
            }) { Text(T("Empfehlung wiederherstellen")) }

            }

            // ---------- Aktivitäten & Lernen ----------
            if (b == "lernen") {
            Ueberschrift(T("Aktivitäten & Lernen"))
            Schalter(T("Aus Beispielen lernen"), d.lernen) { aendern(d.copy(lernen = it)) }
            if (d.lernen) {
                Zahl(T("Beispiele mindestens"), "${d.lernenMin}",
                    { aendern(d.copy(lernenMin = (d.lernenMin - 1).coerceAtLeast(1))) },
                    { aendern(d.copy(lernenMin = (d.lernenMin + 1).coerceAtMost(10))) })
                Zahl(T("Unregelmäßig ab"), "%.2f".format(d.lernUnregel / 100f),
                    { aendern(d.copy(lernUnregel = (d.lernUnregel - 2).coerceAtLeast(20))) },
                    { aendern(d.copy(lernUnregel = (d.lernUnregel + 2).coerceAtMost(100))) })
                Text(T("So unregelmäßige Bewegung (Stöße schwanken stark wie beim Anfall) hält das Lernen nie zurück. Gemessen: Anfälle 0,43–1,04, Klatschen/Gehen/Putzen unter 0,40."),
                    style = MaterialTheme.typography.bodySmall)
                Zahl(T("Immer Alarm nach"), "${d.immerAlarm} s",
                    { aendern(d.copy(immerAlarm = (d.immerAlarm - 5).coerceAtLeast(10))) },
                    { aendern(d.copy(immerAlarm = (d.immerAlarm + 5).coerceAtMost(120))) })
            }
            Text(T("Ähnelt ein Verdacht klar einer benannten Aktivität, kommt (noch) kein Alarm. Sehr stark oder so lange → immer Alarm."),
                style = MaterialTheme.typography.bodySmall)
            AktivitaetenBereich(aktiv, aufnehmen = { kalibBefehl("aufnehmen|$it") }) { anUhrNachricht(Pfade.AKTIV, it.toByteArray(Charsets.UTF_8)) }
            Gruppe(T("Anfall-Profile"))
            ProfileBereich(aktiv) { anUhrNachricht(Pfade.AKTIV, it.toByteArray(Charsets.UTF_8)) }
            Text(T("Uhr am Arm"), fontWeight = FontWeight.Medium)
            Umschalter(listOf("–", T("links"), T("rechts")), when (d.arm) { "L" -> 1; "R" -> 2; else -> 0 }) {
                aendern(d.copy(arm = when (it) { 1 -> "L"; 2 -> "R"; else -> "" }))
            }
            Text(T("nur zur Information – wird bei Beispielen mitgespeichert"), style = MaterialTheme.typography.bodySmall)
            Gruppe(T("Nachtragen"))
            NachtragenBereich(aktiv?.namen.orEmpty(), d.aufzeichnung, ::gesundheitHolen) { anUhrNachricht(Pfade.AKTIV, it.toByteArray(Charsets.UTF_8)) }

            }

            // ---------- Sturzerkennung ----------
            if (b == "sturz") {
            Ueberschrift(T("Sturzerkennung"))
            Schalter(T("Sturzerkennung"), d.sturz) { aendern(d.copy(sturz = it)) }
            if (d.sturz) {
                Text(T("Empfindlichkeit"), fontWeight = FontWeight.Medium)
                Umschalter(listOf(T("Niedrig"), T("Mittel"), T("Hoch")), d.sturzStufe) { aendern(d.copy(sturzStufe = it)) }
                Text(
                    when (d.sturzStufe) {
                        0 -> T("Niedrig: nur harte Stürze – weniger Fehlalarme.")
                        2 -> T("Hoch: auch leichtere Stürze – evtl. mehr Fehlalarme.")
                        else -> T("Mittel: Mitte zwischen Alltag und Sturz.")
                    },
                    style = MaterialTheme.typography.bodySmall
                )
                Zahl(T("Ruhe danach"), "${d.sturzRuhe} s",
                    { aendern(d.copy(sturzRuhe = (d.sturzRuhe - 5).coerceAtLeast(5))) },
                    { aendern(d.copy(sturzRuhe = (d.sturzRuhe + 5).coerceAtMost(30))) })
                Schalter(T("Nach Aufprall empfindlicher"), d.nachSturz) { aendern(d.copy(nachSturz = it)) }
                if (d.nachSturz) {
                    Zahl(T("Grenze danach"), "${d.nachSturzProzent} %",
                        { aendern(d.copy(nachSturzProzent = (d.nachSturzProzent - 10).coerceAtLeast(30))) },
                        { aendern(d.copy(nachSturzProzent = (d.nachSturzProzent + 10).coerceAtMost(100))) })
                    Zahl(T("für"), "${d.nachSturzSekunden} s",
                        { aendern(d.copy(nachSturzSekunden = (d.nachSturzSekunden - 10).coerceAtLeast(10))) },
                        { aendern(d.copy(nachSturzSekunden = (d.nachSturzSekunden + 10).coerceAtMost(300))) })
                    Text(T("Sturz, danach Anfall: Zucken mit eingeklemmtem Arm ist oft schwächer – nach einem Aufprall gilt eine niedrigere Stärke-Grenze."),
                        style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    if (d.sturzFall > 0f)
                        T("Kalibriert: Alltag {0} g · Sturz {1} g → Grenze {2} g", "%.1f".format(d.sturzAlltag),
                            "%.1f".format(d.sturzFall), "%.1f".format(d.sturzGrenze))
                    else
                        T("Nicht kalibriert – Standard-Grenze {0} g.", "%.1f".format(d.sturzGrenze)),
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedButton(onClick = { kalibBefehl("oeffnen|STURZ") }) {
                    Text(if (d.sturzFall > 0f) T("Sturz neu kalibrieren") else T("Sturz kalibrieren"))
                }
            }

            }

            // ---------- Kalibrierung ----------
            if (b == "kalib") {
            Ueberschrift(T("Kalibrierung"))
            Zahl(T("Durchläufe"), "${d.kalibDurchlaeufe}",
                { aendern(d.copy(kalibDurchlaeufe = (d.kalibDurchlaeufe - 1).coerceAtLeast(1))) },
                { aendern(d.copy(kalibDurchlaeufe = (d.kalibDurchlaeufe + 1).coerceAtMost(5))) })
            Zahl(T("Dauer je Durchlauf"), "${d.kalibDauer} s",
                { aendern(d.copy(kalibDauer = (d.kalibDauer - if (d.kalibDauer > 30) 15 else 5).coerceAtLeast(5))) },
                { aendern(d.copy(kalibDauer = (d.kalibDauer + if (d.kalibDauer >= 30) 15 else 5).coerceAtMost(180))) })
            Zahl(T("Pause dazwischen"), "${d.kalibPause} s",
                { aendern(d.copy(kalibPause = (d.kalibPause - 1).coerceAtLeast(3))) },
                { aendern(d.copy(kalibPause = (d.kalibPause + 1).coerceAtMost(30))) })
            Text(
                T("Jeder Durchlauf wird einzeln gemessen. Piepton + Vibration bei Start und Ende.") + " " +
                    T("Gesteuert wird hier am Handy, gemessen an der Uhr – Uhr am Handgelenk tragen."),
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Aktion(T("Anfall kalibrieren")) { kalibBefehl("oeffnen|ANFALL") }
                Aktion(T("Sturz kalibrieren")) { kalibBefehl("oeffnen|STURZ") }
            }
            // Alltag (kein Anfall): Bewegung aus der Liste wählen oder eigenen Namen anlegen, dann an der Uhr nachstellen
            var alltagWahl by remember { mutableStateOf(false) }
            var alltagEigen by remember { mutableStateOf(false) }
            Row { Aktion(T("Alltag aufnehmen (kein Anfall)")) { alltagWahl = true } }
            if (alltagWahl) AlertDialog(
                onDismissRequest = { alltagWahl = false },
                title = { Text(T("Alltag aufnehmen")) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(T("Bewegung wählen und an der Uhr nachstellen – wird als „kein Anfall“ gelernt."),
                            style = MaterialTheme.typography.bodySmall)
                        for (n in aktiv?.namen.orEmpty().filter { it != "Anfall" && it != "Sturz" && it != "Unbenannt" })
                            TextButton(onClick = { alltagWahl = false; kalibBefehl("aufnehmen|$n") }) { Text(T(n)) }
                        TextButton(onClick = { alltagWahl = false; alltagEigen = true }) { Text(T("＋ Eigener Name …")) }
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { alltagWahl = false }) { Text(T("Abbrechen")) } }
            )
            if (alltagEigen) EigenerNameDialog({ alltagEigen = false }) { n -> alltagEigen = false; kalibBefehl("aufnehmen|$n") }
            if (d.kalibAnfall.isNotEmpty()) {
                Text(
                    T("Letzte Anfall-Kalibrierung ({0}):",
                        java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(d.kalibAnfallZeit))),
                    fontWeight = FontWeight.Medium
                )
                for (k in d.kalibAnfall) {
                    Text(
                        T(k.name) + ": " + T("Ø {0} ± {1} · {2} ± {3} Hz", "%.1f".format(k.mittel), "%.1f".format(k.streuung),
                            "%.1f".format(k.hz), "%.1f".format(k.hzStreuung)),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            OutlinedButton(onClick = {
                aendern(d.copy(kalibDurchlaeufe = 3, kalibDauer = 10, kalibPause = 8, kalibKurz = true))
            }) { Text(T("Empfehlung wiederherstellen")) }

            }

            // ---------- Energiesparen ----------
            if (b == "energie") {
            Ueberschrift(T("Energiesparen"))
            Zahl(T("Messwerte abholen alle"), "${d.abholen} s",
                { aendern(d.copy(abholen = (d.abholen - 1).coerceAtLeast(1))) },
                { aendern(d.copy(abholen = (d.abholen + 1).coerceAtMost(10))) })
            if (!d.wachHalten) {
                Zahl(T("Zeit-Wecker alle"), "${d.wecker} s",
                    { aendern(d.copy(wecker = (d.wecker - 5).coerceAtLeast(10))) },
                    { aendern(d.copy(wecker = (d.wecker + 5).coerceAtMost(60))) })
                Text(T("spätestens so oft wird die Uhr geweckt – so lange kann ein Alarm höchstens später kommen"),
                    style = MaterialTheme.typography.bodySmall)
            }
            Zahl(T("Handy-Erreichbarkeit prüfen alle"), "${d.erreichbar} min",
                { aendern(d.copy(erreichbar = (d.erreichbar - 1).coerceAtLeast(1))) },
                { aendern(d.copy(erreichbar = (d.erreichbar + 1).coerceAtMost(15))) })
            Text(T("Messrate Sturzerkennung"), fontWeight = FontWeight.Medium)
            Umschalter(listOf("25 / s", "50 / s"), if (d.sturzRate <= 25) 0 else 1) {
                aendern(d.copy(sturzRate = if (it == 0) 25 else 50))
            }
            Text(
                T("25 spart Akku – erst nach erfolgreichem Sturztest wählen") + ". " +
                    T("Tipp: Energiesparmodus der Uhr aus lassen, Bluetooth zum Handy an lassen."),
                style = MaterialTheme.typography.bodySmall
            )
            Schalter(T("Pause, wenn nicht getragen"), d.pauseAbgenommen) { aendern(d.copy(pauseAbgenommen = it)) }
            Schalter(T("Pause beim Laden"), d.pauseLaden) { aendern(d.copy(pauseLaden = it)) }
            if (d.pauseAbgenommen) Zahl(T("Erinnern nach"), if (d.erinnernMin == 0) T("nie") else "${d.erinnernMin} min",
                { aendern(d.copy(erinnernMin = (d.erinnernMin - 15).coerceAtLeast(0))) },
                { aendern(d.copy(erinnernMin = (d.erinnernMin + 15).coerceAtMost(120))) })
            Text(T("Abgenommen (nach 5 s) oder am Ladegerät: keine Messung, kein Puls – geht von selbst weiter, sobald du die Uhr wieder trägst."),
                style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = {
                aendern(d.copy(wachHalten = false, abholen = 5, erreichbar = 5, sturzRate = 50, wecker = 20,
                    pauseAbgenommen = true, pauseLaden = true, erinnernMin = 30))
            }) { Text(T("Empfehlung wiederherstellen")) }
            // Nur zur Fehlersuche – kostet viel Akku, daher unten und mit Warnung
            Schalter(T("Diagnose: Uhr ständig wach halten"), d.wachHalten) { aendern(d.copy(wachHalten = it)) }
            Text(
                if (d.wachHalten) T("⚠ An: Prozessor immer wach – kostet ca. 3 % Akku pro Stunde. Nur zur Fehlersuche.")
                else T("Aus (empfohlen): „Schlafen + Wecken“ – die Uhr schläft, der Sensor sammelt, Wecker holen die Werte ab."),
                style = MaterialTheme.typography.bodySmall,
                color = if (d.wachHalten) MaterialTheme.colorScheme.error else Color.Unspecified
            )

            }

            // ---------- Anzeige ----------
            if (b == "anzeige") {
            Ueberschrift(T("Anzeige"))
            SprachWahl(T("Sprache (Uhr und Handy)"), d.sprache) { aendern(d.copy(sprache = it)) }
            Text(T("Schriftgröße (nur Handy-App)"), fontWeight = FontWeight.Medium)
            Umschalter(SCHRIFT_NAMEN, schriftStufe) {
                schriftStufe = it
                anzeigePrefs.edit().putInt("schrift", it).apply()
            }
            Text(
                T("Normal = so groß, wie die Schrift im Handy eingestellt ist."),
                style = MaterialTheme.typography.bodySmall
            )

            }

            // ---------- Über EpiEye ----------
            if (b == "ueber") {
            Ueberschrift(T("Über EpiEye"))
            Text(T("Version {0}", Sicherheitshinweis.versionLang(this@MainActivity)), fontWeight = FontWeight.Medium)
            Text(T("Kein Medizinprodukt – Grenzen der App, Version und Lizenz."), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { hinweisAnsehen = true }) { Text(T("Sicherheitshinweis und Lizenz")) }
            var updatesAn by remember { mutableStateOf(Updates.an(this@MainActivity)) }
            Schalter(T("Nach Updates suchen"), updatesAn) { updatesAn = it; Updates.anSetzen(this@MainActivity, it) }
            Text(
                T("Fragt höchstens einmal am Tag bei GitHub nach einer neuen Version. Dabei werden keine persönlichen Daten gesendet – GitHub sieht nur die IP-Adresse."),
                style = MaterialTheme.typography.bodySmall
            )
            var sucht by remember { mutableStateOf(false) }
            OutlinedButton(enabled = !sucht, onClick = {
                sucht = true
                Updates.pruefen(this@MainActivity, manuell = true) { text ->
                    sucht = false
                    if (text != null) android.widget.Toast.makeText(this@MainActivity, text, android.widget.Toast.LENGTH_LONG).show()
                }
            }) { Text(if (sucht) T("Suche …") else T("Jetzt nach Updates suchen")) }

            HorizontalDivider()
            Text(T("Messdaten exportieren"), fontWeight = FontWeight.Bold)
            Text(T("Holt Messwerte, Aufnahmen, Lern-Beispiele, Einstellungen und Verlauf von der Uhr als ZIP-Datei – zum Aufheben oder zur Auswertung. Enthält Gesundheitsdaten: nur an Menschen schicken, denen du vertraust."),
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !Export.laeuft, onClick = { Export.anfordern(this@MainActivity) }) {
                    Text(if (Export.laeuft) T("Läuft …") else T("Von der Uhr holen"))
                }
                if (Export.datei != null && !Export.laeuft) Button(onClick = { Export.teilen(this@MainActivity) }) { Text(T("Teilen")) }
            }
            if (Export.datei != null && !Export.laeuft) {
                OutlinedButton(onClick = { Export.anonymTeilen(this@MainActivity) }) { Text(T("Anonym teilen (für die Forschung)")) }
                Text(T("Ohne Namen, Kontakte, Medikamente, SMS und Anrufe – nur Messwerte, Lern-Beispiele und Einstellungen. Zum Hochladen in die EpiEye-Community (GitHub Discussions), damit die Erkennung für alle besser wird."),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (Export.status.isNotBlank()) Text(Export.status, style = MaterialTheme.typography.bodySmall,
                color = if (Export.fehler) ORANGE else Color.Unspecified)

            HorizontalDivider()
            Text(T("Sicherung"), fontWeight = FontWeight.Bold)
            Text(T("Kontakte, Medikamente, Einstellungen, Kalibrierung und Lern-Beispiele als Datei – für ein neues Gerät oder wenn Uhr und Handy neu installiert werden. Wird nur die Uhr neu installiert, bietet die Statusseite das Wiederherstellen von selbst an. Die Datei enthält Namen und Telefonnummern deiner Kontakte."),
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { Sicherung.teilen(this@MainActivity)?.let { meldung(T("Sicherung fehlgeschlagen: {0}", it)) } }) {
                    Text(T("Als Datei sichern"))
                }
                OutlinedButton(onClick = { sicherungWaehlen.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
                    Text(T("Aus Datei wiederherstellen"))
                }
            }
            sicherungPruefen?.let { s ->
                AlertDialog(
                    onDismissRequest = { sicherungPruefen = null },
                    title = { Text(T("Sicherung wiederherstellen?")) },
                    text = { Text(T("Sicherung vom {0}: {1}. Die Einstellungen auf der Uhr werden ersetzt.",
                        Sicherung.datum(s.optLong("zeit")), Sicherung.inhalt(s))) },
                    confirmButton = { TextButton(onClick = { sicherungPruefen = null; sicherungEinspielen(s) }) { Text(T("Wiederherstellen")) } },
                    dismissButton = { TextButton(onClick = { sicherungPruefen = null }) { Text(T("Abbrechen")) } }
                )
            }
            }

            Spacer(Modifier.height(24.dp))
        }

        // ---------- Dialoge ----------
        bearbeiten?.let { index ->
            KontaktDialog(
                start = d.kontakte.getOrNull(index) ?: Kontakt("", ""),
                neu = index < 0,
                onTelefonbuch = { bearbeiten = null; kontaktAusTelefonbuch(index) },
                onAbbrechen = { bearbeiten = null },
                onSpeichern = { k ->
                    val l = d.kontakte.toMutableList()
                    if (index in l.indices) l[index] = k else l.add(k)
                    aendern(d.copy(kontakte = l.take(UhrDaten.MAX_KONTAKTE)))
                    bearbeiten = null
                }
            )
        }
        entfernen?.let { index ->
            val k = d.kontakte.getOrNull(index)
            AlertDialog(
                onDismissRequest = { entfernen = null },
                title = { Text(T("Kontakt entfernen?")) },
                text = { Text(T("{0} wird aus den Notfallkontakten entfernt.", k?.anzeige ?: T("Kontakt"))) },
                confirmButton = {
                    TextButton(onClick = {
                        aendern(d.copy(kontakte = d.kontakte.filterIndexed { i, _ -> i != index }))
                        entfernen = null
                    }) { Text(T("Entfernen"), color = ROT) }
                },
                dismissButton = { TextButton(onClick = { entfernen = null }) { Text(T("Abbrechen")) } }
            )
        }
    }

    @Composable
    private fun KontaktDialog(
        start: Kontakt,
        neu: Boolean,
        onTelefonbuch: () -> Unit,
        onAbbrechen: () -> Unit,
        onSpeichern: (Kontakt) -> Unit
    ) {
        var name by remember { mutableStateOf(start.name) }
        var nummer by remember { mutableStateOf(start.nummer) }
        var sprache by remember { mutableStateOf(start.sprache) }
        AlertDialog(
            onDismissRequest = onAbbrechen,
            title = { Text(if (neu) T("Kontakt hinzufügen") else T("Kontakt ändern")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onTelefonbuch, modifier = Modifier.fillMaxWidth()) {
                        Text(T("Aus Telefonbuch wählen"))
                    }
                    Text(T("oder eintippen:"), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(name, { name = it }, label = { Text(T("Name")) }, singleLine = true)
                    OutlinedTextField(
                        nummer, { nummer = it }, label = { Text(T("Telefonnummer (+49 …)")) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                    )
                    SprachWahl(T("SMS-Sprache"), sprache) { sprache = it }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = nummer.isNotBlank(),
                    onClick = { onSpeichern(Kontakt(name.trim(), nummer.filter { it.isDigit() || it == '+' }, sprache)) }
                ) { Text(T("Speichern")) }
            },
            dismissButton = { TextButton(onClick = onAbbrechen) { Text(T("Abbrechen")) } }
        )
    }

    // =====================================================================
    // Medikamente
    // =====================================================================

    @Composable
    private fun MedikamenteSeite(modifier: Modifier) {
        val d = daten
        if (d == null) {
            Column(modifier.fillMaxSize().padding(16.dp)) {
                Text(T("Medikamente"), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                Text(T("Noch keine Daten von der Uhr. Bitte die Uhr-App einmal öffnen."))
            }
            return
        }
        var bearbeiten by remember { mutableStateOf<Medikament?>(null) }
        var neu by remember { mutableStateOf(false) }
        var entfernen by remember { mutableStateOf<Medikament?>(null) }

        androidx.activity.compose.BackHandler { tab = 1 }
        Column(
            modifier = modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TextButton(onClick = { tab = 1 }) { Text(T("‹ Einstellungen")) }
            Text(T("Medikamente"), style = MaterialTheme.typography.headlineSmall)

            // Offene Einnahmen (Erinnerung läuft gerade) – mit großen Knöpfen
            val offen = remember(MedHandy.stand) { MedHandy.offene(this@MainActivity) }
            for (o in offen) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(T("💊 Jetzt einnehmen: {0}", o.name), fontWeight = FontWeight.Bold, color = ORANGE)
                        if (o.text.isNotBlank()) Text(o.text, style = MaterialTheme.typography.bodyMedium)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { MedHandy.aktion(this@MainActivity, "genommen", o.id, o.geplant, o.knoten) },
                                modifier = Modifier.weight(1f)) { Text(T("Genommen ✓"), maxLines = 1) }
                            OutlinedButton(onClick = { MedHandy.aktion(this@MainActivity, "spaeter", o.id, o.geplant, o.knoten) },
                                modifier = Modifier.weight(1f)) { Text(T("Später"), maxLines = 1) }
                        }
                    }
                }
            }

            Text(T("Die Uhr erinnert zur Uhrzeit (Vibration + „Genommen ✓ / Später“), auch wenn die App geschlossen ist."),
                style = MaterialTheme.typography.bodySmall)

            if (d.medikamente.isEmpty()) Text(T("Noch keine Medikamente eingetragen."), color = ORANGE)
            for (m in d.medikamente) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text((if (m.ohneZeit) "📋 " else if (m.aktiv) "💊 " else "⏸ ") + m.name, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${m.zeitenText} · ${m.tageText}", style = MaterialTheme.typography.bodyMedium)
                        val zusatz = listOf(m.hinweisLang(), m.notiz).filter { it.isNotBlank() }
                        if (zusatz.isNotEmpty()) Text(zusatz.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Aktion(T("✎ Ändern")) { bearbeiten = m; neu = false }
                            Aktion(T("✕ Entfernen"), farbe = ROT) { entfernen = m }
                        }
                    }
                }
            }
            Button(onClick = { bearbeiten = Medikament(); neu = true }, modifier = Modifier.fillMaxWidth()) {
                Text(T("+ Medikament hinzufügen"))
            }

            Ueberschrift(T("Notfall-SMS"))
            Schalter(T("Medikamentenliste mitschicken"), d.medInSms) { aendern(d.copy(medInSms = it)) }
            Text(T("Beim Notruf bekommen die Kontakte eine extra SMS mit allen Medikamenten (Name, Zeiten, Hinweis, Notiz) – Info für Helfer und Sanitäter."),
                style = MaterialTheme.typography.bodySmall)

            Ueberschrift(T("Erinnern"))
            TonWahl(T("Ton"), d.medKlang) { aendern(d.copy(medKlang = it)) }
            Schalter(T("Verpasst → SMS an 1. Notfallkontakt"), d.medVerpasstSms) { aendern(d.copy(medVerpasstSms = it)) }
            Zahl(T("Später"), "${d.medSpaeter} min",
                { aendern(d.copy(medSpaeter = (d.medSpaeter - 5).coerceAtLeast(5))) },
                { aendern(d.copy(medSpaeter = (d.medSpaeter + 5).coerceAtMost(60))) })
            Zahl(T("Nachhaken nach"), "${d.medNachhaken} min",
                { aendern(d.copy(medNachhaken = (d.medNachhaken - 10).coerceAtLeast(10))) },
                { aendern(d.copy(medNachhaken = (d.medNachhaken + 10).coerceAtMost(120))) })
            Zahl(T("Nachhaken"), "${d.medNachhakenAnzahl}×",
                { aendern(d.copy(medNachhakenAnzahl = (d.medNachhakenAnzahl - 1).coerceAtLeast(0))) },
                { aendern(d.copy(medNachhakenAnzahl = (d.medNachhakenAnzahl + 1).coerceAtMost(5))) })
            Text(T("Ohne Reaktion erinnert die Uhr erneut; danach steht „verpasst“ im Verlauf (Filter „Medikamente“)."),
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(24.dp))
        }

        bearbeiten?.let { start ->
            MedDialog(start, neu, onAbbrechen = { bearbeiten = null }) { m ->
                val liste = d.medikamente.toMutableList()
                val i = liste.indexOfFirst { it.id == m.id }
                if (i >= 0) liste[i] = m else liste.add(m)
                aendern(d.copy(medikamente = liste))
                bearbeiten = null
            }
        }
        entfernen?.let { m ->
            AlertDialog(
                onDismissRequest = { entfernen = null },
                title = { Text(T("{0} entfernen?", m.name)) },
                text = { Text(T("Die Erinnerungen für dieses Medikament werden gelöscht.")) },
                confirmButton = {
                    TextButton(onClick = {
                        aendern(d.copy(medikamente = d.medikamente.filter { it.id != m.id }))
                        entfernen = null
                    }) { Text(T("Entfernen"), color = ROT) }
                },
                dismissButton = { TextButton(onClick = { entfernen = null }) { Text(T("Abbrechen")) } }
            )
        }
    }

    @Composable
    private fun MedDialog(start: Medikament, neu: Boolean, onAbbrechen: () -> Unit, onSpeichern: (Medikament) -> Unit) {
        var m by remember { mutableStateOf(start) }
        AlertDialog(
            onDismissRequest = onAbbrechen,
            title = { Text(if (neu) T("Medikament hinzufügen") else T("Medikament ändern")) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(m.name, { m = m.copy(name = it) }, label = { Text(T("Name, z. B. Levetiracetam 500 mg")) }, singleLine = true)

                    Text(T("Uhrzeiten"), fontWeight = FontWeight.Medium)
                    m.zeiten.forEachIndexed { i, z ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                android.app.TimePickerDialog(this@MainActivity, { _, h, min ->
                                    m = m.copy(zeiten = m.zeiten.toMutableList().also { it[i] = h * 60 + min }.distinct().sorted())
                                }, z / 60, z % 60, true).show()
                            }) { Text("🕗 " + Medikament.zeitText(z)) }
                            TextButton(onClick = {
                                m = m.copy(zeiten = m.zeiten.filterIndexed { j, _ -> j != i })
                            }) { Text("✕", color = ROT) }
                        }
                    }
                    TextButton(onClick = {
                        val letzte = m.zeiten.lastOrNull() ?: (8 * 60)
                        m = m.copy(zeiten = (m.zeiten + ((letzte + 12 * 60) % (24 * 60))).distinct().sorted())
                    }) { Text(T("+ Uhrzeit")) }
                    if (m.zeiten.isEmpty()) Text(
                        T("Ohne Uhrzeit: keine Erinnerung – nur gespeichert (z. B. bei Bedarf). Die Bedingung in die Notiz schreiben."),
                        style = MaterialTheme.typography.bodySmall
                    )

                    if (m.zeiten.isNotEmpty()) Text(T("Wochentage"), fontWeight = FontWeight.Medium)
                    if (m.zeiten.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Medikament.TAGE_KURZ.forEachIndexed { i, tag ->
                            val an = m.tage and (1 shl i) != 0
                            Box(
                                Modifier.weight(1f).height(34.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (an) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                                    .clickable { m = m.copy(tage = m.tage xor (1 shl i)) },
                                contentAlignment = Alignment.Center
                            ) { Text(T(tag), style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                        }
                    }

                    Text(T("Einnahme"), fontWeight = FontWeight.Medium)
                    Umschalter(Medikament.HINWEISE.map { T(it) }, m.hinweis) { m = m.copy(hinweis = it) }

                    OutlinedTextField(m.notiz, { m = m.copy(notiz = it) },
                        label = { Text(if (m.zeiten.isEmpty()) T("Bedingung, z. B. wenn Blutdruck über 140") else T("Notiz (optional)")) },
                        singleLine = true)
                    if (m.zeiten.isNotEmpty()) Schalter(T("Erinnerung aktiv"), m.aktiv) { m = m.copy(aktiv = it) }
                }
            },
            confirmButton = {
                TextButton(enabled = m.name.isNotBlank() && (m.zeiten.isEmpty() || m.tage != 0), onClick = { onSpeichern(m.copy(name = m.name.trim())) }) {
                    Text(T("Speichern"))
                }
            },
            dismissButton = { TextButton(onClick = onAbbrechen) { Text(T("Abbrechen")) } }
        )
    }

    /** Ton auswählen: antippen = nächster Ton. Gespielt wird auf der Uhr (Vorhören dort beim Auswählen). */
    @Composable
    private fun TonWahl(text: String, wahl: Int, onWahl: (Int) -> Unit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f))
            OutlinedButton(onClick = { onWahl((wahl + 1) % KLANG_NAMEN.size) }) {
                Text("🔔 " + KLANG_NAMEN[wahl.coerceIn(0, KLANG_NAMEN.size - 1)] + "  ▸", maxLines = 1)
            }
        }
    }

    private fun halb(wert: Float) = (wert * 2).roundToInt() / 2f

    /** Sprache wählen: "" = wie System, sonst eine feste Sprache. Klappt eine Liste auf. */
    @Composable
    private fun SprachWahl(text: String, code: String, onWahl: (String) -> Unit) {
        var offen by remember { mutableStateOf(false) }
        fun name(c: String) = if (c.isBlank()) T("Wie System ({0})", Sprache.system().anzeige)
            else Sprache.von(c)?.anzeige ?: c
        // Beschriftung über der Auswahl – nebeneinander wurde sie vom breiten Knopf zusammengedrückt (Text senkrecht)
        Column(Modifier.fillMaxWidth()) {
            Text(text, fontWeight = FontWeight.Medium)
            Box {
                OutlinedButton(onClick = { offen = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("🌐 " + name(code) + "  ▾", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                DropdownMenu(expanded = offen, onDismissRequest = { offen = false }) {
                    for (c in listOf("") + Sprache.entries.map { it.code }) {
                        DropdownMenuItem(
                            text = { Text((if (c == code) "✓ " else "") + name(c)) },
                            onClick = { offen = false; onWahl(c) }
                        )
                    }
                }
            }
        }
    }

    /** Kleine Zwischenüberschrift innerhalb eines Bereichs. */
    @Composable
    private fun Gruppe(text: String) {
        Spacer(Modifier.height(4.dp))
        Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
    }

    /** Eigener Erkenner einer Anfallsart (fokal motorisch, hyperkinetisch). */
    @Composable
    private fun ErkennerBereich(id: String, d: UhrDaten, aendern: (UhrDaten) -> Unit) {
        val w = d.erkennerWerte(id)
        fun setzen(n: ErkennerWerte) = aendern(d.copy(erkenner = d.erkenner + (id to n.begrenzt())))
        Text(Anfallsarten.erkennerHinweis(id), style = MaterialTheme.typography.bodySmall)
        Zahl(T("Stärke ab"), "%.0f".format(w.staerke), { setzen(w.copy(staerke = w.staerke - 1f)) }, { setzen(w.copy(staerke = w.staerke + 1f)) })
        Zahl(T("Rhythmus ab"), "%.1f Hz".format(w.hzMin),
            { setzen(w.copy(hzMin = halb(w.hzMin - 0.5f))) },
            { setzen(w.copy(hzMin = halb(w.hzMin + 0.5f).coerceAtMost(w.hzMax - 0.5f))) })
        Zahl(T("Rhythmus bis"), "%.1f Hz".format(w.hzMax),
            { setzen(w.copy(hzMax = halb(w.hzMax - 0.5f).coerceAtLeast(w.hzMin + 0.5f))) },
            { setzen(w.copy(hzMax = halb(w.hzMax + 0.5f))) })
        Zahl(T("Alarm nach"), "${w.alarmNach} s", { setzen(w.copy(alarmNach = w.alarmNach - 1)) }, { setzen(w.copy(alarmNach = w.alarmNach + 1)) })
        Schalter(T("Schritte als Filter"), w.schritte) { setzen(w.copy(schritte = it)) }
        if (w.schritte) Schalter(T("Schritt-Filter auch nachts"), w.schritteNachts) { setzen(w.copy(schritteNachts = it)) }
        Schalter(T("Aus Beispielen lernen"), w.lernen) { setzen(w.copy(lernen = it)) }
        Schalter(T("Puls bestätigt Anfall"), w.puls) { setzen(w.copy(puls = it)) }
        OutlinedButton(onClick = { setzen(Anfallsarten.standard(id)) }) { Text(T("Empfehlung wiederherstellen")) }
    }

    /** Puls: dauerhaft messen, Anstieg, Puls-Alarm (fokal mit Bewusstseinsstörung). */
    @Composable
    private fun PulsBereich(d: UhrDaten, aendern: (UhrDaten) -> Unit) {
        Text(if (d.ruhePuls > 0) T("Ruhepuls: {0} bpm", d.ruhePuls) else T("Ruhepuls: wird noch ermittelt (einige Minuten Ruhe)"))
        Zahl(T("Ruhepuls messen alle"), if (d.pulsStichprobe == 0) T("aus") else "${d.pulsStichprobe} min",
            { aendern(d.copy(pulsStichprobe = (d.pulsStichprobe - 5).coerceAtLeast(0))) },
            { aendern(d.copy(pulsStichprobe = (d.pulsStichprobe + 5).coerceAtMost(60))) })
        Text(T("Kurzmessung (ca. 40 s), wenn die Uhr ruhig ist – kostet kaum Akku. Bei Verdacht und Alarm misst die Uhr immer."),
            style = MaterialTheme.typography.bodySmall)
        Zahl(T("Bestätigt ab"), "+${d.pulsProzent} %",
            { aendern(d.copy(pulsProzent = (d.pulsProzent - 5).coerceAtLeast(10))) },
            { aendern(d.copy(pulsProzent = (d.pulsProzent + 5).coerceAtMost(50))) })
        Text(T("„Puls bestätigt Anfall“: Puls so viel über dem Ruhepuls oder über 100 bpm (Studien: Anfall-Tachykardie ab 20 % bzw. 100 bpm)."),
            style = MaterialTheme.typography.bodySmall)
        Schalter(T("Puls dauerhaft messen"), d.pulsDauerhaft) { aendern(d.copy(pulsDauerhaft = it)) }
        Text(
            if (d.pulsDauerhaft) T("Kostet zusätzlich Akku (noch nicht gemessen). Nötig für den Puls-Alarm.")
            else T("Nur für den Puls-Alarm nötig (fokal mit Bewusstseinsstörung)."),
            style = MaterialTheme.typography.bodySmall,
            color = if (d.pulsDauerhaft) ORANGE else Color.Unspecified
        )
        val test = System.currentTimeMillis() < d.pulsTestBis
        if (test) {
            Text(T("Test ohne Puls bis {0}", java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY).format(java.util.Date(d.pulsTestBis))), color = ORANGE)
            OutlinedButton(onClick = { aendern(d.copy(pulsTestBis = 0L)) }) { Text(T("Test ohne Puls beenden")) }
        } else {
            OutlinedButton(onClick = { aendern(d.copy(pulsTestBis = System.currentTimeMillis() + 3_600_000L)) }) {
                Text(T("Erkennung ohne Puls testen (1 h)"))
            }
        }
        Text(T("Zum Nachstellen: Der Puls ist dabei normal – so prüfst du nur die Bewegung. Endet nach 1 h von selbst."),
            style = MaterialTheme.typography.bodySmall)
        Gruppe(T("Puls-Alarm"))
        val fb = Anfallsarten.PULS_ART in d.anfallsarten
        Text(
            if (fb) T("Für „Fokal mit Bewusstseinsstörung“: Puls plötzlich erhöht, kaum Bewegung, vorher keine Schritte → Countdown. Wer reagiert, drückt „Mir geht's gut“.")
            else T("Nur aktiv, wenn „Fokal mit Bewusstseinsstörung“ gewählt ist."),
            style = MaterialTheme.typography.bodySmall
        )
        if (fb && !d.pulsDauerhaft) Text(T("⚠ Braucht „Puls dauerhaft messen“."), color = ORANGE)
        Zahl(T("Puls-Alarm ab"), "+${d.pulsAnstieg} bpm",
            { aendern(d.copy(pulsAnstieg = (d.pulsAnstieg - 5).coerceAtLeast(10))) },
            { aendern(d.copy(pulsAnstieg = (d.pulsAnstieg + 5).coerceAtMost(60))) })
        Zahl(T("Puls-Alarm nach"), "${d.pulsAlarmSek} s",
            { aendern(d.copy(pulsAlarmSek = (d.pulsAlarmSek - 5).coerceAtLeast(10))) },
            { aendern(d.copy(pulsAlarmSek = (d.pulsAlarmSek + 5).coerceAtMost(120))) })
        Zahl(T("Ohne Schritte seit"), "${d.pulsOhneSchritte} min",
            { aendern(d.copy(pulsOhneSchritte = (d.pulsOhneSchritte - 1).coerceAtLeast(1))) },
            { aendern(d.copy(pulsOhneSchritte = (d.pulsOhneSchritte + 1).coerceAtMost(15))) })
        Text(T("Nach Gehen oder Sport bleibt der Puls eine Weile hoch – so lange gibt es keinen Puls-Alarm."),
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { aendern(d.copy(pulsAnstieg = 30, pulsProzent = 20, pulsStichprobe = 10, pulsAlarmSek = 20, pulsOhneSchritte = 5)) }) {
            Text(T("Empfehlung wiederherstellen"))
        }
    }

    /** Übersicht der Einstellungen: eine Zeile je Bereich mit Kurzfassung (wie auf der Uhr). */
    @Composable
    private fun EinstellungenUebersicht(d: UhrDaten) {
        val n = d.kontakte.size
        BereichZeile(T("Notfallkontakte"),
            if (n == 0) T("Noch keine – bitte eintragen") else if (n == 1) T("1 Kontakt") else T("{0} Kontakte", n),
            warnung = n == 0) { einstBereich = "kontakte" }
        BereichZeile(T("Alarm"), listOf(
            if (d.ueberHandy) T("über Handy") else T("nur Uhr"),
            if (d.alle) T("alle") else T("bis jemand abnimmt"),
            "${d.countdown} s").joinToString(" · ")) { einstBereich = "alarm" }
        BereichZeile(T("Meine Anfallsarten"), Anfallsarten.kurz(d.anfallsarten), warnung = d.anfallsarten.isEmpty()) { einstBereich = "anfallsarten" }
        val med = d.medikamente.size
        BereichZeile(T("Medikamente"),
            if (med == 0) T("Noch keine Medikamente") else if (med == 1) T("1 Medikament") else T("{0} Medikamente", med)) { tab = 4 }
        BereichZeile(T("Erkennung"), T("Stärke {0} · {1}–{2} Hz · {3} s", "%.0f".format(d.staerke),
            "%.1f".format(d.hzMin), "%.1f".format(d.hzMax), d.alarmNach)) { einstBereich = "erkennung" }
        BereichZeile(T("Puls"),
            (if (System.currentTimeMillis() < d.pulsTestBis) T("Test ohne Puls") + " · " else "") +
                (if (d.pulsDauerhaft) T("dauerhaft") else if (d.pulsStichprobe > 0) T("Ruhepuls alle {0} min", d.pulsStichprobe) else T("nur bei Verdacht")) +
                " · " + T("bestätigt ab +{0} %", d.pulsProzent),
            warnung = System.currentTimeMillis() < d.pulsTestBis) { einstBereich = "puls" }
        BereichZeile(T("Aktivitäten & Lernen"),
            (if (d.lernen) T("An") else T("Aus")) + (aktiv?.namen?.size?.let { " · " + T("{0} Aktivitäten", it) } ?: "")) { einstBereich = "lernen" }
        val stufen = listOf(T("Niedrig"), T("Mittel"), T("Hoch"))
        BereichZeile(T("Sturzerkennung"),
            if (!d.sturz) T("aus")
            else T("{0} · ab {1} g · {2}", stufen[d.sturzStufe.coerceIn(0, 2)], "%.1f".format(d.sturzGrenze),
                if (d.sturzFall > 0f) T("kalibriert") else T("Standard"))) { einstBereich = "sturz" }
        BereichZeile(T("Kalibrierung"), T("{0} × {1} s · Pause {2} s", d.kalibDurchlaeufe, d.kalibDauer, d.kalibPause)) { einstBereich = "kalib" }
        BereichZeile(T("Energiesparen"),
            (if (d.wachHalten) T("⚠ ständig wach") + " · " else "") +
                T("alle {0} s · {1} min · Sturz {2}/s", d.abholen, d.erreichbar, d.sturzRate),
            warnung = d.wachHalten) { einstBereich = "energie" }
        BereichZeile(T("Anzeige"),
            (if (d.sprache.isBlank()) T("Wie System ({0})", Sprache.system().anzeige)
             else Sprache.entries.firstOrNull { it.code == d.sprache }?.anzeige ?: d.sprache) +
                " · " + SCHRIFT_NAMEN.getOrElse(schriftStufe) { "" }) { einstBereich = "anzeige" }
        BereichZeile(T("Über EpiEye"), T("Kein Medizinprodukt · Lizenz")) { einstBereich = "ueber" }
    }

    /** Eine Zeile der Übersicht: Titel, Kurzfassung (orange = bitte ansehen), Pfeil. */
    @Composable
    private fun BereichZeile(titel: String, kurz: String, warnung: Boolean = false, onClick: () -> Unit) {
        Card(Modifier.fillMaxWidth().clickable { onClick() }) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(titel, style = MaterialTheme.typography.titleSmall)
                    Text(kurz, style = MaterialTheme.typography.bodySmall,
                        color = if (warnung) ORANGE else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    @Composable
    private fun Ueberschrift(text: String) {
        Spacer(Modifier.height(8.dp))
        Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        HorizontalDivider()
    }

    @Composable
    private fun Feld(titel: String, wert: String, onChange: (String) -> Unit) {
        OutlinedTextField(
            value = wert, onValueChange = onChange, label = { Text(titel) },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
    }

    @Composable
    private fun Schalter(text: String, an: Boolean, onChange: (Boolean) -> Unit) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text, modifier = Modifier.weight(1f))
            Switch(checked = an, onCheckedChange = onChange)
        }
    }

    @Composable
    private fun Zahl(text: String, wert: String, minus: () -> Unit, plus: () -> Unit) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = minus) { Text("−") }
            Text(wert, modifier = Modifier.width(64.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            OutlinedButton(onClick = plus) { Text("+") }
        }
    }

    @Composable
    private fun Wahl(text: String, gewaehlt: Boolean, onClick: () -> Unit) {
        if (gewaehlt) Button(onClick = onClick) { Text(text, maxLines = 1, softWrap = false) }
        else OutlinedButton(onClick = onClick) { Text(text, maxLines = 1, softWrap = false) }
    }

    /** Knopf in einer Aktionszeile: alle gleich breit, Text immer einzeilig. */
    @Composable
    private fun RowScope.Aktion(
        text: String, aktiv: Boolean = true, farbe: Color = Color.Unspecified, onClick: () -> Unit
    ) {
        OutlinedButton(
            onClick = onClick, enabled = aktiv,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
        ) {
            Text(
                text, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge,
                color = if (aktiv) farbe else Color.Unspecified
            )
        }
    }

    /** Kompakter Umschalter: alle Möglichkeiten nebeneinander in einer Zeile, gleich breit. */
    @Composable
    private fun Umschalter(optionen: List<String>, gewaehlt: Int, onWahl: (Int) -> Unit) {
        val farben = MaterialTheme.colorScheme
        Row(
            Modifier.fillMaxWidth().height(40.dp)
                .clip(RoundedCornerShape(50))
                .border(1.dp, farben.outline, RoundedCornerShape(50))
        ) {
            optionen.forEachIndexed { i, text ->
                val aktiv = i == gewaehlt
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .background(if (aktiv) farben.secondaryContainer else Color.Transparent)
                        .clickable { onWahl(i) }
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        (if (aktiv) "✓ " else "") + text,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (aktiv) farben.onSecondaryContainer else farben.onSurface,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
                    )
                }
                if (i < optionen.size - 1)
                    Box(Modifier.width(1.dp).fillMaxHeight().background(farben.outline))
            }
        }
    }

    // =====================================================================
    // Verlauf
    // =====================================================================

    private fun eintragFarbe(e: ProtokollEintrag): Color = when {
        e.art == "ALARM" -> ROT
        e.art == "VERDACHT" -> ORANGE
        e.text.contains("✓") -> GRUEN
        e.code in setOf(Code.SMS_FEHLER, Code.NICHT_ERREICHT, Code.NIEMAND_ERREICHT) -> ORANGE
        e.text.contains(T("fehlgeschlagen")) || e.text.contains(T("verpasst")) || e.text.contains("⚠") -> ORANGE
        else -> Color.Unspecified
    }

    /**
     * Verlauf der Uhr: nach Tagen gruppiert, neueste oben (nur der neueste Tag offen), Verdacht/Alarm als Karte.
     * Antippen klappt Messwerte (mit Diagramm) und den Ablauf auf.
     */
    @Composable
    private fun VerlaufSeite(modifier: Modifier) {
        var filter by remember { mutableStateOf(VerlaufFilter.ALLE) }
        var loeschenFragen by remember { mutableStateOf(false) }
        val offen = remember { androidx.compose.runtime.mutableStateListOf<Long>() }
        val zeilen = verlaufAufbauen(protokoll, filter)
        val tage = nachTagen(zeilen)
        val umgeschaltet = remember { androidx.compose.runtime.mutableStateListOf<String>() }
        val details = remember { androidx.compose.runtime.mutableStateListOf<Long>() }
        val liste = androidx.compose.foundation.lazy.rememberLazyListState()

        // Neueste stehen oben – beim Filterwechsel nach oben
        androidx.compose.runtime.LaunchedEffect(filter) { liste.scrollToItem(0) }

        Column(modifier.fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(T("Verlauf der Uhr"), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (f in VerlaufFilter.entries) Wahl(f.titel, f == filter) { filter = f }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val da = protokoll.isNotEmpty()
                    Aktion(T("↗ Teilen"), da) { verlaufTeilen(verlaufAlsText(zeilen, filter)) }
                    Aktion(T("⧉ Kopieren"), da) { verlaufKopieren(verlaufAlsText(zeilen, filter)) }
                    // Löschen geht nur, wenn die Uhr verbunden ist – gelöscht wird dort
                    Aktion(T("✕ Löschen"), da && uhrVerbunden, farbe = ROT) { loeschenFragen = true }
                }
            }
            LazyColumn(
                state = liste,
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item {
                    Text(
                        if (uhrVerbunden) T("Neueste oben, nach Tagen – antippen klappt auf.")
                        else T("Neueste oben, nach Tagen – antippen klappt auf. Löschen geht nur, wenn die Uhr verbunden ist."),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (zeilen.isEmpty()) item { Text(T("Keine Einträge")) }
                for (tag in tage) {
                    val tagOffen = (tag.schluessel == tage.first().schluessel) != (tag.schluessel in umgeschaltet)
                    item(key = "tag_" + tag.schluessel) {
                        TagKopf(tag.titel, tag.zusammenfassung, tag.hatAlarm, tagOffen) {
                            if (tag.schluessel in umgeschaltet) umgeschaltet.remove(tag.schluessel) else umgeschaltet.add(tag.schluessel)
                        }
                    }
                    if (tagOffen) items(tag.zeilen) { z ->
                        when (z) {
                            is VerlaufZeile.Einzel -> EintragMitDetails(
                                nurZeit(z.eintrag.zeit), z.eintrag.text, eintragFarbe(z.eintrag), z.eintrag.zeit in details
                            ) { if (z.eintrag.zeit in details) details.remove(z.eintrag.zeit) else details.add(z.eintrag.zeit) }
                            is VerlaufZeile.Gruppe -> GruppenKarte(z, z.id in offen) {
                                if (z.id in offen) offen.remove(z.id) else offen.add(z.id)
                            }
                        }
                    }
                }
            }
        }

        if (loeschenFragen) {
            AlertDialog(
                onDismissRequest = { loeschenFragen = false },
                title = { Text(T("Verlauf der Uhr löschen?")) },
                text = { Text(T("Alle Einträge im Verlauf werden gelöscht – auf der Uhr und hier. Das Handy-Protokoll bleibt erhalten.")) },
                confirmButton = {
                    TextButton(onClick = {
                        anUhrNachricht(Pfade.PROTOKOLL_LEEREN, ByteArray(0))
                        protokoll = emptyList()      // sofort leer anzeigen; die Uhr schickt den leeren Verlauf zurück
                        loeschenFragen = false
                    }) { Text(T("Löschen"), color = ROT) }
                },
                dismissButton = { TextButton(onClick = { loeschenFragen = false }) { Text(T("Abbrechen")) } }
            )
        }
    }

    /** Kopfzeilen für Fehlerberichte: Versionen und Geräte von Handy und Uhr. */
    /** Hinweis auf eine neue Version (Handy: „Aktualisieren“; Uhr: Anleitung, weil Wear OS das nur per ADB erlaubt). */
    @Composable
    private fun UpdateKarte(uhrVersion: String) {
        val neu = Updates.neu
        val neueste = Updates.neuesteVersion
        val uhrAlt = uhrVersion.isNotBlank() && neueste.isNotBlank() && Updates.vergleichen(neueste, uhrVersion) > 0
        if (neu == null && !uhrAlt) return
        var anleitung by remember { mutableStateOf(false) }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(T("Neue Version {0} verfügbar", neueste), fontWeight = FontWeight.Bold, color = ORANGE)
                if (neu != null) {
                    val p = Updates.fortschritt
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(enabled = p == null, onClick = {
                            Updates.aktualisieren(this@MainActivity) { text ->
                                android.widget.Toast.makeText(this@MainActivity, text, android.widget.Toast.LENGTH_LONG).show()
                            }
                        }) { Text(if (p == null) T("Aktualisieren") else T("Lädt … {0} %", p)) }
                        TextButton(onClick = { linkOeffnen(neu.seite) }) { Text(T("Was ist neu?")) }
                    }
                }
                if (uhrAlt) {
                    Text(T("Die Uhr-App ({0}) ist veraltet.", uhrVersion), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { anleitung = true }) { Text(T("Uhr aktualisieren – so geht's")) }
                }
            }
        }
        if (anleitung) UhrUpdateDialog(uhrVersion, neueste) { anleitung = false }
    }

    private fun linkOeffnen(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (e: Exception) { android.widget.Toast.makeText(this, T("Link konnte nicht geöffnet werden"), android.widget.Toast.LENGTH_LONG).show() }
    }

    private fun versionKopf(): String {
        val d = daten
        return "EpiEye – " + T("Handy-App {0} ({1})", Sicherheitshinweis.versionLang(this), Sicherheitshinweis.geraet()) + "\n" +
            "EpiEye – " + T("Uhr-App {0} ({1})", d?.uhrVersion?.ifBlank { "?" } ?: "?", d?.uhrGeraet?.ifBlank { "?" } ?: "?") + "\n\n"
    }

    /** Verlauf über das Teilen-Menü verschicken (E-Mail, Messenger, Quick Share, Drive …). */
    private fun verlaufTeilen(text: String) {
        val senden = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, T("EpiEye Verlauf") + " " + SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date()))
            .putExtra(Intent.EXTRA_TEXT, versionKopf() + text)
        startActivity(Intent.createChooser(senden, T("Verlauf teilen")))
    }

    /** Verlauf in die Zwischenablage (mit Windows "Smartphone-Link" direkt am PC einfügbar). */
    private fun verlaufKopieren(text: String) {
        val zwischenablage = getSystemService(android.content.ClipboardManager::class.java)
        zwischenablage.setPrimaryClip(android.content.ClipData.newPlainText(T("EpiEye Verlauf"), versionKopf() + text))
        android.widget.Toast.makeText(this, T("Verlauf kopiert"), android.widget.Toast.LENGTH_SHORT).show()
    }

    /** Eigenes Protokoll der Handy-App (was das Handy selbst verschickt/angerufen hat). */
    @Composable
    private fun HandyProtokollSeite(modifier: Modifier) {
        var loeschenFragen by remember { mutableStateOf(false) }
        val liste = androidx.compose.foundation.lazy.rememberLazyListState()
        val zeilen = NotrufAblauf.protokoll.toList()
        // Zeilen „dd.MM.yyyy HH:mm:ss  Text“ → Tage (neueste oben), im Tag neueste zuerst
        val tage = zeilen.groupBy { z -> z.take(10).let { if (it.length == 10) it.substring(6) + "-" + it.substring(3, 5) + "-" + it.substring(0, 2) else it } }
            .map { (k, l) -> k to l.asReversed().toList() }
            .sortedByDescending { it.first }
        val umgeschaltet = remember { androidx.compose.runtime.mutableStateListOf<String>() }
        val details = remember { androidx.compose.runtime.mutableStateListOf<String>() }

        Column(modifier.fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(T("Handy-Protokoll"), style = MaterialTheme.typography.headlineSmall)
                Text(
                    T("Was die Handy-App selbst gemacht hat (SMS, Anrufe, Abstürze). Neueste oben, nach Tagen."),
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(6.dp))
                val text = T("EpiEye – Handy-Protokoll") + "\n\n" + zeilen.joinToString("\n")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val da = zeilen.isNotEmpty()
                    Aktion(T("↗ Teilen"), da) { verlaufTeilen(text) }
                    Aktion(T("⧉ Kopieren"), da) { verlaufKopieren(text) }
                    Aktion(T("✕ Löschen"), da, farbe = ROT) { loeschenFragen = true }
                }
            }
            LazyColumn(
                state = liste,
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (zeilen.isEmpty()) item { Text(T("Noch keine Einträge")) }
                for ((schluessel, liste2) in tage) {
                    val tagOffen = (schluessel == tage.first().first) != (schluessel in umgeschaltet)
                    item(key = "htag_$schluessel") {
                        val warn = liste2.count { it.length > 21 && it.substring(21).startsWith("⚠") }
                        TagKopf(tagTitel(schluessel),
                            (if (liste2.size == 1) T("1 Eintrag") else T("{0} Einträge", liste2.size)) + if (warn > 0) " · ⚠ $warn" else "",
                            false, tagOffen) {
                            if (schluessel in umgeschaltet) umgeschaltet.remove(schluessel) else umgeschaltet.add(schluessel)
                        }
                    }
                    if (tagOffen) items(liste2) { zeile ->
                        val farbe = when {
                            zeile.contains("✓") -> GRUEN
                            zeile.contains(T("fehlgeschlagen")) || zeile.contains(T("verpasst")) || zeile.contains("⚠") -> ORANGE
                            else -> Color.Unspecified
                        }
                        val zeit = if (zeile.length > 19) zeile.substring(11, 19) else ""
                        val text = if (zeile.length > 21) zeile.substring(21) else zeile
                        EintragMitDetails(zeit, text, farbe, zeile in details) {
                            if (zeile in details) details.remove(zeile) else details.add(zeile)
                        }
                    }
                }
            }
        }

        if (loeschenFragen) {
            AlertDialog(
                onDismissRequest = { loeschenFragen = false },
                title = { Text(T("Handy-Protokoll löschen?")) },
                text = { Text(T("Alle Einträge des Handy-Protokolls werden gelöscht. Der Verlauf der Uhr bleibt erhalten.")) },
                confirmButton = {
                    TextButton(onClick = {
                        NotrufAblauf.protokollLeeren(this@MainActivity)
                        loeschenFragen = false
                    }) { Text(T("Löschen"), color = ROT) }
                },
                dismissButton = { TextButton(onClick = { loeschenFragen = false }) { Text(T("Abbrechen")) } }
            )
        }
    }

    private fun datumZeit(t: Long) = SimpleDateFormat("dd.MM.yyyy  HH:mm:ss", Locale.GERMANY).format(Date(t))

    /** Kopf eines Tages im Verlauf – antippen klappt auf/zu. */
    @Composable
    private fun TagKopf(titel: String, info: String, alarm: Boolean, offen: Boolean, umschalten: () -> Unit) {
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxWidth().clickable { umschalten() },
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(titel, fontWeight = FontWeight.Bold, color = if (alarm) ROT else Color.Unspecified)
                    Text(info, style = MaterialTheme.typography.bodySmall)
                }
                Text(if (offen) "▾" else "▸")
            }
        }
    }

    /** Ein Eintrag; mehrzeilige Texte (Absturz-Bericht) zeigen erst die erste Zeile, antippen zeigt den Rest. */
    @Composable
    private fun EintragMitDetails(zeit: String, text: String, farbe: Color, offen: Boolean, umschalten: () -> Unit) {
        val (kopf, rest) = kopfUndDetails(text)
        Column(
            Modifier.fillMaxWidth()
                .then(if (rest.isEmpty()) Modifier else Modifier.clickable { umschalten() })
                .padding(horizontal = 4.dp)
        ) {
            Text(zeit + if (rest.isEmpty()) "" else if (offen) "  ▾" else "  ▸ " + T("Details"),
                style = MaterialTheme.typography.labelSmall)
            Text(kopf, color = farbe, style = MaterialTheme.typography.bodyMedium)
            if (offen) {
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(rest, style = MaterialTheme.typography.bodySmall,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                }
            }
        }
    }
    private fun nurZeit(t: Long) = SimpleDateFormat("HH:mm:ss", Locale.GERMANY).format(Date(t))

    @Composable
    private fun GruppenKarte(g: VerlaufZeile.Gruppe, offen: Boolean, umschalten: () -> Unit) {
        val farbe = if (g.istAlarm) ROT else ORANGE
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { umschalten() }
        ) {
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(datumZeit(g.start.zeit), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    Text(if (offen) "▾" else "▸")
                }
                Text(g.titel, color = farbe, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                if (g.zusammenfassung.isNotBlank()) Text(g.zusammenfassung, style = MaterialTheme.typography.bodySmall)

                if (offen) {
                    g.messwerte?.takeIf { it.has("aufprall") }?.let { m ->
                        Spacer(Modifier.height(10.dp))
                        Text(T("Messwerte (Sturz)"), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(T("Aufprall {0} g (Grenze {1} g)", "%.1f".format(m.optDouble("aufprall")), "%.1f".format(m.optDouble("grenzeG"))))
                        val w = m.optDouble("winkel")
                        Text((if (w >= 0) T("Lage {0}° verändert", "%.0f".format(w)) + " · " else "") +
                            T("{0} s ruhig", m.optInt("ruhe")) + " · " + T("Countdown {0} s", m.optInt("countdown")))
                        Text(T("Empfindlichkeit {0} · {1}", T(m.optString("stufe")),
                            if (m.optBoolean("kalibriert")) T("kalibriert") else T("Standard")))
                    }
                    g.messwerte?.takeIf { !it.has("aufprall") }?.let { m ->
                        Spacer(Modifier.height(10.dp))
                        Text(T("Messwerte"), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(T("Ø Stärke {0} (Grenze {1}) · Maximum {2}", "%.1f".format(m.optDouble("staerke")),
                            "%.0f".format(m.optDouble("schwelle")), "%.1f".format(m.optDouble("maxStaerke"))))
                        Text(T("Rhythmus {0} Hz (Bereich {1}–{2} Hz)", "%.1f".format(m.optDouble("hz")),
                            "%.1f".format(m.optDouble("hzMin")), "%.1f".format(m.optDouble("hzMax"))))
                        Text(T("Verdacht {0} s · Alarm ab {1} s · Countdown {2} s",
                            m.optInt("sekunden"), m.optInt("alarmNach"), m.optInt("countdown")))
                        m.optJSONArray("verlauf")?.let { v ->
                            if (v.length() > 1) {
                                Spacer(Modifier.height(6.dp))
                                MesswertDiagramm(v, m.optDouble("schwelle").toFloat())
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(T("Ablauf"), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    for (e in g.sichtbar) {
                        Row(Modifier.padding(vertical = 2.dp)) {
                            Text(nurZeit(e.zeit), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(64.dp))
                            Text(e.text, color = eintragFarbe(e), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }

    /** Stärke Sekunde für Sekunde als Linie, gestrichelt die Alarm-Grenze. */
    @Composable
    private fun MesswertDiagramm(v: org.json.JSONArray, schwelle: Float) {
        val werte = (0 until v.length()).map { v.getJSONArray(it).getDouble(1).toFloat() }
        val max = maxOf(werte.maxOrNull() ?: 1f, schwelle) * 1.1f
        val linie = MaterialTheme.colorScheme.primary
        androidx.compose.foundation.Canvas(
            Modifier
                .fillMaxWidth()
                .height(90.dp)
        ) {
            val b = size.width
            val h = size.height
            fun x(i: Int) = if (werte.size <= 1) 0f else b * i / (werte.size - 1)
            fun y(w: Float) = h - h * (w / max)
            // Grenze
            drawLine(
                ORANGE, androidx.compose.ui.geometry.Offset(0f, y(schwelle)),
                androidx.compose.ui.geometry.Offset(b, y(schwelle)), strokeWidth = 2f,
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
            )
            // Stärke
            for (i in 1 until werte.size) {
                drawLine(
                    linie, androidx.compose.ui.geometry.Offset(x(i - 1), y(werte[i - 1])),
                    androidx.compose.ui.geometry.Offset(x(i), y(werte[i])), strokeWidth = 4f
                )
            }
        }
        Text(
            T("Stärke pro Sekunde (gestrichelt: Grenze)"),
            style = MaterialTheme.typography.labelSmall
        )
    }
}
