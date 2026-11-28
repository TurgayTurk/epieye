# EpiEye

<p align="center"><img src="docs/logo.png" width="160" alt="EpiEye logo: an eye with an ECG R-wave in the iris"></p>

**A self-built emergency app for epileptic seizures without aura — for the Samsung Galaxy Watch Ultra 2 (Wear OS) with an Android phone companion app.**

EpiEye watches the wearer's wrist movement around the clock. When it recognises the rhythmic, strong shaking typical of a tonic-clonic seizure, it gives the wearer a short countdown to cancel, and then automatically alerts emergency contacts by **SMS with location** and **phone calls, one after another**.

> [!WARNING]
> **EpiEye is a personal project and not a medical device.** It has not been clinically validated and can miss seizures or raise false alarms. It does not replace medical treatment, your doctor, or the emergency services. Please read the full [Medical and safety disclaimer](#medical-and-safety-disclaimer) before relying on it.

> [!NOTE]
> The app is available in **eight languages** (TR, DE, EN, ES, IT, FR, SK, AR), see [Languages](#languages). This README quotes the **German** UI labels with an English translation in brackets, because German is the language the app is developed in.

---

## Contents

1. [Medical and safety disclaimer](#medical-and-safety-disclaimer)
2. [Why EpiEye](#why-epieye)
3. [How it works — overview](#how-it-works--overview)
4. [Seizure detection](#seizure-detection)
5. [Seizure types and body signals (research)](#seizure-types-and-body-signals-research)
5. [Fall detection](#fall-detection)
6. [Medication reminders](#medication-reminders)
7. [Heart rate](#heart-rate)
8. [Calibration](#calibration)
9. [Countdown and alarm](#countdown-and-alarm)
10. [Emergency call sequence](#emergency-call-sequence)
11. [Phone first, watch as fallback](#phone-first-watch-as-fallback)
12. [All clear (“I'm OK”)](#all-clear-im-ok)
13. [Background operation](#background-operation)
14. [History / log](#history--log)
15. [Watch app — screens](#watch-app--screens)
16. [Phone app — screens](#phone-app--screens)
17. [Languages](#languages)
18. [Settings reference](#settings-reference)
19. [Permissions](#permissions)
20. [Building and installing](#building-and-installing)
21. [Testing checklist](#testing-checklist)
22. [Project structure](#project-structure)
23. [Roadmap](#roadmap)
24. [Screenshots — how to capture](#screenshots--how-to-capture)
25. [Credits and third-party software](#credits-and-third-party-software)

---

## Medical and safety disclaimer

**Please read this carefully.**

- **Not a medical device.** EpiEye is a private, self-built project. It is **not certified** as a medical device (for example under the EU Medical Device Regulation or by the FDA), has **not been clinically tested**, and makes no medical claims.
- **No replacement for medical care.** EpiEye does not diagnose, treat or prevent epilepsy. It does **not replace** your neurologist, your prescribed medication, a seizure action plan, or supervision recommended by your doctor. **Never change your medication or treatment based on this app.**
- **No replacement for the emergency services.** EpiEye alerts the contacts you choose — it does **not** call the emergency number (112 in Europe, 911 in the US). Your contacts must decide whether to call for an ambulance. In a medical emergency, always call the emergency services.
- **It can miss seizures.** EpiEye only recognises seizures with **strong, rhythmic arm movement** (typical of tonic-clonic seizures) on the arm that wears the watch. It will **not** reliably detect focal seizures, absence seizures, atonic (drop) seizures, seizures with little movement, or seizures where the watch arm is held down or trapped.
- **It can raise false alarms.** Vigorous activities (sports, certain work, playing an instrument, a moving vehicle) can look like a seizure. Use the countdown to cancel and adjust the detection settings if needed.
- **It can fail for technical reasons**, including but not limited to: **a restart of the watch — until the PIN has been entered once, the phone connection and location are not available and the watch has to alert over its own eSIM** (see [Background operation](#background-operation)), an empty battery, the watch not being worn, the app or service being stopped by the operating system, no mobile network or Bluetooth connection, SMS being delayed or filtered by the provider, calls going to voicemail, wrong or outdated contact numbers, an inaccurate or unavailable location, or a software error.
- **Prepare your contacts.** Tell your emergency contacts that they may receive EpiEye alerts, what the messages look like, and what to do — including basic **seizure first aid** and **when to call an ambulance**. Your doctor or your national epilepsy association can provide first-aid guidance.
- **Keep other safety measures.** Keep Samsung's built-in **fall detection** set to *Always* and keep any other safety measures your doctor recommends, at least until EpiEye has been tested thoroughly in your daily life.
- **Privacy.** Measurements and the history are stored **locally** on your watch and phone. During an alarm, your name and location are sent by SMS to your emergency contacts. When you share the history (e.g. by e-mail), you decide who receives it.
- **Use at your own risk.** EpiEye is provided **“as is”, without warranty of any kind**. The author accepts no liability for missed alarms, false alarms, costs (e.g. SMS and call charges) or any other damage arising from its use.

If you have questions about your epilepsy, your medication or your safety, **talk to your doctor.**

**In the app:** a short version of this disclaimer appears **every time the app starts** — on the phone as a full screen that must be ticked *“Ich habe das gelesen und verstanden”* (I have read and understood this) the first time, on the watch as a short notice with *“Verstanden”* (Understood). It also asks you to talk to your neurologist about professional monitoring and whether EpiEye makes sense for you. The notice never covers a suspicion, an alarm, the responsiveness test or a calibration, and it never holds up the monitoring service (for example after the watch restarts). It can be read again at any time under *Einstellungen › Über EpiEye* (Settings › About EpiEye) on both devices, together with the version, copyright and the GPLv3 notice (“without any warranty”). There you can also switch off *“Bei jedem Start erinnern”* (Remind me at every start, default on, set separately on watch and phone): the notice then only appears again when its text has changed and not yet been confirmed.

---

## Why EpiEye

Seizures **without aura** come without warning, so the wearer cannot call for help themselves. Commercial seizure-alert apps exist, but EpiEye was built to have full control over:

- **how** a seizure is recognised (thresholds that can be tuned to the wearer's own movements),
- **who** is alerted and **in what order**,
- **how** the alert is delivered (SMS, calls, via phone or watch),
- and a complete, timestamped **history** that can be shared with the neurologist.

A guiding principle: **every parameter is a setting**, and every setting ships with a recommended default value.

### Hardware

| Device | Notes |
|---|---|
| Samsung Galaxy Watch Ultra 2, LTE (SM-L715F) | Uses MultiSIM — the watch shares the phone's number. The watch's eSIM reception can be weak. |
| Android phone | Runs the companion app. Has the better mobile reception, so it sends the alerts whenever it is reachable. |

---

## How it works — overview

```mermaid
flowchart TD
    A[Monitoring running<br/>in the background] -->|strong + rhythmic movement| B[Suspicion<br/>screen opens, no sound]
    B -->|movement stops| A
    B -->|suspicion lasts N seconds in a row| C[ALARM<br/>countdown, watch vibrates]
    C -->|"Mir geht's gut" (I'm OK)| A
    C -->|countdown reaches 0| D[Emergency call triggered]
    D --> E{Phone reachable?}
    E -->|yes| F[Phone sends SMS + calls]
    E -->|no / no answer in 15 s| G[Watch sends SMS + calls itself]
    F --> H[History entry with measurements]
    G --> H
    D -->|"Mir geht's gut" (I'm OK)| I[Stop calls,<br/>all-clear SMS to notified contacts]
```

The watch has five states:

| State | Meaning |
|---|---|
| `AUS` (off) | Monitoring is switched off. |
| `OK` | Monitoring is running, nothing unusual. |
| `VERDACHT` (suspicion) | The current movement matches a seizure pattern. The screen opens silently so the wearer sees what is happening. |
| `ALARM` | The suspicion lasted long enough. A countdown runs and the watch vibrates. |
| `HILFE` (help) | The countdown ran out — the emergency sequence is running. |

---

## Seizure detection

### What is measured

The watch reads the **linear acceleration sensor** (`TYPE_LINEAR_ACCELERATION` — acceleration with gravity removed) at **25 samples per second**. For every sample it calculates the **strength** of the movement:

```
strength = √(x² + y² + z²)      (in m/s²)
```

To save battery, the sensor is allowed to collect values for up to one second before handing them over (batching). 25 Hz is enough to recognise movements up to about 12 Hz.

### The decision, once per second

Once per second the watch looks back at the **last 5 seconds** of data and asks two questions:

1. **Is the movement strong enough?**
   The **average strength** over the 5-second window must be **≥ the strength threshold** (default **10**).

2. **Is the movement rhythmic in the typical seizure range?**
   - First, the axis (x, y or z) with the **largest variance** is selected — that is the direction in which the arm is moving most.
   - Then the watch counts how often the movement on that axis **changes direction** around its average. Small wobbles are ignored by a noise threshold (half the standard deviation, at least 0.3).
   - Two direction changes are one full back-and-forth movement, so: `rhythm (Hz) = direction changes ÷ 2 ÷ window length`.
   - The rhythm must lie **between the minimum and maximum frequency** (default **2 – 8 Hz**).

Only if **both** conditions are met does the second count as a **suspicious second**.

**Jerk rule (`Zuck-Erkennung`, since v88, default on).** A second also counts as suspicious if **all** of this is true at the same time:
- the average strength is **≥ 4**, so below the main threshold;
- the rhythm is **1 – 3 Hz**;
- the **peakiness** is **≥ 3.2**. Peakiness is the sum of the strongest value of each of the last 5 seconds, divided by the sum of their averages;
- the step filter does not see walking.

Peakiness is high when the movement consists of single hard jolts with pauses in between, which is what a real seizure looks like. Walking, dancing, running and brushing teeth are more even and stay below it. Clapping is just as peaky; slow clapping can trigger, and learning takes care of it. The rule applies to the *General* detector only.

### From suspicion to alarm

- The first suspicious second switches the state to **Suspicion**: a new group is started in the history, and the watch screen opens (silently).
- Every further suspicious second in a row increases the counter. One normal second resets it to zero.
- When the counter reaches **“Alarm after”** seconds (default **5**), the **alarm** starts.
- If the suspicion ends before that, the history records *“suspicion ended after N s – no alarm”* together with all measurements.

### Why strength **and** rhythm

Raw data recorded on the author's watch on 28 Nov 2026. Each row is 3–9 runs of 10 s. The re-enacted seizures followed a video of a real tonic-clonic seizure, lying down, three of them right after a fall onto the bed:

| Activity | Avg. strength | Rhythm | Peakiness | Main rule (≥ 10, 2–8 Hz) | Jerk rule |
|---|---|---|---|---|---|
| **Re-enacted seizure** (9 runs) | **4 – 7** | **1.2 – 2.2 Hz** | **2.9 – 5.5** | 0 of 9 ✗ | **7 of 9 ✓** |
| Walking | 5.5 – 5.8 | 1.0 Hz | 1.9 – 2.0 | – | – |
| Running | 18 – 23 | 1.6 – 2.2 Hz | 2.8 | 1 of 3 | – |
| Dancing | 13 – 14 | 1.5 – 2.0 Hz | 2.7 – 3.0 | 1 of 3 | – |
| Clapping | 8 – 12 | 2.3 – 4.1 Hz | 3.8 – 4.6 | 2 of 3 | 1 of 3 (slow) |
| Brushing teeth | 6.5 – 17 | 3.4 – 5.4 Hz | 2.1 – 2.7 | 3 of 6 | – |

The table counts per run, without the step filter or learning. In 6.4 hours of the author's everyday life the jerk rule fired only once, during a deliberate seizure test.

> [!IMPORTANT]
> **Earlier versions used deliberate strong shaking (~31 at ~4.7 Hz) as the seizure reference, and that was unrealistic.** A re-enacted real seizure is far weaker, slower and made of single jolts. The main rule alone (≥ 10) catches **none** of the re-enacted seizures, but it does catch a lot of everyday movement. That is why the jerk rule exists. These defaults apply to everybody, whatever seizure types are chosen. Your own calibration and learning then adjust them to you.

*Earlier measurements (v1–v87): arm on the table ~0.1, walking ~3.8 at ~0.8 Hz, gentle brushing ~1.3 at ~4.1 Hz.* Brushing teeth shows why rhythm alone is not enough, and walking shows why strength alone is not enough. Requiring the condition for several seconds **in a row** filters out short movements such as clapping or shaking water off the hands.

### Rhythm slowing, onset and stillness afterwards

Three signals from the seizure research (see [Seizure types and body signals](#seizure-types-and-body-signals-research)):

- **Rhythm slowing down:** real clonic jerking slows down (longer pauses), dancing and clapping keep their beat. If the rhythm of the running suspicion falls (best-fit line ≤ −0.04 Hz per second and at least 0.5 Hz lower from the first to the last third, at least 8 s), this **confirms** the suspicion like a raised heart rate: learning no longer holds the alarm back. History: *“Rhythmus wird langsamer (4.2 → 2.9 Hz) …”*.
- **Sudden onset vs. gradual build-up:** the average strength of the 10 s before the suspicion is compared with the limit (< 30 % = sudden). For now this is **information only** in the history and the measurements, because dancing can also start suddenly.
- **Stillness afterwards** (`Stille danach prüfen`, default **on**): if a suspicion lasted long enough for an alarm but learning held it back, the watch watches for **60 s**. If the arm then lies still for `Stille` (**20 s**, average strength below 1) — like the stillness after a seizure — the **responsiveness test** starts. Normal movement (average ≥ 3) ends the watching.

### Responsiveness test — “Alles ok?”

Before alarms **without clear movement** (heart-rate alarm, stillness afterwards) the watch first asks gently: it opens the screen with *“Alles ok?”* and a big **“Alles ok”** button, vibrates softly every 3 s, in the second half strongly every 2 s. Tapping (or *“Alles ok”* in the notification) ends it without an alarm (*“„Alles ok“ angetippt – kein Alarm”*). Without a tap after `Zeit zum Antippen` (**15 s**) the normal countdown starts. Setting `Ansprech-Test „Alles ok?“` (default **on**; off = straight to the countdown). The watch stays awake during the test and while watching for stillness.

### Steps as a filter

If the watch's step detector counted at least **3 steps in the last 4 seconds** and the rhythm is slow (**≤ 3.5 Hz**), the movement is walking or running — it does not count as suspicious. Faster shaking never counts as walking, even if the step detector reports “steps” during it, and as soon as the steps stop, the normal check applies again (a seizure while walking usually stops the walking). Needs the *Physical activity* permission. Setting: `Schritte als Filter`.

### Activities & learning

Every cancelled alarm can be **named** on the watch (*“Was war es?”* — walking/running, dancing, clapping, brushing teeth, sports, housework, everyday movement/hand gestures, cleaning, gestures of joy, own names, *“It was a seizure”*, *name later on the phone*, *don't save*). The measurements of the 10 seconds before the alarm are stored as an **example** of that activity. Examples also come from calibration (walking, brushing teeth; shaking = seizure simulation), from **recording an activity** (*phone → Settings → Activities & learning → open an activity → Record now*) and from **adding a missed seizure or fall later** on the phone.

When a suspicion would raise an alarm, EpiEye compares it with all examples (12 values: strength, peak, rhythm, rhythm spread, steps, orientation change, full watch position x/y/z, heart rate above rest, peakiness, irregularity — nearest neighbours; all values, sources and measurements are listed in [forschung/MESSWERTE.md](forschung/MESSWERTE.md)). It holds back the alarm **only** if all of this is true:

- the most similar examples are mostly one everyday activity, with at least `Beispiele mindestens` (3) examples,
- the most similar example is really close, and no seizure/fall example is anywhere near as close,
- that activity is not known to be indistinguishable from a seizure (see below),
- the movement is not very strong (**below 2 × the strength threshold**), and the suspicion has lasted less than `Immer Alarm nach` (**30 s**),
- the movement is not **irregular**: below `Unregelmäßig ab` (**0.42**). Irregularity = how much the strongest jolt varies from second to second. Re-enacted seizures measured 0.43–1.04, clapping/walking/running/brushing teeth 0.11–0.40, dancing up to 0.66. History: *“Unregelmäßige Bewegung (0.71) wie bei einem Anfall – Lernen hält nicht zurück”*.

**Pre-installed examples.** Since v88 the watch starts with 27 examples measured on the author's watch: 9 re-enacted seizures, plus walking, running, dancing, clapping and brushing teeth. They are listed on the phone as *vorinstalliert* (pre-installed) and can be deleted like any other example. Sports, cleaning, housework and everything else is learned per person from named false alarms. Learning also uses a new feature, **peakiness**. Since 0.9.12 they also carry the full watch position, irregularity and a heart-rate value: seizures +20 bpm (study threshold), everyday activities estimated from effort (brushing/clapping +5, walking +20, dancing +40, running +60). Until the watch knows your resting heart rate, it uses 70 bpm. Existing pre-installed examples are updated once; deleted ones stay deleted.

**Recorded examples carry all features.** Every calibration or recording run stores the full set of learning features. That is strength, peak, rhythm and its spread, steps, orientation change and tilt, all computed per second like during monitoring. Heart rate is left out, because a re-enactment does not raise it. Before v83 only strength, peak and rhythm were stored.

**False alarms that resemble a seizure are recorded, never filtered.** When a named false alarm is close to a seizure example, the history notes it as *“⚠ Fehlalarm „Tanzen“ ähnelt einem Anfall (78 %) – so eine Bewegung löst weiter Alarm aus”* (false alarm resembles a seizure, still raises the alarm). When a new seizure example is close to saved false alarms, the history lists which ones. On the phone (*Lernen*, open an activity), every everyday example shows its similarity to the nearest seizure example. Examples that count as close are marked in orange.

Otherwise the alarm comes as usual. **Contradictions** are shown on the watch and phone: an activity whose examples look like seizures (*“'Dancing' looks like a seizure to the watch – it will not be filtered out”*), and almost identical movements given different names.

### Adding a missed seizure or fall later (phone)

*Settings → Activities & learning → Nachtragen*: pick the **start** (date and time via the Android calendar/clock), the **duration** and **what it was** (seizure, fall or an activity). The watch takes its per-second recording of that period as an example. **Heart rate & steps from Samsung Health** shows, via Health Connect, the heart rate (average, min, max and the highest value per minute), steps and sleep around that period (±10 min); this summary is saved with the entry in the history. Health Connect is only read, never written; Samsung Health must share its data with Health Connect (*Samsung Health → Settings → Health Connect*).

### Own seizure profiles

*Phone → Settings → Activities & learning → Seizure profiles*: add positions in which your seizures usually happen (e.g. *in bed*, *at the desk*), get into that position with the watch on and tap **Record position now** (also on the watch: *Settings → Detection*). While the watch is in such a position (gravity direction within `Abweichung bis`, default **30°**), the seizure strength limit is lowered to `Grenze dort` (default **70 %**) and learning does not hold back an alarm. Each profile has an on/off switch and a free note (heart rate, duration, time of day …). `Uhr am Arm` (left/right) is stored with every example for later analysis only.

### Shorter calibration

*(Removed in v84: `Kurz kalibrieren` — the seizure calibration no longer has everyday steps.)* Previously: the seizure calibration skipped *walking* and *brushing teeth* when the activity list already had at least `Beispiele mindestens` examples of them; *calm* and *re-enact seizure* always stay. The result screen then uses the stored examples for the threshold check and offers **“Use limit N”** — a suggested strength limit 40 % of the way from everyday movement to shaking (closer to everyday = more sensitive).

### Continuous recording

The watch keeps **one value per second** (strength, peak, rhythm, steps, orientation, heart rate if measured, state) for `Messwerte aufheben` hours (default **48 h**), one file per hour in device-protected storage. It is the basis for naming false alarms, adding missed seizures later and learning.

---

## Seizure types and body signals (research)

*Background research (November 2026) for the design of EpiEye — not medical advice. Which seizure type someone has must come from their neurologist (doctor's letter, EEG report).*

### Seizure classes

The International League Against Epilepsy (ILAE) updated its classification in 2025: **focal** (starts in one part of the brain, may spread), **generalised** (starts in both hemispheres), **unknown** and **unclassified** — 21 seizure types in total. Focal (and unknown) seizures are further described as with **preserved** or **impaired consciousness**. Everyday names such as “absence” or “tonic-clonic” remain in use.

| Seizure type | What it looks like | Duration | Visible to a wrist sensor? |
|---|---|---|---|
| **Tonic-clonic** (generalised, or focal to bilateral) | stiff (tonic) → rhythmic jerking (clonic) → motionless afterwards | tonic ~13 s, clonic ~40 s | **yes** — wrist accelerometry reaches ~93 % sensitivity in studies |
| **Absence** | blank stare, unresponsive, sometimes eyelid fluttering | a few seconds | **no** — almost no movement |
| **Focal with impaired consciousness** | staring, pausing, often small automatisms (lip smacking, fumbling) | usually 30 s – 2 min | **hardly** — movement too small |
| **Focal motor** | jerking or stiffening of **one** body part or side — can be only a leg | seconds – minutes | only if the watch arm is involved |
| **Hyperkinetic** | pedalling, kicking, thrashing; often from sleep, often in clusters | usually < 2 min, often ~30 s | partly — legs strong, arms less |
| **Myoclonic** | single brief jerks | fractions of a second | single impacts, no rhythm |
| **Atonic / tonic** | suddenly limp or stiff, often a fall | seconds | via **fall detection** |

**Common features useful for detection:** sudden onset (everyday activities ramp up); each person's seizures are usually **stereotyped** (so the person's own recorded seizures are the best examples — better than a simulation, which tends to be stronger than real jerking); the clonic phase **slows down** (longer pauses between jerks), while dancing or clapping keeps its beat; **stillness afterwards** (postictal immobility, longer when the clonic phase slowed); and **unresponsiveness**, which a watch cannot measure passively but can test (“tap me”).

### Body signals during seizures

| Signal | What happens | On the Galaxy Watch |
|---|---|---|
| **Heart rate** | rises in ~70 % of focal and ~64 % of tonic-clonic seizures, typically by **≥ 30 bpm or > 50 %**; often starts **before** or within 30 s of onset, peak within ~60 s. Tonic-clonic: on average **75 → 143 bpm**. In a wrist-PPG study, ictal tachycardia was found in 60 % of focal seizures (47 % of non-motor ones) and preceded limb movement by a median of 16 s. Slowing (bradycardia) and asystole are rare. | yes (used during suspicion/alarm); inaccurate during strong movement |
| **Heart-rate variability** | becomes more uniform (sympathetic surge), sometimes seconds before onset | heart rate with inter-beat intervals via the Samsung Health Sensor SDK |
| **Blood oxygen (SpO2)** | below 90 % in about a third of focal seizures (median ~47 s); after generalisation mean nadir ~75 % | SDK; needs stillness → useful **after** the jerking as confirmation |
| **Skin conductance (EDA)** | rises (stress sweat), especially with and after tonic-clonic seizures | SDK, Galaxy Watch8 or newer (to be checked on this watch) |
| **Blood pressure** | rises during seizures | **no** — only in Samsung's own app after cuff calibration |
| **Skin temperature, ECG** | too slow / needs a finger on the watch | not usable for detection |

A wearable ECG study detected 90.5 % of non-convulsive seizures — but only in patients whose seizures change the heart rate strongly; a change of more than 50 bpm predicted who would benefit. Whether heart rate helps therefore depends on the individual — the *add later* feature with Health Connect data shows it.

### My seizure types — `Meine Anfallsarten`

On the first start, the phone (status page) and the watch (main menu) ask once which seizures the person has; later it is under *Einstellungen → Meine Anfallsarten*. Several can be chosen, **by name or by description** (*“nach Name” / “nach Beschreibung”*, e.g. *“Blank stare, unresponsive, chewing, fumbling with clothes”*). *Weiß ich nicht* (I don't know) keeps the defaults. Each chosen type shows an honest hint about what a wrist sensor can see.

### One detector per seizure type

The seizure types look very different at the wrist, so one set of limits would always be a compromise (lowering the rhythm limit for hyperkinetic seizures would raise false alarms for everything else). EpiEye therefore runs **one detector per seizure type**, each with its own values, **in parallel**; the first one that reaches its *Alarm nach* starts the alarm, and the history and alarm screen name it (e.g. *“Verdacht … · Hyperkinetisch”*).

| Detector | Runs | Strength from | Rhythm | Alarm after | Steps filter | Learning | Why |
|---|---|---|---|---|---|---|---|
| **Allgemein** (general, tonic-clonic) = page *Erkennung* | **always** | 10 | 2.0 – 8.0 Hz | 5 s | on | on | Strong rhythmic jerking 1–3 min. Always on, because other seizures can evolve into a tonic-clonic one. |
| **Focal motor** | if chosen | **7** | 2.0 – 8.0 Hz | **10 s** | on | **off** | Weaker, often one limb, usually aware → lower limit, a bit later, the person can usually cancel. Wear the watch on the more affected arm. |
| **Hyperkinetic** | if chosen | 10 | **1.0 – 6.0 Hz** | 5 s | on | **off** | Sweeping, slower movements, often only ~30 s — too short for *Immer Alarm nach*. Switch the steps filter off if the watch counts the thrashing as steps. |

Each detector also has **`Puls bestätigt Anfall`** (heart rate confirms seizure, default on): if the heart rate is clearly raised, learning never holds the alarm back. Every value can be changed under *Meine Anfallsarten → (type)* on the watch and phone, with *Empfehlung wiederherstellen*. Lower limits after a fall and in seizure positions (profiles) apply to all detectors.

Remaining recommendations (only after *Übernehmen*): tonic-clonic → fall detection and *more sensitive after a fall* on; atonic/tonic → fall detection on, sensitivity **Hoch**; focal with impaired awareness → *measure heart rate continuously* on. Absence and myoclonic: hint only.

The choice is stored on the watch and synced with the phone. The exact seizure type should come from the neurologist.

> [!NOTE]
> **Simulating is not the real thing.** Strong simulated shaking is usually stronger and more regular than a real seizure, and it raises the suggested limit from calibration. Better: add real seizures later from the recording (*Nachtragen*), simulate *your* seizure type rather than hard shaking, and when in doubt shake too weakly rather than too strongly.

**Sources:** [ILAE update (Epilepsy Action)](https://www.epilepsy.org.uk/news/ilae-updates-how-seizures-are-classified) · [ILAE position paper (PubMed)](https://pubmed.ncbi.nlm.nih.gov/40264351/) · [Wearable seizure detection meta-analysis (CURE Epilepsy)](https://cureepilepsy.org/news/automated-seizure-detection-with-non-invasive-wearable-devices-a-systematic-review-and-meta-analysis) · [Ictal tachycardia by wrist PPG (PMC8470979)](https://pmc.ncbi.nlm.nih.gov/articles/PMC8470979/) · [Heart rate in seizures, review (Frontiers 2021)](https://www.frontiersin.org/journals/neurology/articles/10.3389/fneur.2021.642645/pdf) · [Ictal tachycardia in GTCS (AES)](https://aesnet.org/abstractslisting/ictal-tachycardia-in-generalized-tonic-clonic-seizures) · [Heart rate in partial seizures (BMC Neurology 2001)](https://link.springer.com/article/10.1186/1471-2377-1-5) · [Ictal hypoxemia (Bateman et al.)](https://Sudepwiki.Pathology.Jhmi.edu/index.php/Ictal_hypoxemia_in_localization-related_epilepsy:_Analysis_of_incidence,_severity_and_risk_factors) · [Absence detection with EEG headband (CURE Epilepsy)](https://www.cureepilepsy.org/news/automated-detection-of-absence-seizures) · [Absence seizures (Epilepsy Society)](https://epilepsysociety.org.uk/absence-seizures) · [Hyperkinetic seizures (MedLink)](https://www.medlink.com/articles/hyperkinetic-seizures) · [GTCS phase durations (AES)](https://aesnet.org/abstractslisting/semiological-characteristics-of-generalized-tonic-clonic-seizures-assessed-with-video-eeg-and-semg) · [Clonic slowing and postictal immobility (AES)](https://aesnet.org/abstractslisting/progressive-slowing-of-the-clonic-phase-predicts-prolonged-postictal-immobility-in-tonic-clonic-seizures) · [Samsung Health Sensor SDK](https://developer.samsung.com/health/sensor/overview.html) · [EDA on Galaxy Watch (Samsung)](https://developer.samsung.com/codelab/health/electrodermal-activity.html)

---

## Fall detection

Seizures can start with a fall, and some seizures cause a fall **without** the shaking that the seizure detection looks for. Fall detection covers this gap. It uses the **linear acceleration** sensor (the same sensor type as the seizure detection, which keeps delivering while the display is off) at 50 samples per second for impact and stillness, and the **gravity** sensor for the wrist position. It works in three phases:

```mermaid
flowchart LR
    A[Impact<br/>≥ threshold in g] --> B[Settle<br/>2 s]
    B --> C{Arm still for<br/>“Ruhe danach” s?}
    C -->|moves| X[No fall<br/>e.g. got up again]
    C -->|still| D{Position changed<br/>≥ 30°?}
    D -->|no| X
    D -->|yes| E[STURZ ERKANNT?<br/>same countdown + emergency call]
```

1. **Impact** — a short, very strong acceleration above the **impact threshold** (in g; 1 g = 9.81 m/s²).
2. **Settle** — 2 seconds are ignored while the body comes to rest.
3. **Stillness + position** — for *“Ruhe danach”* seconds (default 5) the arm must lie still (hardly any movement, evenly), **and** the wrist must be oriented differently than before the fall (at least 30°, measured from the direction of gravity about 1–2 s before the impact).

If the arm moves during the stillness phase, it was not a fall (or the person got up). Every impact above the threshold that is **rejected** is noted in the history as *“Sturz-Prüfung: … (verworfen)”* with the reason — useful for tuning the sensitivity. If the watch delivered the sensor data late (e.g. while the display was off), the *“Sturz erkannt”* entry is marked *“⚠ … s verspätet ausgewertet”*. If it starts shaking, the seizure detection takes over. A detected fall triggers the **same countdown and emergency sequence** as a seizure; the alarm screen says *“STURZ ERKANNT?”*, the SMS says *“Möglicher Sturz (evtl. Anfall)”* (possible fall, maybe a seizure), and the history shows a **STURZ** card with impact, threshold, position change and stillness.

### Calibration and sensitivity work together

The **calibration** measures how hard your simulated fall hits; the **sensitivity** decides how far below that the threshold lies:

| | How the threshold is set |
|---|---|
| **Calibrated** | Threshold = a share of the measured **fall** impact: **Niedrig** (low) 80 % (fewer false alarms), **Mittel** (medium) 60 %, **Hoch** (high) 45 % (fewer missed falls). |
| **Not calibrated** | Fixed estimates: Niedrig 5.0 g · Mittel 3.5 g · Hoch 2.5 g. Calibration is recommended. |

The threshold deliberately does **not** have to lie above everyday knocks: a slap against the arm often reaches it too, but afterwards the arm does not lie still in a new position, so phase 3 filters it out. The everyday value is measured and shown for information. *(An earlier version placed the threshold between knock and fall; at the author's watch that put it at 9.0 g against falls of 9.7–10.7 g — too close, falls were missed.)*

**Missed falls are visible:** monitoring already checks from **half** the threshold on. If something looks exactly like a fall but the impact was too weak, the history says *“sah aus wie ein Sturz, aber Aufprall … unter der Grenze (nicht ausgelöst)”* — a sign to raise the sensitivity.

*Settings → Sturzerkennung → Kalibrieren* (or *Settings → Kalibrierung*), on the watch **or on the phone** — three steps, each repeated several times (see [Calibration](#calibration) for how runs, beeps and pauses work):

| Step | What to do in each run |
|---|---|
| 1 · `Klatschen` (clapping) — *must not trigger* | Clap your hands hard. |
| 2 · `Auf den Tisch hauen` (hitting the table) — *must not trigger* | With the watch hand, hit the table hard, alternating between fist and flat hand (palm down). |
| 3 · `Sturz` (fall) — *should trigger* | **Only onto a soft surface!** Stand on the bed, let yourself fall sideways or backwards onto the mattress and stay lying until it beeps. |

Each run records the **strongest impact in g**. The result shows every run, the everyday value (strongest knock of steps 1–2) and the fall value. The fall value is the **weakest valid fall** (runs below 1.5 g count as *“zu schwach”*, too weak, and are ignored), so a lighter real fall is still detected. *Übernehmen* (apply) stores the values and writes them to the history.

While a calibration (seizure or fall) is recording, monitoring is paused so that the calibration itself cannot raise an alarm.

---

## Heart rate

From the start of a suspicion until the alarm ends, the watch measures the **heart rate**. It is shown live on the monitoring and alarm screens (*❤ 128 bpm*), and a summary is written to the incident in the history, e.g. *“❤ Puls (Alarm): 88 → max 142 → 121 bpm (Ø 118, 45 s) · Ruhepuls 64”*. Requires the body-sensor / heart-rate permission.

Heart rate is used as a **confirmation, not a condition** — about 30–40 % of seizures do not raise it, and during strong jerking the optical sensor is often inaccurate:

- **Confirmation (all movement detectors):** if the heart rate is ≥ *Anstieg ab* (default **+30 bpm**, from studies: rise ≥ 30 bpm or > 50 %) above the resting heart rate — without a known resting rate: ≥ **100 bpm** — learning never holds the alarm back.
- **Resting heart rate by short measurements** (*Ruhepuls messen alle*, default **every 10 min**, 0 = off): when the watch is still and no steps were counted for *Ohne Schritte seit*, the heart-rate sensor runs for about **40 s**; the first 10 s are ignored (the sensor settles). The resting rate is the median of these readings over the last hour (at least 10). The green LED is what costs battery, so short measurements are much cheaper than measuring continuously. History: *“❤ Ruhepuls 64 bpm (Kurzmessung)”* (written again when it changes by 5 bpm or more). The phone shows the resting rate too.
- **Heart rate confirms seizure** (*Bestätigt ab*, default **+20 %**): the pulse counts as raised from **20 % above the resting rate or above 100 bpm** — the usual study definition of ictal tachycardia. In a study with a wrist PPG sensor this was met in about 60 % of focal seizures ([Sensors 2021](https://pmc.ncbi.nlm.nih.gov/articles/PMC8470979)). The heart rate only ever confirms; it is never a condition for an alarm.
- **Test without pulse** (*Erkennung ohne Puls testen (1 h)*, watch and phone): when you re-enact a seizure your pulse is normal. For one hour the heart rate confirms nothing, is not stored in learning examples and gives no heart-rate alarm — you test the movement only. Ends by itself after 1 h; start and end are written to the history.
- **`Puls dauerhaft messen`** (measure continuously, default **off**, only needed for the heart-rate alarm): the heart-rate sensor runs all the time (batched like the motion sensors). The **resting heart rate** is the median of readings taken while the watch was still and no steps had been counted for *Ohne Schritte seit* minutes (needs about 30 readings). The history notes the sensor's buffer size: with **0**, readings are lost while the watch sleeps. **Battery cost not yet measured.**
- **Heart-rate alarm** (only with *focal with impaired awareness* chosen and continuous measuring on): heart rate **suddenly** (30–90 s earlier still below half the rise) at least *Puls-Alarm ab* (default **+30 bpm**) above rest, **hardly any movement**, **no steps** for *Ohne Schritte seit* (default **5 min**, after walking or sport the pulse stays high), for *Puls-Alarm nach* (default **20 s**) → the [responsiveness test](#responsiveness-test--alles-ok) *“Alles ok?”*, without a tap the normal countdown. History: *“❤ Puls-Verdacht: 128 bpm (Ruhepuls 66) seit 20 s …”*, alarm *“ALARM – Countdown … (❤ Puls …)”*.
- **Learning:** every example also stores the average heart rate above rest (*Puls über Ruhe*, unknown without heart rate or resting rate). The 9 pre-installed seizure examples carry the study value **+20 bpm** (20 % above a resting rate of about 70–100); real seizures (*Doch ein Anfall*, *Zeitraum hatte ich Anfall*) bring their own measured rise and gradually take over.

---

## Calibration

*Settings → Erkennung (Detection) → Kalibrieren*, or *Settings → Kalibrierung (Calibration) → Anfall kalibrieren*

**From the phone:** *Einstellungen → Kalibrierung → Anfall kalibrieren / Sturz kalibrieren*. The phone is the remote control and the big screen (animation, instructions, countdown, live value, results, repeat/next); measuring still happens on the watch, which also beeps and vibrates. The watch screen may stay off — monitoring must be running then (Android only delivers sensor data in the background to a foreground service). The watch app, if open, shows the same steps.

Calibration measures **your own** movements so that you can see how far they are from the alarm thresholds. Since v84 there are two separate kinds.

**Why re-enact instead of shaking?** Shaking your arm on purpose is much stronger and more regular than a real seizure. A threshold placed below such shaking can still be far above a real seizure. So the seizure calibration asks you to **re-enact a real seizure**: the posture, the stiffening, the jerking and how it slows down, the way others saw it or the way it looks in a video.

**Posture is your choice, not your seizure type.** The picture and instruction start from *My seizure types*: lying for tonic-clonic and hyperkinetic, sitting for focal types only. The button on the instruction screen (*Liegend · antippen: sitzend* / *Sitzend · antippen: liegend*) switches it at any time. Pick the position you are usually in when a seizure happens. The measuring is the same in both positions; only the picture, the instruction and the saved posture profile change.

- **`Anfall kalibrieren` (Calibrate seizure)** has only one step: **`Anfall nachstellen`** (re-enact seizure). Sit or lie down the way your seizures usually happen and re-enact the movements as others have seen them, or as in a video of one of your seizures. Do it **rather too weak than too strong**. The instruction and the picture follow *My seizure types*:
  - tonic-clonic: lying, stiffen briefly, then rhythmic jerking that slows down;
  - focal motor: only the affected arm, weakly;
  - hyperkinetic: lying, thrashing;
  - focal with impaired awareness: sitting still, staring, fumbling with the fingers.

  The picture shows **lying** (tonic-clonic, hyperkinetic) or **sitting** (only focal types). A button on the instruction screen (watch and phone, *Liegend · antippen: sitzend*) switches between them, and the choice is remembered.
  The **watch position** during this step is saved as the seizure profile *“Haltung aus der Kalibrierung”* (posture from calibration). In that posture a lower limit applies. The profile is replaced at each calibration and can be edited on the phone. Everyday reference values no longer need to be measured each time. They come from your saved walking and brushing-teeth examples, or from the built-in standard (walking ≈ 3.8). Before v84 this calibration also had the steps *Ruhig*, *Gehen* and *Zähneputzen* (still, walking, brushing teeth).
- **`Alltag aufnehmen (kein Anfall)` (Record everyday movement, not a seizure)**: choose a movement from the list (walking, dancing, clapping, brushing teeth, sports, housework … or your own names) and act it out. On the phone you can also create a new name (*＋ Eigener Name …*). Each run is stored as an example of that activity for learning, exactly like a named false alarm.

### How a step runs

```mermaid
flowchart LR
    A[Instruction<br/>animated picture] -->|Start| B[3 s get ready<br/>ticks]
    B --> C[Beep + vibration<br/>run 1 recording]
    C --> D[Double beep<br/>+ double vibration]
    D --> E[Pause<br/>ticks in the last 3 s]
    E -->|next run| C
    D -->|last run| F[Step result<br/>every run + summary]
    F -->|Weiter| G[Next step]
    F -->|Schritt wiederholen| A
```

- Every step shows an **animated picture** of what to do, in the style of Samsung's own measuring guides: flat grey hands, arms and whole persons with faceted shading (hands with separate fingers, persons with head, torso and jointed arms and legs), the watch in black with a white ring, blue triangles for movement and impact (drawn by the app as vector paths, no image files). The fall picture shows two falls in turn: sideways and backwards onto the back.
- Every step is repeated **several times** (*Durchläufe*, default **3**), and **each run is measured on its own** (default **10 s** per run, **8 s** pause in between).
- **Start and end of every run are signalled by a beep and a vibration**, so you don't have to look at the display: one long beep = go, two beeps = stop. During the get-ready time and in the last 3 seconds of a pause the watch ticks quietly.
- After each step the watch shows **every run** (average strength · peak · rhythm) and a **summary**: mean ± spread (standard deviation). If a run went wrong, repeat the step.
- The final result shows all steps and checks the current settings: *“✓ Grenze 10 liegt zwischen Alltag (bis 3.8) und Anfall (ab 27.0)”* (threshold lies between everyday and the re-enacted seizure), otherwise a ⚠ hint. A ⚠ hint also appears if the rhythm of the re-enacted seizure lies outside the rhythm range.
- The result is **stored**: it stays visible on the detection page (*“Letzte Messung”*, last measurement), is shown on the **phone** (*Settings → Kalibrierung*), and is written to the **history**.

The animations follow the look of Samsung's own measuring guides on the Galaxy Watch. A running HTML preview of all nine animations (round watch frame and phone view; `?t=0.3` freezes the time, `?blatt=1` shows single frames) is in [`docs/animationen/Kalibrier-Animationen_Vorschau.html`](docs/animationen/Kalibrier-Animationen_Vorschau.html) (open it in a browser). The drawings are original work; no Samsung images are included in the app or in this repository.

**How to use the result:** the strength threshold should sit clearly **above** your everyday activities (walking, brushing teeth) and clearly **below** the shaking value. With the measurements above, the default threshold of 10 leaves a wide margin on both sides. A large spread means the runs differed a lot — repeat the step or add more runs.

Calibration uses exactly the same analysis code as the background monitoring, so what you see is what the detector sees.

**Raw data:** after every run the watch saves the raw motion values as CSV: time in ms, movement x/y/z in m/s², and the direction of gravity. Files go to `kalib_roh/` in device-protected storage, and the newest 30 files are kept. They are for the developer, for example to derive default thresholds from a seizure re-enacted after a video. With a debug build you can fetch them with `adb exec-out run-as io.github.turgayturk.epieye tar c -C /data/user_de/0/io.github.turgayturk.epieye/files kalib_roh > kalib_roh.tar`. On the phone, *Einstellungen → Lernen → Anfall → Anfall nachstellen (aufnehmen)* records the seizure on its own, without the other calibration steps. Monitoring is paused while it runs, so no alarm is sent.

---

## Medication reminders

The watch reminds you to take your medication — on time, even when the app is closed, after a restart and in deep sleep.

**Per medication:** name (e.g. *Levetiracetam 500 mg*), **one or more times** per day — or **no time at all** (stored only, no reminder; e.g. a tablet *as needed*, with the condition in the note such as *“if blood pressure is above 140”*) — **weekdays** (default daily), an **intake hint** — *Egal* (any), *Nüchtern* (on an empty stomach), *Zum Essen* (with food), *Nach dem Essen* (after food) — an optional note (e.g. *with plenty of water*) and an on/off switch.

```mermaid
flowchart LR
    A[Time reached] --> B[Watch vibrates<br/>💊 name · hint · time]
    B -->|"Genommen ✓"| C[History: taken ✓<br/>+ how many minutes late]
    B -->|"Später"| D[Remind again in<br/>“Später” minutes]
    B -->|no reaction| E[Remind again after<br/>“Nachhaken” minutes]
    D --> B
    E -->|up to “Nachhaken” times| B
    E -->|still nothing| F[History: missed]
```

- The watch turns its display on and opens a large reminder screen with **Genommen ✓** (taken) and **Später** (later); the same buttons are in the notification.
- **The phone shows the reminder too** (with the same two buttons). Whatever you press — on the watch or on the phone — counts on the watch, and the reminder disappears from both. The main menu shows *“💊 N Einnahmen offen”* while doses are open.
- Every step goes into the history (filter *Medikamente*): reminder, taken (with delay), later, missed — useful for the doctor.
- Reminders are scheduled with exact alarms that also fire in deep sleep, and are re-planned after a reboot, an app update and when the time or time zone changes.
- **Medication list in the emergency SMS:** when an alarm is sent, every contact also gets a separate SMS with **all** medications — name, times or *as needed*, intake hint and note — so helpers and paramedics know what the person takes. Example: *“EpiEye – Medikamente von Alex: Tablette A 500 mg (08:00, 20:00, zum essen); Tablette B (bei Bedarf, wenn Blutdruck über 140)”*. Can be switched off (*Liste in Notfall-SMS*).
- Medications can be managed on the **watch** (*Einstellungen → Medikamente*: times in steps of 1 h / 15 min, days *daily / Mon–Fri / Sat–Sun*) and more comfortably on the **phone** (*Einstellungen → Medikamente*: time picker, any combination of weekdays). Both stay in sync.

---

## Countdown and alarm

When an alarm starts:

- The watch screen turns on — even when locked — and shows a large countdown (default **15 s**).
- The watch vibrates every two seconds.
- A high-priority notification with a **“Mir geht's gut”** (I'm OK) button appears, so the alarm can also be cancelled from the notification.
- The location request starts immediately, so a position fix is usually ready by the time the countdown ends.

Pressing **“Mir geht's gut”** during the countdown cancels everything — **nothing has been sent yet**. The history records the cancellation.

When the countdown reaches zero, the emergency sequence starts.

---

## Emergency call sequence

### The messages

Each contact receives **two separate SMS**:

1. **Alarm text** — includes the coordinates as plain numbers:
   > EpiEye-ALARM: Möglicher epileptischer Anfall bei Alex! Standort: 48.137154, 11.576124 (+/- 12 m). Gleich kommt ein Anruf - hörst du nur Stille oder Geräusche, ist es ein Anfall. Bricht der Anruf ab, ruft EpiEye sofort wieder an.

   *(EpiEye ALARM: possible epileptic seizure for Alex! Location: … A call is coming — if you only hear silence or noise, it is a seizure. If the call drops, EpiEye will call again right away.)*

2. **Map link** — only the link:
   > Karte: https://maps.google.com/?q=48.123456,18.123456

If *Puls in Notfall-SMS* (heart rate in emergency SMS) is on — default **off** — the alarm text also contains the last measured heart rate and the maximum so far, in the contact's language, e.g. *“Puls zuletzt 128 bpm (max 142), an der Uhr gemessen - bei Bewegung ungenau.”* The optical sensor is often inaccurate during strong shaking, so the SMS says so.

If medications are stored and *Liste in Notfall-SMS* is on, a third SMS lists them (see [Medication reminders](#medication-reminders)).

**Why two messages?** Some mobile providers filter or delay SMS that contain links. Splitting them guarantees that the alarm text — with the coordinates — always gets through, even if the link message is held back. Each contact receives the map link **only once**.

The location comes from the fused location provider (GPS / network). If no fresh fix is available, the last known position is used; if there is none at all, the SMS says *“Standort unbekannt”* (location unknown).

### Who is notified — “Benachrichtigen” (Notify)

This one setting controls both SMS and calls:

#### `Bis jemand abnimmt` (Until someone answers) — default

```mermaid
sequenceDiagram
    participant A as EpiEye
    participant K1 as Contact 1
    participant K2 as Contact 2
    A->>K1: Alarm SMS + map link
    A-->>A: wait for delivery (max. 10 s)
    A->>K1: Call (speaker on)
    Note over A,K1: no answer within ring time (20 s) → hang up
    A->>K2: Alarm SMS + map link
    A-->>A: wait for delivery (max. 10 s)
    A->>K2: Call
    K2-->>A: answers
    Note over A: Stop — no further SMS or calls
```

Contact by contact: SMS → wait for delivery → call. As soon as one contact **answers**, the sequence stops. Contacts further down the list are **not** bothered.

#### `Alle Kontakte` (All contacts)

All contacts receive the SMS **immediately**, then everyone is called one after another — even after someone has answered.

### The call logic in detail

| Step | What happens |
|---|---|
| **Wait for SMS delivery** | Before each call the app waits until the network confirms the SMS was **delivered** (not just sent) — at most *“Warten auf SMS”* seconds (default **10 s**, 0 = call immediately). This way the contact already knows what is happening when the phone rings. |
| **Call** | The call is placed with the **speakerphone on**, so the contact can hear what is going on around the wearer. |
| **Ring time** | If nobody answers within *“Klingeldauer”* seconds **from dialling** (default **20 s**), the app hangs up and moves to the next contact. Set this shorter than your contacts' voicemail delay. |
| **Answered?** | Android gives apps no direct “answered” signal. After the call ends, the app checks the **call log**: a duration greater than zero means the call was answered. |
| **Answered just as the ring time ended** | If the contact picked up at the very moment the app hung up, the app calls that contact **straight back, without a time limit**. The alarm SMS tells contacts: *“Bricht der Anruf ab, ruft EpiEye sofort wieder an.”* (If the call drops, EpiEye will call again right away.) |
| **Call detection (phone, Android 13+)** | Optional but recommended: on the status page, *“Anruf-Erkennung” › “Anmelden”* (register; called “Koppeln” before v0.9.7) registers the phone app with Android as the **companion app of the watch** (watch device profile). Android then lets it follow ongoing calls (`InCallService`, `MANAGE_ONGOING_CALLS`), so it sees the moment a contact **answers** and **no longer hangs up a conversation** after the ring time (history: *“… hat abgenommen – Gespräch läuft”*). The watch profile always grants a fixed set of permissions (phone, SMS, contacts, calendar, nearby devices, eSIM provisioning, ongoing calls); EpiEye uses only the call-related ones. Calls made by the watch itself over its eSIM are not covered. A voicemail still counts as “answered”.  Watch and phone are already paired via Bluetooth; this extra step only tells Android that EpiEye belongs to that watch. EpiEye offers this once by itself as soon as the watch is connected. It finds the paired watch among the phone's Bluetooth devices (permission *Nearby devices*), so the system dialog only asks “Allow EpiEye to manage <watch>?” and you tap once. If you cancel, the next attempt shows all nearby Bluetooth devices.|

> [!NOTE]
> A contact's **voicemail** can count as “answered” if it picks up faster than the ring time. Keep the ring time short enough.

---

## Phone first, watch as fallback

The watch's eSIM reception can be weak, while the phone usually has good reception. With the setting *“Über Handy (wenn erreichbar)”* (via phone when reachable), which is on by default:

1. When the countdown ends, the watch looks for the phone app over the Wearable Data Layer (Bluetooth / Wi-Fi).
2. If the phone is reachable, the watch sends it the complete job: texts, contacts, and all alarm settings.
3. The **phone** sends the SMS and makes the calls, and reports every step back to the watch, where it is shown live and written to the history.
4. **Fallback:** if the phone is not reachable, if sending fails, or if the phone does not confirm within **15 seconds**, the **watch takes over** and sends SMS / calls itself.

**Duplicate protection:** if the phone confirms late — after the watch has already taken over — the watch stops its own run. The phone also ignores a second emergency job within 5 minutes. Every contact receives the alarm SMS only once.

### Nobody reached — local alarm tone

At the end of the sequence EpiEye checks whether **anyone was reached**: at least one alarm SMS left the watch/phone successfully, or a contact answered. If not — e.g. no mobile network, no phone connection, or nobody picked up — the watch switches to a **loud alarm tone with vibration** and shows *“Mir geht's gut”*, so that people nearby notice. Setting: *Alarmton, wenn niemand erreicht*.

A call that **never connects** (e.g. no network) no longer blocks the sequence: after the ring time the app notes *“kam nicht zustande”* (did not connect) and moves on to the next contact.

---

## All clear (“I'm OK”)

After the emergency call has been triggered, the alarm screen still shows **“Mir geht's gut”** (I'm OK — *sends an all-clear*). Pressing it:

- stops all further calls,
- sends an all-clear SMS:
  > EpiEye-Entwarnung: Bei Alex ist alles in Ordnung, der Alarm wurde aufgehoben.

  *(EpiEye all clear: Alex is fine, the alarm has been cancelled.)*

The all-clear goes **only to the contacts who actually received an alarm SMS** — contacts who were never notified are not confused by an all-clear about an alarm they never got. Whichever device sent the alarm (phone or watch) also sends the all-clear.

---

## Background operation

Monitoring has to work with the screen off and the app closed:

| Mechanism | Purpose |
|---|---|
| **Foreground service** of type `health` | Keeps the monitoring alive; shows a permanent, low-priority “Monitoring active” notification. |
| **Partial wake lock** | Keeps the CPU running so sensor data is analysed even with the screen off. |
| `START_STICKY` | Android restarts the service if it is ever killed. |
| **Exemption from deep sleep (Doze)** | **Required.** When the arm lies still and the display is off, the watch enters Android's deep sleep (*Doze*), which ignores the wake lock — sensor data was then evaluated up to **77 s late**, so a fall alarm only came when someone looked at the watch. With the exemption the alarm comes on time (tested). The main menu shows *“✓ Tiefschlaf-Ausnahme aktiv”* (green) when it is set, otherwise *“⚠ Tiefschlaf-Ausnahme fehlt”* with a button to allow it; if the watch has no dialog for this, run once on the PC: `adb shell dumpsys deviceidle whitelist +io.github.turgayturk.epieye`. The history also notes a hint when monitoring starts without the exemption. |
| **Sensor flush every second** | While the arm lies still, the watch holds sensor data back in its buffer (measured: up to ~50 s) and only releases it when the buffer is full or the display turns on. That would delay a fall alarm until someone looks at the watch. EpiEye therefore asks the watch every second to hand over all buffered values (`SensorManager.flush`). |
| **Wake-up sensor** | The wake-up variant of the motion sensor is used when available, so measurements keep coming in while the display is off. |
| **Boot receiver + Direct Boot** | If monitoring was on, it restarts automatically after a watch reboot or an app update — **already before the first PIN entry**. Settings, contacts and the history are kept in device-protected storage, so they are readable right after the boot. See the limitations below. |
| **Full-screen intent + screen wake lock** | Turns the display on and opens the app automatically on suspicion and alarm — even when the display is off or the watch is locked. |
| **Screen-on only when needed** | The screen is kept on only during calibration, suspicion and alarm — not during normal monitoring. |
| **Watchdog every 15 min** | If Android ever ends the monitoring service, an exact alarm restarts it within 15 minutes; the history notes *“⚠ Überwachung lief nicht – automatisch neu gestartet”*. The main menu shows *“⚠ Überwachung sollte laufen, ist aber aus”* with a restart button. |
| **Reachability check every minute** | Is an emergency call possible at all? If **neither the phone nor the watch's own mobile network** is reachable, the main menu and the permanent notification show *“⚠ Weder Handy noch Mobilfunk – Notruf nur als Alarmton”*, and the history notes when it changes. |
| **Diagnostic hints** | When monitoring starts, the history notes a *“Hinweis”* (hint) if something could prevent the screen from opening (missing full-screen permission, notifications off, no wake-up sensor). Suspicion entries are marked *“(Bildschirm war aus)”* when the display was off. |

> [!IMPORTANT]
> **After a reboot, before the first PIN entry: monitoring runs, but with limitations.**
> After the watch restarts (system update, empty battery, crash), EpiEye starts already before the first unlock (Android *Direct Boot*): it detects seizures and falls and raises the alarm (tested). Until the PIN has been entered once, however:
> - the **phone connection and location are not yet available** (Google services start only after unlocking), so the watch has to send everything itself over its **own eSIM** — with weak reception, SMS can fail;
> - the app **cannot check whether a call was answered**, so it keeps calling the next contacts;
> - the watch **does not show the alarm screen over its lock screen** (a Samsung / Wear OS restriction before the first unlock; notifications are hidden too). **To cancel, enter the PIN — the red *“Mir geht's gut”* screen appears immediately afterwards.**
> - the **alarm tone** may stay silent until the PIN is entered; the **vibration** works.
>
> **What to do:** after every restart, enter the PIN soon. This only affects the minutes between a restart and the first PIN entry; locking the watch later (e.g. taking it off) does **not** change anything.

---

## History / log

Every event is written to a permanent log **with the exact time** (date and seconds):
monitoring on/off, suspicion, alarm, location, every SMS (*sent ✓* / *delivered ✓* / *failed*), every call (*dialling*, *answered*, *not reached*, *hung up*), all-clear, phone/watch hand-over and system events.

**Crashes and unexpected stops** are logged too, on the watch and on the phone, without a PC or `adb logcat`. A crash catcher starts first, when the app process starts, even before the first PIN entry. It saves the full error: the cause chain and the EpiEye code lines involved. At the next start the report appears in the history as *“⚠ Absturz …”* (crash). The app also asks Android whether it was stopped in some other way since the last start. That covers freezes (ANR, with the lines where the app hung), crashes in system code, and being stopped by the system for low memory or high battery use while monitoring or an emergency call was running. Those appear as *“⚠ App wurde beendet: …”* (app was stopped). Normal stops are not listed: closing the app, updates and restarts. Please include these lines when you report a bug. Sharing the history from the phone includes them automatically.

### Exporting measurement data (phone)

*Einstellungen → Über EpiEye → Messdaten exportieren → „Von der Uhr holen“* (settings → about → export measurement data → get from watch). The watch packs everything into one ZIP file and sends it to the phone over the Wear OS data layer. No PC or `adb` is needed. **„Teilen“** (share) then offers the file through e-mail, Drive, Quick Share and so on. Every step and every error is shown, and after 2 minutes without an answer from the watch you get an error message.

**„Anonym teilen (für die Forschung)“** (share anonymously, for research) makes a second copy without your name, contacts, medications, the phone log and the backup; from the history only monitoring, suspicion and alarm entries stay (no SMS or calls with names). It contains measurements, recordings, learning examples and settings (including your seizure types). It is meant for the EpiEye community on GitHub Discussions, so detection can be improved with real data from many watches. Sharing is always voluntary.

Contents:
- `uhr/aufzeichnung/` (one value per second, last 48 h);
- `uhr/kalib_roh/` (raw data of the last 30 calibration or recording runs);
- `uhr/aktivitaeten.json` (learning examples);
- `uhr/einstellungen.json`, `uhr/verlauf.json`, `uhr/info.json` (version, device, arm);
- `handy/protokoll.txt`, `handy/info.json`.

> [!CAUTION]
> The file contains **health data** (movement, alarms, history, contact names in the settings). Only send it to people you trust.

### Backup and restore (phone)

Contacts, medication, all settings, calibration results, learning examples and seizure profiles survive a reinstall in two ways:

- **Automatically.** At every sync the phone keeps the last watch state that had contacts or medication. If the watch is later empty, for example after reinstalling it, the phone's status page shows *“Uhr ohne Kontakte und Medikamente – neu installiert?”* (watch has no contacts or medication – reinstalled?) with **„Wiederherstellen“** (restore) and *„Nein, neu anfangen“* (no, start fresh). If the phone is reinstalled instead, the watch sends everything back by itself.
- **As a file.** *Einstellungen → Über EpiEye → Sicherung* (settings → about → backup): **„Als Datei sichern“** (save as file) shares `epieye-sicherung-….json`. **„Aus Datei wiederherstellen“** (restore from file) reads it back after a confirmation. Use this when watch and phone are both reinstalled or for a new device. The file contains your contacts' names and phone numbers.

The history is not part of the backup; it stays in the measurement-data export. On the watch, the restore is noted in the history.

### My data (website)

[epieye.app/daten](https://epieye.app/daten/) opens an export ZIP or a backup JSON **in the browser only**. Nothing is uploaded and no external scripts are loaded; the ZIP is unpacked with the browser's own `DecompressionStream`. The page shows:
- alarms, suspicions without alarm, falls, emergency calls and false alarms over the period, with a chart per day;
- every event, with strength and rhythm from 30 s before to 60 s after, the thresholds and the suspicion/alarm phases;
- the learning library, with the similarity of each everyday activity to the seizure examples;
- the settings: contacts, medication, detection values and the last calibration.

### Grouping

All entries that belong to one incident — **suspicion → alarm → SMS → calls → all-clear** — share a group ID (the start time of the suspicion). The history shows them as **one expandable card**:

- **Collapsed:** title (*ALARM* or *Verdacht* / suspicion), time and a short summary, e.g. *“Notruf ausgelöst · 2 SMS ✓ · angenommen ✓ · Entwarnung”*.
- **Expanded:**
  - **Measurements:** average and peak strength, threshold, rhythm and allowed range, how many seconds the suspicion lasted, alarm-after and countdown values, and the **second-by-second** strength and rhythm.
  - **Sequence:** every single step with its time.

### Filters

`Alle` (All) · `Alarme` (Alarms) · `Anrufe` (Calls) · `SMS` · `Medikamente` (Medication) · `System`

The history is grouped **by day**, newest day and newest entry **at the top** (*Heute*, *Gestern*, then the date). Each day header shows the number of entries, alarms, suspicions and ⚠ warnings; tap it to expand or collapse. Only the newest day is open at first. Inside an alarm card the sequence stays in chronological order. Multi-line entries such as a crash report show only their first line; tap *▸ Details* for the rest. The phone's own log (*Handy-Protokoll*) is grouped the same way. Shared or copied text stays chronological. The watch keeps up to 800 entries; the newest 200 are synchronised to the phone.

---

## Watch app — screens

| Screen | What you see |
|---|---|
| **Main menu** | `Überwachung starten` / `anzeigen` (start / show monitoring), `Protokoll` (history), `Einstellungen` (settings; medication is a section there since v85). Warnings appear here too (e.g. missing deep-sleep exemption, no phone and no mobile network, open doses). |
| **Monitoring** | Current state, live strength and rhythm, stop button. |
| **Suspicion / alarm** | Large countdown, live values, **“Mir geht's gut”** button. Alarm screens override every other page; the back gesture is disabled during an alarm. |
| **Emergency running** | Live status of every step (looking for phone, SMS sent/delivered, calling …) and the all-clear button. |
| **Medication** | List of medications, add / change / remove, reminder settings. |
| **History** | Grouped cards with filter (see [History / log](#history--log)). |
| **Settings** | Six areas, each with a one-line summary: `Notfallkontakte` (contacts), `Alarm`, `Erkennung` (detection), `Sturzerkennung` (fall detection), `Kalibrierung` (calibration: runs, duration, pause, and both calibrations), `Sprache` (language). |

![Watch main menu](docs/screenshots/watch-menu.png)
![Watch monitoring](docs/screenshots/watch-monitoring.png)
![Watch alarm countdown](docs/screenshots/watch-alarm.png)
![Watch history](docs/screenshots/watch-history.png)
![Watch settings](docs/screenshots/watch-settings.png)

---

## Phone app — screens

The phone app has five tabs, shown as an icon bar at the bottom.

| Tab | Icon | Content |
|---|---|---|
| **Status** | ● | Connection to the watch, monitoring state with **start / stop** button, warning if no emergency contacts are set. |
| **Medication** | under ⚙ | Since v85 a section in the settings (*Einstellungen → Medikamente*), no separate tab any more; reminder notifications still open it directly. Medication list with time picker and any combination of weekdays, medication settings, and a *“Jetzt einnehmen”* (take now) card with large buttons when a dose is due. |
| **Settings** | ⚙ | All watch settings, editable on the phone (see below), plus *Anzeige* (display: language, font size). |
| **History** | ☰ | The watch's history with grouped cards, filters, a **chart** of the second-by-second measurements, and **Share** / **Copy**. |
| **Phone** | 📱 | The phone's own emergency log (what the phone did when it ran an emergency call), with **Share**, **Copy** and **Delete**. |

### Editing settings on the phone

- The **watch is the source of truth**. It sends its settings to the phone; changes made on the phone are sent back to the watch automatically (debounced by 0.7 s so that typing doesn't flood the connection).
- For 3 seconds after a local change, incoming updates from the watch are ignored, so values don't jump back while you are editing.
- **Contacts** can be picked from the phone book (*“Aus Telefonbuch wählen”*) or typed in. Each contact card shows the name, the number, and a row with **✎ Edit · ▲ ▼ (move up/down) · ✕ (remove)**. The order is the calling order.
- **“Benachrichtigen”** (Notify) is a single-line toggle: `Bis jemand abnimmt` | `Alle Kontakte`.

### Sharing the history

**Share** opens Android's share sheet (e-mail, messenger, Quick Share, Drive …) with the history as plain text, including all measurements, which is useful for the neurologist or for moving the log to a PC. **Copy** puts the same text on the clipboard.

![Phone status](docs/screenshots/phone-status.png)
![Phone settings](docs/screenshots/phone-settings.png)
![Phone contacts](docs/screenshots/phone-contacts.png)
![Phone history with chart](docs/screenshots/phone-history.png)
![Phone emergency log](docs/screenshots/phone-log.png)

---

## Languages

EpiEye is fully translated into **Turkish, German, English, Spanish, Italian, French, Slovak and Arabic** — every screen, notification, history entry and SMS on the watch and on the phone.

| | Behaviour |
|---|---|
| **App language** | Default **“Like system”**: the language of the device is used; if it is not one of the eight, **English** is used. A fixed language can be chosen in the settings (watch: *Settings → Language*, phone: *Settings → Display → Language*). The choice is **synced** between watch and phone. |
| **SMS language per contact** | Every emergency contact has its own **SMS language** (default *“Like system”*). The alarm SMS, the map link, the medication list, the all-clear and the *“missed dose”* SMS are written in that contact's language — so a Turkish-speaking relative and a German-speaking neighbour each get a message they can read. Set it on the watch (*Emergency contacts → contact → SMS language*) or on the phone (*Edit contact*). |
| **Arabic** | The whole interface switches to **right-to-left** on watch and phone. |
| **History** | Entries are stored in the language that was active when they were written. The history summary (*“SMS ✓”, “answered ✓”* …) is built from language-independent codes, so it stays correct after switching the language. |

> [!NOTE]
> SMS in Turkish, Slovak or Arabic contain characters outside the basic GSM alphabet. Such SMS hold only 70 characters per part instead of 160, so the alarm SMS is sent in several parts — the phone joins them automatically.

> [!IMPORTANT]
> The translations were written carefully but **not yet checked by native speakers**. Please have the alarm SMS in particular proofread before relying on it — corrections are welcome as an issue.

### How translations work (for developers)

- The **German text is the key**. In the code a text is written as `T("Überwachung gestartet")` (app language), `TIn(sprache, "…")` (a specific language, e.g. a contact's SMS language) or `N("…")` (marked for translation, translated later when shown). Placeholders are `{0}`, `{1}` …; numbers are formatted by the caller.
- All translations live in one table: [`tools/i18n/uebersetzungen.tsv`](tools/i18n/uebersetzungen.tsv) (one line per text, columns `de en tr es it fr sk ar`, separated by tabs).
- `python tools/i18n/i18n.py` checks that **every** text used in the code exists in **every** language with the same placeholders, and then writes `UeEn.kt … UeAr.kt` for watch and phone. `--neu` appends new texts from the code as empty lines, `--pruefen` only checks.
- Missing translation at runtime → English → German.
- Logic never compares translated text: the watch and the phone exchange status codes (`CODE|text`, e.g. `ANGENOMMEN|Anna answered ✓`) and the history stores the code with each entry.

---

## Settings reference

All settings are stored permanently on the watch and kept in sync with the phone. Values sent from the phone are clamped to the allowed range.

### Emergency contacts — `Notfallkontakte`

| Setting | Default | Range | Explanation |
|---|---|---|---|
| Contacts | none | up to **10** | Name and number. **The list order is the calling order.** Contacts without a number are ignored. A warning is shown while no contact is set. |
| `SMS-Sprache` (SMS language) | **Like system** | Like system · 8 languages | Language of all SMS to **this** contact. See [Languages](#languages). |
| `Dein Name` (Your name) | empty | text | Appears in the SMS (*“… seizure for **Alex**!”*). If empty, the SMS leaves the name out. |

> [!TIP]
> With MultiSIM the watch has the **same number** as the phone, so don't use your own number as a test contact. Test with a second person.

### Alarm — `Alarm`

| Setting | Default | Range / step | Explanation |
|---|---|---|---|
| `Countdown` | **15 s** | 5 – 120 s, step 5 | Time to cancel with *“Mir geht's gut”* before help is called. Shorter = faster help, longer = more time to cancel a false alarm. |
| `Ton im Countdown` (Sound during countdown) | **Doppelton** | Aus · Piepton · Doppelton · Glocke · Sirene · Weckton (Uhr) | Played every 2 s together with the vibration while the countdown runs — also alerts people nearby. Tap to cycle; the watch plays the sound as a preview. |
| `Benachrichtigen` (Notify) | **Bis jemand abnimmt** (Until someone answers) | or *Alle Kontakte* (All contacts) | See [Who is notified](#who-is-notified--benachrichtigen-notify). Controls SMS and calls together. |
| `Über Handy (wenn erreichbar)` (Via phone when reachable) | **on** | on / off | Let the phone send SMS and calls (better reception). The watch takes over automatically if the phone doesn't respond within 15 s. If off, the watch always does it itself. |
| `SMS mit Standort` (SMS with location) | **on** | on / off | Send the alarm SMS and the map link. |
| `Puls in Notfall-SMS` (Heart rate in emergency SMS) | **off** | on / off | Adds the last measured heart rate (and the maximum) to the alarm SMS, in each contact's SMS language. Often inaccurate during strong shaking, so it is marked as such. |
| `Anrufen` (Call) | **on** | on / off | Call the contacts. If off, everyone gets the SMS immediately. |
| `Klingeldauer` (Ring time) | **20 s** | 10 – 60 s, step 5 | Counted **from dialling**. After this time the app hangs up and calls the next contact. Keep it shorter than your contacts' voicemail delay. Only shown when *Call* is on. |
| `Warten auf SMS` (Wait for SMS) | **10 s** | 0 – 30 s, step 5 | Before each call, wait until the SMS is **delivered** — at most this long. 0 = call immediately. Only shown in *Until someone answers* mode with SMS and calls on. |
| `Alarmton, wenn niemand erreicht` (Alarm tone if nobody is reached) | **on** | on / off | If no alarm SMS could be sent **and** nobody answered, the watch plays a loud tone (alarm volume set to maximum) and vibrates every 1.5 s until *“Mir geht's gut”* is pressed — so that someone nearby can help. Works without a sound file, so also before the first PIN entry. |

### Detection — `Erkennung`

> Only change these if you get false alarms or if seizures are missed. Use [Calibration](#calibration) as a guide.

| Setting | Default | Range / step | Explanation |
|---|---|---|---|
| `Stärke ab` (Strength from) | **10** | 1 – 60, step 1 | Minimum **average** movement strength over 5 seconds. **Raise** it if everyday activities trigger false alarms; **lower** it if real seizures are not detected. |
| `Rhythmus ab` (Rhythm from) | **2.0 Hz** | 0.5 Hz – (max − 0.5), step 0.5 | Slowest back-and-forth movement that counts. Walking (~0.8 Hz) stays below it. |
| `Rhythmus bis` (Rhythm up to) | **8.0 Hz** | (min + 0.5) – 15 Hz, step 0.5 | Fastest movement that counts. Filters out vibrations and very fast tremor. |
| `Zuck-Erkennung` (Jerk detection) | **on** | on / off | Second rule for weak, hard single jolts (see [The decision, once per second](#the-decision-once-per-second)). |
| `Zucken: Stärke ab` (Jerks: strength from) | **4.0** | 1 – 30, step 0.5 | Minimum average strength for the jerk rule. |
| `Zucken: Rhythmus ab / bis` (Jerks: rhythm) | **1.0 – 3.0 Hz** | 0.5 – 12 Hz, step 0.5 | Rhythm range of the jerk rule. Real jerking slows down to about 1 Hz. |
| `Zucken: Spitzigkeit ab` (Jerks: peakiness from) | **3.2** | 1.5 – 8, step 0.1 | How peaky the movement must be. Lower = more sensitive, but more everyday movements (clapping) trigger. |
| `Alarm nach` (Alarm after) | **5 s** | 3 – 60 s, step 1 | How many suspicious seconds **in a row** are needed for an alarm. Higher = fewer false alarms from short movements, but a later alarm. |
| `Schritte als Filter` (Steps as filter) | **on** | on / off | While the watch counts steps and the rhythm is slow (≤ 3.5 Hz), it is walking — no suspicion. See [Steps as a filter](#steps-as-a-filter). |
| `Aus Beispielen lernen` (Learn from examples) | **on** | on / off | Compare a suspicion with named examples before raising the alarm. See [Activities & learning](#activities--learning). |
| `Beispiele mindestens` (Minimum examples) | **3** | 1 – 10 | An activity only counts once it has this many examples. |
| `Unregelmäßig ab` (Irregular from) | **0.42** | 0.20 – 1.00, step 0.02 | Movement this irregular is never held back by learning (re-enacted seizures 0.43–1.04). |
| `Immer Alarm nach` (Always alarm after) | **30 s** | 10 – 120 s, step 5 | If the suspicion lasts this long, there is always an alarm, whatever it resembles. |
| `Puls bestätigt Anfall` (Heart rate confirms seizure) | **on** | on / off | If the heart rate is clearly raised, learning does not hold the alarm back. See [Heart rate](#heart-rate). |
| `Schritt-Filter auch nachts` (Step filter also at night) | **on** (hyperkinetic: **off**) | on / off | Per detector. Off = between *Nacht von* and *Nacht bis* the steps filter does not apply (thrashing in bed can count as steps). |
| `Nacht von` / `Nacht bis` (Night from / until) | **22:00 / 7:00** | full hours | Night time for the setting above. |
| `Stille danach prüfen` (Check stillness afterwards) | **on** | on / off | See [Rhythm slowing, onset and stillness afterwards](#rhythm-slowing-onset-and-stillness-afterwards). |
| `Stille` (Stillness) | **20 s** | 10 – 60 s, step 5 | How long the arm must lie still after a held-back suspicion. |
| `Ansprech-Test „Alles ok?“` (Responsiveness test) | **on** | on / off | See [Responsiveness test](#responsiveness-test--alles-ok). |
| `Zeit zum Antippen` (Time to tap) | **15 s** | 5 – 60 s, step 5 | Time to tap *“Alles ok”* before the countdown starts. |

These values are the **Allgemein** (general) detector, which always runs. Focal motor and hyperkinetic have their own values under `Meine Anfallsarten` — see [One detector per seizure type](#one-detector-per-seizure-type).

### Heart rate — `Puls`

| Setting | Default | Range | Explanation |
|---|---|---|---|
| `Ruhepuls messen alle` (Measure resting rate every) | **10 min** | 0 (off) – 60 min, step 5 | Short measurement (~40 s) while the watch is still – resting heart rate at little battery cost. |
| `Bestätigt ab` (Confirms from) | **+20 %** | 10 – 50 %, step 5 | *Puls bestätigt Anfall*: raised from this much above rest or above 100 bpm (study definition of ictal tachycardia). |
| `Erkennung ohne Puls testen` (Test detection without pulse) | off | 1 h | For re-enacting: heart rate is ignored for one hour. |
| `Puls dauerhaft messen` (Measure continuously) | **off** | on / off | Only needed for the heart-rate alarm. Costs extra battery (not measured yet). |
| `Puls-Alarm ab` (Heart-rate alarm from) | **+30 bpm** | 10 – 60, step 5 | Heart-rate alarm: this much above the resting rate. |
| `Puls-Alarm nach` (Heart-rate alarm after) | **20 s** | 10 – 120 s, step 5 | Only with *focal with impaired awareness*: how long the raised heart rate must last with hardly any movement. |
| `Ohne Schritte seit` (No steps for) | **5 min** | 1 – 15 min | No heart-rate alarm if steps were counted within this time (exercise). |
| `Messwerte aufheben` (Keep readings) | **48 h** | 6 – 168 h, step 6 | How long the per-second recording is kept on the watch. |

**Fall, then seizure** (in `Sturzerkennung`): `Nach Aufprall empfindlicher` (**on**) — for `für` (**60 s**, 10 – 300 s) after an impact above the fall threshold, the seizure strength limit is lowered to `Grenze danach` (**60 %**, 30 – 100 %), because jerking with a trapped arm is often weaker; learning is switched off in that window. If a fall alarm is already running and rhythmic jerking lasts 3 s, the history notes *“possible seizure”*.

**Call rounds** (in `Alarm`): `Anrufrunden` (**1**, 1 – 5) — if nobody answers, the contact list is called again this many times (SMS only in the first round).
| `Empfehlung wiederherstellen` (Restore recommendation) | – | button | Resets detection values and the countdown to the defaults. **Contacts are kept.** |

### Fall detection — `Sturzerkennung`

| Setting | Default | Range | Explanation |
|---|---|---|---|
| `Sturzerkennung` | **on** | on / off | Enables fall detection (uses an additional sensor at 50 samples/s). |
| `Empfindlichkeit` (Sensitivity) | **Mittel** (medium) | Niedrig · Mittel · Hoch | Where the impact threshold lies between everyday knocks and a fall — see [Fall detection](#fall-detection). |
| `Ruhe danach` (Stillness afterwards) | **5 s** | 5 – 30 s, step 5 | How long the arm must lie still after the impact. Shorter = faster alarm, longer = fewer false alarms (e.g. after dropping onto the sofa on purpose). |
| `Kalibrieren` | – | watch only | Clapping · hitting the table · fall, several runs each; result: everyday value, fall value and the resulting threshold. Shown read-only on the phone. |

### Calibration — `Kalibrierung`

| Setting | Default | Range | Explanation |
|---|---|---|---|
| `Durchläufe` (Runs) | **3** | 1 – 5 | How often every calibration step is repeated. Each run is measured on its own; the result shows each run and mean ± spread. |
| `Dauer je Durchlauf` (Duration per run) | **10 s** | 5 – 180 s (step 5 up to 30 s, then 15) | Recording time of one run. Long runs (60–180 s) are meant for re-enacting a whole seizure, e.g. from a video. |
| `Pause dazwischen` (Pause in between) | **8 s** | 3 – 30 s | Time between two runs — e.g. to get up again after a fall onto the bed. The last 3 seconds tick. |
| `Anfall kalibrieren` / `Sturz kalibrieren` | – | watch or phone | Start the seizure or fall calibration. On the phone, the calibration runs on the watch and is controlled and shown on the phone. |

> [!NOTE]
> **Sounds:** the watch has no ringtone picker for apps, and it cannot play sounds stored on the phone. EpiEye therefore offers its own set: four tones generated by the watch itself (work always, even before the first PIN entry) and the watch's own alarm sound. Sounds play at the watch's **alarm volume** — if that is 0, the settings show a warning. Choosing a sound on the phone plays a preview on the watch.

### Medication — `Medikamente`

| Setting | Default | Range | Explanation |
|---|---|---|---|
| `Verpasst → SMS` (Missed → SMS) | **off** | on / off | When a dose counts as **missed**, the **first** emergency contact gets an SMS: *“EpiEye: Alex hat die Einnahme von … (geplant 08:00) nicht bestätigt. Bitte kurz nachfragen.”* Sent via the phone if reachable, otherwise from the watch. |
| `Ton` (Sound) | **Glocke** (bell) | Aus · Piepton · Doppelton · Glocke · Sirene · Weckton (Uhr) | Played with every reminder, in addition to the vibration. |
| `Liste in Notfall-SMS` (List in emergency SMS) | **on** | on / off | Send all medications as an extra SMS with every alarm. |
| `Später` (Later) | **10 min** | 5 – 60 min, step 5 | After *“Später”*, remind again this many minutes later. |
| `Nachhaken nach` (Follow up after) | **30 min** | 10 – 120 min, step 10 | No reaction to a reminder: remind again after this time. |
| `Nachhaken` (Follow-ups) | **2×** | 0 – 5 | How often to follow up; after that the dose is recorded as **missed**. |

### Battery saving — `Energiesparen`

| Setting | Default | Range | Explanation |
|---|---|---|---|
| `Diagnose: Uhr ständig wach halten` (Diagnostics: keep watch awake) | **off** | on / off | At the bottom of the page, for troubleshooting only. **Off = “Schlafen + Wecken” (sleep + wake), the default since the battery test (EpiEye ≈ 0.5 % per hour, the watch lasts about 2 days):** the processor may sleep. **On:** the processor is kept awake permanently (wake lock) — EpiEye then uses ~3 % battery per hour; the switch turns orange and the settings overview shows *“⚠ ständig wach”*. In both modes (and in calibration) EpiEye measures with the real accelerometer **and gyroscope**, whose hardware buffer keeps ~10,000 readings while the processor sleeps (the computed *linear acceleration* sensor has no buffer — its readings would be lost). Gravity is tracked by rotating it with the gyroscope and slowly correcting it with the accelerometer, so arm swing while walking or turning while dancing is not mistaken for shaking. Wake-up sensors (watch orientation, wrist tilt) and a timer wake the watch; the buffer is then evaluated second by second **by its timestamps**, as if the watch had been awake. If there is movement, the watch stays awake until it is calm again (30 s). During suspicion, alarm and calibration it always stays awake. |
| `Pause, wenn nicht getragen` (Pause when not worn) | **on** | on / off | Uses the watch's off-body sensor (`TYPE_LOW_LATENCY_OFFBODY_DETECT`). Taken off for **5 s** → monitoring pauses: no motion measuring, no heart rate (the green LEDs go off), no wake-up timer. Put back on → continues by itself. Never pauses during a suspicion, the responsiveness test or an alarm. History: *“⏸ Überwachung pausiert: Uhr nicht getragen”* / *“▶ Überwachung fortgesetzt …”*; the watch shows ⏸ instead of OK. |
| `Pause beim Laden` (Pause while charging) | **on** | on / off | On the charger (plugged in, also when full) → pauses immediately. |

**Watch lying flat on the table:** the off-body sensor works optically and reports *worn* when the watch lies flat on its back (the table reflects its light). EpiEye therefore double-checks with the **heart-rate sensor** (skin contact):
- *“Worn”* reported during a pause → the heart-rate sensor runs for up to **20 s**; only a valid pulse resumes monitoring (the phone's status shows *“⏸ Pausiert: …”* instead of *“● läuft”* while paused) (*“Hautkontakt: Puls 72 bpm …”*), otherwise it stays paused as *“Uhr nicht getragen (kein Puls)”*. While paused like this, picking up or turning the watch (wake-up sensors orientation / wrist tilt) starts a new check.
- During monitoring: if the watch lies **completely still for 120 s** (average strength < 0.5), the pulse is checked (at most every 10 min). No pulse **twice in a row** (second check after another 30 s still) → pause. One missed reading (loose strap, sweat) never pauses on its own. |
| `Erinnern nach` (Remind after) | **30 min** | never, 15 – 120 min, step 15 | Taken off (not on the charger) this long → notification **on the phone** *“⌚ Uhr wieder anlegen?”* (nobody would see it on a watch lying on the table). It disappears by itself when the watch is worn again. |
| `Zeit-Wecker alle` (Timer wake-up every) | **20 s** | 10 – 60 s | Only with *Schlafen + Wecken*: the latest time after which the watch is woken — the most an alarm can be delayed if no other wake-up sensor fires. |
| `Messwerte abholen alle` (Collect readings every) | **5 s** | 1 – 10 s | The sensor collects readings in a batch for this long before handing them over (fewer wake-ups = less battery). During suspicion and alarm the readings are collected **every second**. |
| `Handy-Erreichbarkeit prüfen alle` (Check phone reachability every) | **5 min** | 1 – 15 min | How often the watch checks whether the phone or its own mobile network is reachable (each check goes through Google Play services). |
| `Messrate Sturzerkennung` (Fall detection sampling rate) | **50 / s** | 25 or 50 / s | 25 saves battery; switch only after a successful fall test. Seizure detection always samples 25 times per second. |

> [!TIP]
> Keep the watch's own **power saving mode off** and **Bluetooth to the phone on**. Power saving restricts background apps, sensors and network — EpiEye warns in the main menu and in the history when it is on. Without Bluetooth the watch connects to the phone over Wi-Fi / mobile data through the cloud, which drains the battery much faster and makes the phone-first emergency call slower.

### Display — `Anzeige`

| Setting | Default | Options | Explanation |
|---|---|---|---|
| `Sprache` (Language) | **Like system** (English if the system language is not supported) | Like system · Türkçe · Deutsch · English · Español · Italiano · Français · Slovenčina · العربية | Language of the watch **and** the phone app (synced). On the watch: *Settings → Language* (tap to cycle). On the phone: *Settings → Display → Language*. |
| `Schriftgröße` (Font size) | **Klein** (small) | Klein (small) · Normal · Groß (large) · Sehr groß (very large) | Scales all text in the **phone app** (× 0.85 / 1 / 1.15 / 1.3) on top of the phone's own font size. *Normal* = exactly as set on the phone. Stored on the phone only — the watch is not affected. *Settings → Anzeige*. |

---

## Permissions

| Permission | Watch | Phone | Why |
|---|:-:|:-:|---|
| `SEND_SMS` | ✓ | ✓ | Send alarm and all-clear SMS. |
| `CALL_PHONE` | ✓ | ✓ | Call contacts. |
| `READ_PHONE_STATE` | ✓ | ✓ | Know when a call starts and ends. |
| `READ_CALL_LOG` | ✓ | ✓ | Find out whether a call was answered (call duration). |
| `ANSWER_PHONE_CALLS` | ✓ | ✓ | Hang up after the ring time. |
| `REQUEST_COMPANION_PROFILE_WATCH`, `MANAGE_ONGOING_CALLS` | – | ✓ | Optional call detection: pair as the watch's companion app to see when a contact answers. |
| `BLUETOOTH_CONNECT` (“Nearby devices”) | – | ✓ | Find the already paired watch among the phone's Bluetooth devices, so the call-detection dialog shows only your watch instead of a list of addresses. |
| `ACCESS_FINE_LOCATION` / `COARSE` | ✓ | | Location for the SMS. |
| `READ_CONTACTS` | ✓ | | Pick emergency contacts from the watch's contacts. (The phone uses Android's contact picker, which needs no permission.) |
| `HIGH_SAMPLING_RATE_SENSORS` | ✓ | | Sensor at 25 Hz. |
| `BODY_SENSORS` / `health.READ_HEART_RATE` | ✓ | | Heart rate during suspicion/alarm (Android 16+ uses the new health permission). |
| `USE_EXACT_ALARM` | ✓ | | Medication reminders and the 15-minute watchdog on time, also in deep sleep. |
| `FOREGROUND_SERVICE` (+ `_HEALTH`) | ✓ | | Monitoring in the background. |
| `FOREGROUND_SERVICE` (special use) | | ✓ | Running an emergency call on the phone. |
| `WAKE_LOCK` | ✓ | | Keep analysing with the screen off. |
| `VIBRATE` | ✓ | | Alarm vibration. |
| `POST_NOTIFICATIONS` | ✓ | ✓ | Monitoring and alarm notifications. |
| `USE_FULL_SCREEN_INTENT` | ✓ | | Open the screen on suspicion and alarm. |
| `RECEIVE_BOOT_COMPLETED` | ✓ | | Restart monitoring after a reboot. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | | ✓ | Keep the phone app reachable in the background. |
| `INTERNET` | | ✓ | Only for the update check against GitHub (can be switched off). |
| `REQUEST_INSTALL_PACKAGES` | | ✓ | Install a downloaded update of the phone app — Android still asks for confirmation every time. |

Without permission the app does nothing that needs it — it asks first.

---

## Building and installing

**Requirements:** Android Studio, AGP 9.4.1, Gradle 9.8.0, compileSdk / targetSdk 37, minSdk 30, Kotlin + Jetpack Compose.

The project has two modules. Both use the **same `applicationId`** `io.github.turgayturk.epieye`, which the Wearable Data Layer requires so that watch and phone can find each other. The Kotlin package / `namespace` is still `com.example.epiwatch`, and the internal message paths and capabilities still use `epiwatch` — the project was called *EpiWatch* during development and was renamed to **EpiEye** in November 2026 before its first release (the name EpiWatch belongs to an unrelated company). These internal names are never shown to users. Builds from before the rename (app IDs `com.example.epiwatch` or `io.github.turgayturk.epiwatch`) are separate apps: uninstall them — their settings, contacts, history and learned examples are not carried over.

| Module | Run configuration | Target |
|---|---|---|
| `app` | **app** | Watch |
| `mobile` | **mobile** | Phone |

### Installing on the watch (ADB over Wi-Fi)

1. On the watch: *Settings → Developer options → Wireless debugging* → on. Note the IP address and **port**.
2. **Turn Bluetooth off on the phone** for the installation — while Bluetooth is connected the watch routes its traffic over the phone and its Wi-Fi drops.
3. In a terminal: `adb connect <watch-ip>:<port>` (the port changes every time wireless debugging is switched on).
4. In Android Studio choose run configuration **app**, select the watch, press ▶.
5. Turn Bluetooth back on.

If you see *“actively refused”* or *“Unavailable on device”*: run `adb disconnect`, then connect again with the **current** IP and port. *“missing uses-feature watch”* means the phone module was started on the watch, so check the run configuration.

### Installing on the phone

Connect the phone (USB or wireless debugging), choose run configuration **mobile**, press ▶.

---

## Testing checklist

| Test | Expected result |
|---|---|
| Shake the arm strongly for > 5 s | Suspicion → alarm → countdown; cancelling with *Mir geht's gut* sends nothing. |
| Let the countdown run out (phone nearby) | Phone sends SMS + calls; the watch shows every step. |
| Same with phone Bluetooth off | Watch reports *“Handy nicht erreichbar – Uhr übernimmt”* and sends itself. |
| *Until someone answers*: contact 1 doesn't answer, contact 2 answers | Contact 1: SMS + call, hung up after ring time. Contact 2: SMS + call, then stop. Contact 3: nothing. |
| *Mir geht's gut* after the emergency call | Calls stop; all-clear only to contacts who got the alarm SMS. |
| Screen off, app closed, then shake | Screen opens automatically on suspicion. |
| Reboot the watch, **don't** enter the PIN, then shake | Monitoring already runs before the PIN (Direct Boot): alarm and vibration; the watch sends SMS / calls itself over its eSIM. Enter the PIN to cancel. |
| Reboot the watch, enter the PIN | Monitoring keeps running; phone connection and location are available again. |
| Several hours of monitoring | Note battery consumption. |
| Switch the language on the watch | The watch changes immediately; the phone follows after the next sync. Arabic → right-to-left on both. |
| Contact with a different SMS language, then trigger an alarm | That contact gets alarm SMS, map link, medication list and all-clear in its own language; the others in theirs. |

---

## Project structure

### Watch — `app/src/main/java/com/example/epiwatch/presentation/`

| File | Role |
|---|---|
| `MainActivity.kt` | All watch screens (menu, monitoring, alarm, calibration, medication, history, settings). |
| `UeberwachungsDienst.kt` | Foreground service: sensor, 5-second window, suspicion/alarm logic, countdown, notifications. |
| `Analyse.kt` | Shared analysis: main axis, variance, rhythm (Hz). Used by calibration and monitoring. |
| `Sturz.kt` | Fall detection: impact, settle, stillness + position change. |
| `KalibBild.kt` | Animated pictures for the calibration steps (drawn with Compose Canvas). |
| `Puls.kt` | Heart rate during suspicion / alarm, short resting-rate measurements, optionally continuous: resting heart rate, raised-pulse check, test without pulse, heart-rate alarm. |
| `Medikamente.kt` | Medication model, reminders (exact alarms), taken / later / missed. |
| `Klang.kt` | Sounds for reminders and the alarm countdown (generated tones + the watch's alarm sound). |
| `Speicher.kt` | Device-protected storage, so data is readable before the first PIN entry (Direct Boot). |
| `Absturz.kt` | Records crashes and writes them to the history on the next start. |
| `Notruf.kt` | Emergency sequence: location, phone-first with fallback, SMS (sent/delivered), calls, ring timeout, call-log check, all-clear. |
| `Einstellungen.kt` | All settings with defaults, persistent storage, sync to the phone. |
| `Anfallsarten.kt` | *My seizure types*: catalogue (name, description, hint), recommended settings, `ErkennerWerte` and the default values of each detector. Same IDs as on the phone. |
| `Protokoll.kt` | Permanent timestamped log with type, group and measurements. |
| `VerlaufModell.kt` | Builds grouped, filtered history rows from the log. |
| `Waechter.kt` | Shared live state (state, strength, rhythm, countdown). |
| `HandyEmpfaenger.kt` | Receives messages and settings from the phone. |
| `Sync.kt` | Sends settings and the latest 200 log entries to the phone. |
| `NeustartEmpfaenger.kt` | Restarts monitoring after reboot / update. |
| `Pfade.kt` | Data Layer paths (identical in both apps) and the language-independent status codes (`Code`). |
| `I18n.kt` | Supported languages, current app language, `T()` / `TIn()` / `N()`. |
| `UeEn.kt` … `UeAr.kt` | Translations — **generated** by `tools/i18n/i18n.py`, do not edit by hand. |

### Phone — `mobile/src/main/java/com/example/epiwatch/mobile/`

| File | Role |
|---|---|
| `MainActivity.kt` | The five tabs: status, medication, settings, history, phone log. |
| `Medikament.kt` | Medication model (same as on the watch); the phone only edits the list. |
| `MedHandy.kt` | Mirrors the watch's medication reminder on the phone, sends *Genommen* / *Später* back. |
| `Schrift.kt` | Font size setting of the phone app. |
| `NotrufAblauf.kt` | The phone's emergency sequence (SMS per contact, delivery wait, calls, ring timeout, call log, all-clear) and the phone's own log. |
| `NotrufDienst.kt` | Foreground service while an emergency call runs. |
| `UhrEmpfaenger.kt` | Receives the emergency job and messages from the watch. |
| `UhrDaten.kt` | Settings model, history model, grouping/filtering, export as text. |
| `Anfallsarten.kt` | *My seizure types*: same catalogue as on the watch, selection by name or description (settings and first start). |
| `Pfade.kt` | Data Layer paths and status codes. |
| `I18n.kt` | Same as on the watch; the language (set on the watch) is remembered on the phone for background work. |
| `UeEn.kt` … `UeAr.kt` | Translations (generated). |

### Watch ↔ phone communication

| Channel | Path | Direction | Content |
|---|---|---|---|
| Message | `/epiwatch/notruf` | watch → phone | Emergency job |
| Message | `/epiwatch/ok`, `/status` | phone → watch | Confirmation, live status of each step as `CODE|text` |
| Message | `/epiwatch/entwarnung` | watch → phone | All clear |
| Message | `/epiwatch/ueberwachung`, `/sync` | phone → watch | Start/stop monitoring, request a sync |
| Data item | `/epiwatch/einstellungen` | watch → phone | Settings |
| Data item | `/epiwatch/einstellungen_vom_handy` | phone → watch | Settings changed on the phone |
| Data item | `/epiwatch/protokoll` | watch → phone | Latest 200 history entries |
| Capability | `epiwatch_handy` | – | Lets the watch find the phone app |

---

## Roadmap

Details and status are tracked in the GitHub issues.

- **Calibrate from the phone**: the phone as remote control and big screen for the calibration (the watch keeps measuring).
- **Fall followed by a seizure**: built in v55 (seizure detection runs in parallel, lower limit after an impact – see *Fall, then seizure*). Still open: setting the default values from a recorded re-enactment of a fall followed by a seizure.
- **Native-speaker review** of the translations (especially the alarm SMS in TR, AR, SK).
- Several call rounds if nobody answers, **heart rate as an additional detection signal** (it is already recorded), more calibration steps (running, stairs, cycling), deriving thresholds automatically from the stored calibration results, a third alert path over Wi-Fi / internet.

---

## Screenshots — how to capture

The images above are expected in `docs/screenshots/`. To capture them:

- **Android Studio:** *Running Devices* window → select the device → camera icon. Save the file under the name listed below.
- **Command line:** `adb -s <device> exec-out screencap -p > docs/screenshots/<name>.png`

| File | Screen |
|---|---|
| `watch-menu.png` | Watch main menu |
| `watch-monitoring.png` | Watch with monitoring running |
| `watch-alarm.png` | Watch alarm countdown (shake the arm to trigger, then cancel) |
| `watch-history.png` | Watch history with an expanded alarm card |
| `watch-settings.png` | Watch settings overview |
| `phone-status.png` | Phone status tab |
| `phone-settings.png` | Phone settings tab (alarm section) |
| `phone-contacts.png` | Phone contact list |
| `phone-history.png` | Phone history with an expanded card and chart |
| `phone-log.png` | Phone emergency log tab |

> [!CAUTION]
> Hide or blur real phone numbers of your contacts before sharing screenshots.

---

## Credits and third-party software

**No source code from other projects has been copied into EpiEye.** All app code was written for this project. EpiEye builds on the following open-source and platform components:

| Component | Used for | Source | License |
|---|---|---|---|
| Kotlin | Programming language | [github.com/JetBrains/kotlin](https://github.com/JetBrains/kotlin) | Apache 2.0 |
| AndroidX — Jetpack Compose, Activity, Core | UI (phone and watch), app framework | [github.com/androidx/androidx](https://github.com/androidx/androidx) | Apache 2.0 |
| AndroidX — Wear Compose (`androidx.wear.compose`) | Watch UI components | [github.com/androidx/androidx](https://github.com/androidx/androidx) | Apache 2.0 |
| Google Play services — Wearable | Watch ↔ phone communication (Data Layer) | [developers.google.com/android/guides/overview](https://developers.google.com/android/guides/overview) | Google APIs Terms of Service (not open source) |
| Google Play services — Location | Fused location for the SMS | [developers.google.com/android/guides/overview](https://developers.google.com/android/guides/overview) | Google APIs Terms of Service (not open source) |
| Mermaid | Diagrams in this README (rendered by GitHub / Android Studio, not part of the app) | [github.com/mermaid-js/mermaid](https://github.com/mermaid-js/mermaid) | MIT |

### Related projects and inspiration

| Project | Relation |
|---|---|
| **OpenSeizureDetector** — [github.com/OpenSeizureDetector/Android_Pebble_SD](https://github.com/OpenSeizureDetector/Android_Pebble_SD) | Open-source seizure detector that also analyses wrist acceleration in a frequency band. It was evaluated as a starting point; the decision was to write EpiEye from scratch instead. **No code was taken from it.** The general idea — detecting rhythmic movement from a wrist accelerometer — is shared. (GPL) |
| **EpiMonitor** | Commercial seizure-alert app for smartwatches, compared before starting EpiEye. Closed source; nothing was used from it. |

If code from another project is ever added, it will be listed here with a link to its repository and its license.

### App icon

The EpiEye icon — an eye with an ECG R-wave across the purple iris (purple is the colour of epilepsy awareness) and the name *EpiEye* — was designed by the project author. The watch uses a round version with the name curved along the edge, the phone a square version with the name below the eye. A simplified flat vector version (also used for the monochrome “themed icon” on Android 13+) is in [`docs/logo.svg`](docs/logo.svg), generated by `tools/icon/icon.py`.

### License

EpiEye is free software, licensed under the **GNU General Public License v3.0** — see [`LICENSE`](LICENSE). You may use, study, change and share it; if you distribute a changed version, it must be under the same license with its source code. Copyright © 2026 Turgay Türk.

**Additional permission under GNU GPL version 3 section 7:** If you modify this program, or any covered work, by linking or combining it with the Google Play services libraries (`com.google.android.gms`, for example `play-services-wearable` and `play-services-location`), or a modified version of those libraries, containing parts covered by the terms of their own licenses, the licensors of this program grant you additional permission to convey the resulting work. Corresponding Source for a non-source form of such a combination shall not include the source code for the parts of those libraries used.

The author may also offer EpiEye under other license terms (dual licensing), for example to a company that wants to build on it under its own medical-device certification. To keep that possible, **contributions** (pull requests) can only be accepted if the contributor agrees in writing that the author may license their contribution under GPLv3 and under other terms.

### Installation (watch first, phone optional)

EpiEye runs on the **watch**; the phone app is an optional companion (settings, history, emergency call via the phone's better reception). Without Google Play, an app cannot install itself onto the other device — the watch APK has to be **sideloaded** over *wireless debugging* (from a PC with `adb connect` / `adb install`, or from the phone with a Wear OS installer app such as Wear Installer 2 or GeminiMan).

- **Both APKs must come from the same GitHub release.** Watch and phone only talk to each other when both have the same app ID **and the same signing key**.
- **Watch only:** fully usable — everything can be set on the watch, and alarms go out over the watch's own eSIM. If a phone is connected but has no EpiEye, the main menu shows *“Handy-App fehlt (optional)”* (Phone app missing) with *“Am Handy öffnen”* (Open on phone), which opens the GitHub release page in the phone's browser.
- **Phone only:** if a watch is connected but EpiEye is not installed on it, the phone shows *“Uhr-App fehlt”* (Watch app missing) instead of the status page, with step-by-step instructions, a button to open the GitHub release and *“Erneut prüfen”* (Check again).

**Version:** the watch shows it under the name in the main menu, together with the time this build was installed (e.g. *v0.9.2 (3) · 28.11. 14:05*), the phone on the status page for both devices (*Version: Handy … · Uhr …*) and warns if they differ. Both devices also show it under *Über EpiEye*. When you share or copy the history from the phone, the first lines contain the app versions and device models of phone and watch — please include them in bug reports.

### Updates

EpiEye is not in Google Play, so updates come from the GitHub releases:

- **Phone:** the app asks GitHub at most **once a day** for the latest release (`api.github.com/repos/TurgayTurk/epieye/releases/latest`). No personal data is sent — GitHub only sees the IP address, like any download. If there is a newer version, the status page shows *“Neue Version … verfügbar”* with **`Aktualisieren`** (Update): the app downloads `epieye-phone.apk` and hands it to Android's installer, which asks for confirmation. The first time, Android asks you to allow EpiEye to *install unknown apps*. Settings, contacts and history are kept (same app ID, same key). Under *Einstellungen → Über EpiEye*: switch *“Nach Updates suchen”* (Check for updates, default on) and *“Jetzt nach Updates suchen”* (Check now), which always reports the result — up to date, new version, or why the check failed.
- **Watch:** Wear OS does not let apps install updates outside Google Play. If the watch app is older than the latest release, the phone's status page shows *“Uhr aktualisieren – so geht's”* (Update the watch – how to) with the download link and the `adb` commands to copy — the same way as the first installation, `adb install -r epieye-watch.apk` keeps all data.
- **Without the phone app:** watch the GitHub repository (*Watch → Custom → Releases*) or use [Obtainium](https://github.com/ImranR98/Obtainium) with the repository URL.

**For releases:** the assets must always be named `epieye-watch.apk` and `epieye-phone.apk`, both modules get the same `versionName` and `versionCode` + 1, and the release must not be marked as pre-release (otherwise `releases/latest` ignores it).

Detection uses Wear OS *capabilities*: `epiwatch_uhr` (watch, `app/src/main/res/values/wear.xml`) and `epiwatch_handy` (phone, `mobile/src/main/res/values/wear.xml`).

### Distribution and regulatory status

EpiEye is a **private, non-commercial project**. It is published only as source code and as APK files on GitHub — **not** in Google Play or any other store, and without fees, ads or donations. It is **not a medical device** under the EU Medical Device Regulation (MDR 2017/745): it has no CE marking, no clinical evaluation and no quality-management system. A seizure-detection and alarm function would normally be a medical device (at least class IIa), which requires certification before it may be placed on the market — so EpiEye must not be sold or offered commercially in this form. See the [Medical and safety disclaimer](#medical-and-safety-disclaimer).
