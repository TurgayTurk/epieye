package com.example.epiwatch.mobile

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant

/**
 * Health Connect (die Gesundheits-Sammelstelle von Android): Puls, Schritte und Schlaf lesen,
 * die Samsung Health von der Uhr ständig mitschreibt – auch für Zeiten, bevor EpiEye etwas aufgezeichnet hat.
 *
 * Nur lesen, nichts schreiben. Samsung Health muss seine Daten an Health Connect weitergeben
 * (Samsung Health → Einstellungen → Health Connect).
 */
object Gesundheit {

    /** Leserechte: Puls, Schritte, Schlaf. */
    val RECHTE: Set<String> = setOf(
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class),
    )

    /** Was Health Connect für einen Zeitraum liefert. Puls = (Zeit ms, Schläge pro Minute). */
    data class Ergebnis(
        val puls: List<Pair<Long, Long>> = emptyList(),
        val schritte: Long = 0,
        val schlaf: List<Pair<Long, Long>> = emptyList(),
        val fehler: String = "",
    ) {
        val pulsMax: Long get() = puls.maxOfOrNull { it.second } ?: 0
        val pulsMin: Long get() = puls.minOfOrNull { it.second } ?: 0
        val pulsMittel: Long get() = if (puls.isEmpty()) 0 else puls.map { it.second }.average().toLong()
    }

    /** Ist Health Connect auf diesem Handy nutzbar? */
    fun verfuegbar(c: Context): Boolean = try {
        HealthConnectClient.getSdkStatus(c) == HealthConnectClient.SDK_AVAILABLE
    } catch (e: Exception) {
        Log.w("EpiEye", "Health Connect nicht prüfbar", e)
        false
    }

    /** Sind alle Leserechte erteilt? */
    suspend fun erlaubt(c: Context): Boolean = try {
        HealthConnectClient.getOrCreate(c).permissionController.getGrantedPermissions().containsAll(RECHTE)
    } catch (e: Exception) {
        false
    }

    /** Puls, Schritte und Schlaf im Zeitraum [vonMs, bisMs]. */
    suspend fun lesen(c: Context, vonMs: Long, bisMs: Long): Ergebnis {
        return try {
            val client = HealthConnectClient.getOrCreate(c)
            val bereich = TimeRangeFilter.between(Instant.ofEpochMilli(vonMs), Instant.ofEpochMilli(bisMs))

            val puls = ArrayList<Pair<Long, Long>>()
            var seite: String? = null
            var runden = 0
            do {
                val antwort = client.readRecords(ReadRecordsRequest(HeartRateRecord::class, bereich, pageToken = seite))
                for (r in antwort.records) for (s in r.samples) {
                    val t = s.time.toEpochMilli()
                    if (t in vonMs..bisMs) puls += t to s.beatsPerMinute
                }
                seite = antwort.pageToken
                runden++
            } while (seite != null && runden < 10)

            val schritte = client.readRecords(ReadRecordsRequest(StepsRecord::class, bereich)).records.sumOf { it.count }
            val schlaf = client.readRecords(ReadRecordsRequest(SleepSessionRecord::class, bereich)).records
                .map { it.startTime.toEpochMilli() to it.endTime.toEpochMilli() }

            Ergebnis(puls.sortedBy { it.first }, schritte, schlaf)
        } catch (e: SecurityException) {
            Ergebnis(fehler = T("Keine Erlaubnis für Health Connect"))
        } catch (e: Exception) {
            Log.e("EpiEye", "Health Connect lesen", e)
            Ergebnis(fehler = T("Health Connect: {0}", e.message ?: e.javaClass.simpleName))
        }
    }
}
