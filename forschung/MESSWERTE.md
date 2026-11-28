# EpiEye – Messwerte und Studienwerte

Hier stehen **alle Werte**, auf denen Erkennung, Lernen und vorinstallierte Beispiele beruhen, mit ihrer Herkunft.
Jede neue Messung (Export „Meine Daten“, Kalibrier-Rohdaten) und jeder neue Studienwert wird hier nachgetragen,
**bevor** er in den Code geht. So bleibt nachvollziehbar, welche Zahl gemessen, welche aus einer Studie und welche
nur geschätzt ist.

> **Wichtig:** Alle Anfall-Bewegungsdaten hier sind **nachgestellt** (der Autor hatte bisher keinen echten Anfall und
> erwartet auch keinen). Echte Anfälle kennt EpiEye nur aus Studien. Sobald Nutzer echte Anfälle melden
> („Doch ein Anfall“, „Zeitraum hatte ich Anfall“), sind das die wertvollsten Daten.

Kennzeichnung: **[M]** gemessen · **[S]** Studie · **[G]** geschätzt / abgeleitet

---

## 1. Merkmale (Lern-Werte)

Jedes Lern-Beispiel speichert 12 Werte über 10 Sekunden. Abstand = quadratisches Mittel der Unterschiede, jeder Wert
geteilt durch seine typische Größe (Maßstab). Ähnlichkeit = 100 · (1 − min(Abstand, 2) / 2); **ähnlich ab 50 %**.

| # | Wert | Bedeutung | Maßstab |
|---|---|---|---|
| 0 | Ø Stärke | wie die Erkennung (m/s², ohne Schwerkraft) | 5 |
| 1 | Max | stärkster Stoß | 10 |
| 2 | Rhythmus | Hz | 1,5 |
| 3 | Rhythmus-Streuung | schwankt die Frequenz? | 1 |
| 4 | Schritte/s | | 1 |
| 5 | Lage-Streuung | wie sehr sich die Uhr dreht | 20 |
| 6 | Lage z | Neigung (Schwerkraft entlang Uhr-Achse z, −100…100) | 40 |
| 7 | Puls über Ruhe | bpm (vorläufiger Ruhepuls 70, bis der eigene bekannt ist) | 20 |
| 8 | Spitzigkeit | Σ Max je Sekunde ÷ Σ Ø je Sekunde | 0,7 |
| 9 | Lage x | Uhrlage quer (seit 0.9.12) | 40 |
| 10 | Lage y | Uhrlage längs (seit 0.9.12) | 40 |
| 11 | Unregelmäßigkeit | Streuung ÷ Mittel des Max je Sekunde (seit 0.9.12) | 0,25 |

---

## 2. Eigene Messungen

### 2026-11-28 · Galaxy Watch Ultra 2 · linker Arm · je 10 s · Kalibrier-Rohdaten (50/s)

Anfälle nachgestellt liegend (3), im Sitzen (3) und nach Sturz aufs Bett (3). **[M]** außer Puls.

| Aufnahme | Ø | Max | Hz | Spitzigkeit | Lage x / y / z | Unregelm. |
|---|---|---|---|---|---|---|
| Anfall 1 | 4,25 | 47,3 | 1,75 | 4,42 | −42 / −44 / 58 | 0,74 |
| Anfall 2 | 6,08 | 50,3 | 1,98 | 4,11 | −49 / −67 / 50 | 0,43 |
| Anfall 3 | 4,56 | 34,7 | 2,14 | 3,69 | −55 / −72 / 39 | 0,50 |
| Anfall 4 | 5,60 | 63,7 | 1,90 | 3,73 | 26 / −76 / −8 | 0,80 |
| Anfall 5 | 4,52 | 63,3 | 1,28 | 4,06 | 25 / −71 / −25 | 1,01 |
| Anfall 6 | 4,84 | 39,5 | 1,75 | 2,88 | 26 / −80 / −42 | 0,98 |
| Anfall 7 | 4,47 | 73,8 | 1,20 | 5,46 | 32 / −68 / −10 | 1,04 |
| Anfall 8 | 3,33 | 33,5 | 1,41 | 4,14 | 28 / −60 / −27 | 0,67 |
| Anfall 9 | 5,26 | 57,4 | 1,64 | 3,59 | 24 / −63 / −25 | 0,78 |
| Gehen 1–3 | 5,5–5,8 | 13–15 | 1,0–1,1 | 1,9–2,0 | −91 / −31 / 27 | 0,11–0,16 |
| Laufen 1–3 | 18–23 | 66–84 | 1,6–2,2 | 2,8 | −34…−46 / −86 / −13…8 | 0,28–0,30 |
| Tanzen 1–3 | 13–14 | 61–94 | 1,5–2,0 | 2,7–3,0 | verschieden | 0,28 / 0,53 / 0,66 |
| Klatschen 1–3 | 8–12 | 55–66 | 2,3–4,1 | 3,8–4,6 | 44…55 / −18…−1 / 77…85 | 0,40 / 0,19 / 0,21 |
| Zähneputzen 1–6 | 6,6–16,5 | 19–66 | 3,5–5,4 | 2,1–2,7 | verschieden | 0,14–0,28 |

**Ähnlichkeit Alltag → nächster Anfall** (ohne Puls):

| | 9 Werte (bis 0.9.11) | + volle Lage (0.9.12) |
|---|---|---|
| Laufen | 7–34 % | 11–34 % |
| Gehen | 38–42 % | 41–44 % |
| Tanzen | 26–47 % | 26–41 % |
| Zähneputzen | 33–50 % | 17–52 % |
| **Klatschen** | **41–77 %** | **31–52 %** |

### 2026-11-28 · ganzer Alltag (6,4 h, Aufzeichnung je Sekunde)

- Zuck-Regel (Ø ≥ 4 × Profil, 1–3 Hz, Spitzigkeit ≥ 3,2, Schritt-Filter): löste nur beim simulierten Test um 19:32 aus. **[M]**
- Alte Regel 0/9 nachgestellte Anfälle, 8/18 Alltagsläufe · neue Regel 7/9 und 1/18. **[M]**
- Nach Sturz im Sitzen: Zucken Ø 4–7,5 bei 0,8–2,3 Hz, Aufprall 3,4–7,5 g. **[M]**

---

## 3. Studienwerte

### Puls bei Anfällen **[S]**
- Anfall-Tachykardie = Puls **> 20 % über Ruhe oder > 100 bpm** (Definition in den Studien).
- Mit Handgelenk-PPG erkannt bei **60 %** fokaler Anfälle (37/62); motorisch mit Arm/Bein 21/35 (60 %), nicht motorisch 9/19 (47 %).
  Quelle: Sensors 2021, „Identification of Ictal Tachycardia in Focal Motor- and Non-Motor Seizures by Means of a Wearable PPG Sensor“ — https://pmc.ncbi.nlm.nih.gov/articles/PMC8470979
- Übersicht peri-iktale Herzfrequenz: Frontiers in Neurology 2021 — https://www.frontiersin.org/journals/neurology/articles/10.3389/fneur.2021.642645/full
- → Einstellung „Bestätigt ab“ +20 %, vorinstallierte Anfall-Beispiele Puls +20 bpm **[G]** (20 % bei Ruhe 70–100).

### Normaler Ruhepuls **[S]**
- Erwachsene 60–100 bpm → vorläufiger Ruhepuls 70, bis die Uhr den eigenen kennt.

### Puls im Alltag **[G]**
Abgeleitet aus der Anstrengung (MET, 2024 Adult Compendium of Physical Activities — https://pacompendium.com/adult-compendium/,
MET-Werte noch nicht direkt aus der Tabelle bestätigt) und vorsichtig gewählt, weil der Puls 30–60 s braucht:

| Aktivität | MET | Puls über Ruhe |
|---|---|---|
| Zähneputzen | ~2 | +5 |
| Klatschen | – (leicht) | +5 |
| Gehen | ~3,5 | +20 |
| Tanzen | ~5–7 | +40 |
| Laufen | ~9–10 | +60 |

### Akku **[S]**
- Der Pulssensor verbraucht vor allem durch die grüne LED; Bündeln (Batching) spart nur Rechenzeit. → Kurzmessung alle 10 min statt dauerhaft.
- Health Services Wear OS — https://developer.android.com/health-and-fitness/health-services

---

## 4. Erkenntnisse (abgeleitet)

- **Unregelmäßigkeit trennt am besten:** nachgestellte Anfälle 0,43–1,04, Klatschen/Gehen/Laufen/Putzen 0,11–0,40.
  Ausnahme Tanzen (0,53 / 0,66). → Sicherheitsregel „Unregelmäßig ab 0,42“: Lernen hält nie zurück.
  Als einer von 12 Werten im Durchschnitt wirkt sie kaum (geht unter) – deshalb als feste Regel.
- **Volle Uhrlage** senkt die Ähnlichkeit von Klatschen und Zähneputzen deutlich. Risiko: echter Anfall in „Klatsch-Lage“ –
  abgefangen durch die Unregelmäßigkeits-Regel.
- **Einzelwerte trennen besser als der Durchschnitt** (Website-Auswertung „Was trennt Alltag vom Anfall?“, 28.11.):
  Jede der 4 vorinstallierten Aktivitäten ist bei mindestens 3 Werten zu 100 % vom nachgestellten Anfall getrennt
  (Klatschen: Stärke 8–12 ↔ 3,3–6,1, Rhythmus 2,3–4,1 ↔ 1,2–2,1 Hz; Gehen/Laufen: Spitzigkeit, Unregelmäßigkeit, Schritte;
  Zähneputzen: Stärke, Rhythmus, Spitzigkeit; Tanzen: Stärke, Lage-Streuung, Lage y) – trotzdem bis 77 % Ähnlichkeit im
  Durchschnitt aller Werte. → Gewichtung je Wert ist der Hebel. Vorsicht: Stärke trennt nur gegenüber der Nachstellung.
- **Dauer** hilft beim Entscheiden nicht (Alarm nach 5 s); lange Bewegung → „Immer Alarm nach“.
- **Puls** ist nur einer von 12 Werten; trennt erst mit echten gemessenen Fehlalarmen.

---

## 5. Offen / nächste Auswertungen

- Studienwerte zur **Bewegung** echter tonisch-klonischer Anfälle (Frequenz-Verlauf, Unregelmäßigkeit am Handgelenk) suchen und hier eintragen.
- Auswertung über viele Lern-Beispiele: welche Fehlalarme wie oft, was sie gemeinsam haben, was sie vom Anfall trennt
  (Daten: Export „Meine Daten“ → aktivitaeten.json; Website-Tabelle zeigt die Mittelwerte je Aktivität).
- Akku: Kurzmessung messen (batterystats).
