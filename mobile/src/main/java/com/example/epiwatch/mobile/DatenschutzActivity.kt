package com.example.epiwatch.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.epiwatch.mobile.ui.theme.EpiEyeTheme

/**
 * Erklärt, wofür EpiEye die Gesundheitsdaten liest. Health Connect verlangt diese Seite
 * (wird aus dem Erlaubnis-Dialog bzw. den Einstellungen von Health Connect geöffnet).
 */
class DatenschutzActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        I18n.laden(this)
        setContent {
            EpiEyeTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                        Text(T("Gesundheitsdaten in EpiEye"), style = MaterialTheme.typography.titleLarge)
                        Text(
                            T("EpiEye liest Puls, Schritte und Schlaf aus Health Connect nur, wenn du am Handy einen Zeitraum nachträgst. Die Werte werden angezeigt und als kurze Notiz im Verlauf der Uhr gespeichert. Nichts wird geschrieben, nichts verlässt deine Geräte."),
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }
                }
            }
        }
    }
}
