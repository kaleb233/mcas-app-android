# CLAUDE.md – Gedächtnis für Claude Code Sessions (App)

## Projekt

Native Android-App zum MCAS Tracker Server (`kaleb233/mcas-backend`, Phase 3 der dortigen Roadmap). Drei Modi:
**Client** (nur API), **Standalone** (eigene SQLite), **Standalone + Sync**; Wahl bei der Einrichtung, Wechsel in beide
Richtungen. Reihenfolge: 3b Gerüst + Gestaltung (dieses Repo) → 3c Client-Modus → 3d Standalone → 3e Sync → 3f Einfacher
erfassen → 3g ff.
Plan, Entscheidungen und Spezifikation des nächsten Schritts stehen im Server-Repo: `docs/roadmap.md` (Phase 3),
ADR 0016 (mobiler Client), 0017 (Geräte koppeln), 0018 (Writes für Clients), 0019 (Gestaltung), 0020 (Versionen),
0021 (Standalone-Kern), 0022 (Abgleich), 0023 (Dauermedikation), 0024 (Alles wie immer), 0025 (Versuche),
0026 (Analyse im Kern).
**Öffentlich**, Lizenz AGPL-3.0-only.

## Arbeitsweise

- Ablauf je Teilphase: planen → Nutzer gibt frei → umsetzen mit Tests → ein PR → Nutzer merged. Gearbeitet wird nur in
  `mcas-backend` und `mcas-app-android`; keine weiteren Repos einbinden.
- Gespräch, Doku und Oberfläche auf Deutsch, Code und Commits auf Englisch (conventional commits). Direkte
  Empfehlungen; Abweichungen vom freigegebenen Plan offen in PR und Doku nennen.
- **Gestaltung zuerst:** neue Ansichten erst nach Freigabe der Screenshots (ADR 0019). Vor jedem PR jedes Bild der
  Matrix ansehen (Kontaktbögen), der PR zeigt die Kontaktbögen.
- Öffentliches Repo: keine echten Gesundheitsdaten, Schlüssel, Tokens oder Passwörter – auch nicht in Tests,
  Screenshots oder Beispieldaten (`preview/Samples.kt` ist erfunden). Signierschlüssel nur als CI-Secrets.

## Tech-Stack

- AGP 9.5 (eingebautes Kotlin, kein `kotlin-android`-Plugin), Kotlin 2.4.21, Gradle 9.9.3 (wie das Backend – Pflicht
  für den Composite Build), JDK 21 zum Bauen, Bytecode Java 17.
- Compose-BOM 2026.11 (verlangt **compileSdk 37.2**: `compileSdk = 37; compileSdkMinor = 2`), Material 3,
  minSdk 29, **targetSdk 36** (höchste Robolectric-Stufe; Lint-Check `OldTargetApi` deshalb aus).
- Module: `:app` (Ansichten, ViewModels, Daten, Tests), `:designsystem` (Theme, Farben, Schrift, Icons, Komponenten,
  Katalog), `:client` (reines Kotlin/JVM: API-Client, Fehlerklassen, Live-Verbindung; Ktor 3.6 mit OkHttp 5) und
  `:local` (reines Kotlin/JVM: eigene Datenbank über die Treiber-Schnittstelle von `androidx.sqlite`, `LocalApi`,
  Backup-Regeln, `SyncEngine`). `core` (DTOs, Endpunkte, Protokoll, Regeln, IDs, Merge; seit 3d-2 auch Speicher,
  Services, `Operations` und die SQL-Migrationen, seit 3e-1 die Regeln des Abgleichs) kommt aus dem Submodul `backend/`
  per Composite Build (`implementation(libs.mcas.core)`, Build-Name fest `backend`); lokal gegen den Arbeitsstand:
  `-Pmcas.backendDir=../mcas-backend`.
- Daten: Kopplung als AES-GCM-Block mit Android-Keystore in `noBackupFilesDir`, Einstellungen in DataStore,
  Navigation Compose (typsichere Routen), DI von Hand (`AppGraph`), ViewModels mit `SavedStateHandle`.
- Build-Typen: `debug` (`.debug`), `preview` (`.preview`, Vorschau-Schlüssel oder Debug-Schlüssel), `release` (R8,
  Release-Schlüssel). Schlüssel über `MCAS_KEYSTORE_FILE`/`_PASSWORD`, `MCAS_KEY_ALIAS`/`_PASSWORD` (nur CI).

## Struktur

Alles im Einzelnen: `docs/structure.md`.

```
client/           reines JVM: API-Client (Ktor/OkHttp), Fehlerklassen, Kopplung, Live-Verbindung
local/            reines JVM: eigene Datenbank (LocalStore, LocalApi), Backup-Regeln, Abgleich (SyncEngine), JoinPreview
app/…/mcas/       McasApplication, AppGraph (DI von Hand), MainActivity
├── data/         Session (alle Wechsel des Modus), Connection, ServerLink, Writes; reminder/ (Fragen am Abend), reaction/ (ein Tipp), backup/
├── ui/           McasApp (Navigation), je Bereich ein Paket mit ViewModel, Entwurf und Texten
└── ui/screens/   die Ansichten, zustandslos
designsystem/     Theme, Farben, Schrift, Icons, Komponenten, Diagramme
backend/          Git-Submodul kaleb233/mcas-backend (core)
app/src/test/     preview/Samples (erfundene Daten), ScreenshotTest (Matrix, Bilder in screenshots/), AppFlowTest (die ganze App)
app/src/androidTest/   nur auf den CI-Emulatoren
```

## Regeln für alles

- **Sicherheit (ADR 0008, 0012–0015) gilt auch hier:** nie einen Verträglichkeitsstatus automatisch setzen, keine
  Diagnose und keine Dosis vorschlagen, ab Grad 3 oder bei Atemwegen/Kreislauf (`Rules.CRITICAL_ORGANS`) „mit
  Ärztin/Arzt besprechen“, Grad 4 mit Notruf 112. Wortwahl nie „positiv“, „negativ“, „normal“, „unauffällig“,
  „durch“ (englisch auch „caused by“, „due to“, „because of“) – `StringsTest` prüft Ressourcen **und** alle
  Kotlin-String-Literale in `:app` und `:designsystem`.
- Texte nur über `res/values/strings.xml` (Englisch, britisch) **und** `res/values-de/strings.xml`; gleiche Schlüssel
  und Platzhalter. Wortwahl aus `web/src/i18n/{de,en}.ts` übernehmen. Symptom-Seeds: `SYMPTOM_LABELS` muss jeden
  Schlüssel aus `SeedCatalog.symptoms` kennen (`LabelsTest`).
- Grenzen und erlaubte Werte aus `com.mcas.core.Rules` nehmen, nie eigene Konstanten.
- Protokoll-Konstanten nur aus `core` (`Protocol`, `McasJson`, `PairingLink`, `NightTime`), nie eigene.
- Gespeichert wird nur wiederholungsfest (ADR 0018): Client-ID und exaktes JSON vor dem Senden vermerken (`RowBook`, `sendRow`), nach unklarem
  Ausgang nur dasselbe noch einmal senden. Einzelheiten in `.claude/rules/forms.md`.
- Status nie nur über Farbe (Text, wo es hilft Icon). Farben nur über `McasTheme.tone(…)`/`DomainTones`; Text auf
  Tönung erreicht 4,5 : 1 (`ensureContrast`).
- Ansichten sind zustandslos (`State` + Callbacks) und nehmen für lange Inhalte einen `ScrollState` (Screenshots ans
  Ende gescrollt). ViewModels liefern Rohdaten (DTOs), formatiert wird in den Ansichten.

## Regeln je Thema

Sie laden von selbst, sobald eine passende Datei gelesen wird. Wer Dateien nur mit `sed` oder Skripten ändert, liest sie vorher selbst.

| Datei in `.claude/rules/` | Thema |
|---|---|
| `forms.md` | Blätter, sicheres Speichern, Kataloge, Profil, Notfallausweis |
| `views.md` | Compose, große Schrift, Navigation |
| `charts.md` | Kurven und Diagramme |
| `evening.md` | Energie jeden Tag, „Alles wie immer“, Erinnerung |
| `standing-medication.md` | Dauermedikation |
| `trials.md` | Versuche |
| `quick-reaction.md` | Reaktion mit einem Tipp: Kachel, Knopf, Fenster, Benachrichtigung |
| `storage.md` | Standalone, eigene Datenbank, Backups |
| `sync.md` | Abgleich, eigene Daten mitnehmen, Kopplung, Verbindung |
| `tests.md` | Tests, Emulatoren, Update-Test, CI |

Eine neue Regel kommt dorthin, wo sie gebraucht wird, und nur dann hierher, wenn sie überall gilt.

## Arbeiten in der Cloud-Session

- Android-SDK unter `/opt/android-sdk` (`local.properties`: `sdk.dir=/opt/android-sdk`, nicht im Repo). Das
  Setup-Skript der Umgebung (Text in der Server-Roadmap, Phase 3b) installiert `platforms;android-37.2` und
  `build-tools;36.0.0`, legt `local.properties` an, holt das Submodul und trägt den Maven-Spiegel ein.
- Maven Central antwortet über den Proxy oft mit 404/429; das Init-Skript
  `~/.gradle/init.d/maven-central-mirror.init.gradle.kts` (nur Session) leitet auf Googles Spiegel um. Robolectric lädt
  `android-all-instrumented` selbst nach `~/.m2` – beim ersten Lauf braucht es Netz.
- Submodul nach dem Klonen: `git submodule update --init --recursive`. Neue Backend-Commits für die App:
  `git -C backend fetch && git -C backend checkout <commit>`, dann den neuen Stand committen.
- Screenshots: `./gradlew recordRoborazziDebug` (neu aufnehmen), `./gradlew verifyRoborazziDebug` (vergleichen),
  `python3 scripts/contact_sheets.py` (Kontaktbögen).
- Client: `./gradlew :client:test` (Unit) und `:client:integrationTest` (baut den Server des Submoduls per
  `installDist` und startet ihn auf einem freien Port; mit `MCAS_TEST_SERVER=<url>` gegen einen laufenden Server). Der
  Live-Test wartet absichtlich 32 s (länger als OkHttps Standard-Timeout und ein Ping-Intervall).

## Stolpersteine

- Regex: Android kompiliert Muster mit ICU und lehnt ein einzelnes `}` ab (die JVM und Robolectric nicht) – `{` und
  `}` immer escapen. Ein solcher Fehler in `core` (`Endpoint`, seit 3a) fiel erst im Emulator-Test auf.
- 429 von Maven Central: In `gradle.properties` wirken nur `org.gradle.internal.repository.max.tentatives` und
  `.initial.backoff`; die ähnlichen Namen `…network.retry.*` tun beim Herunterladen nichts.
- Einen Test wirklich wiederholen: `--rerun`, sonst kommt das Ergebnis aus dem Build-Cache.

## Status

- [x] 3b – Gerüst, CI, Design-System, Muster-Ansichten, Screenshot-Matrix (kaleb233/mcas-app-android#1)
- [x] 3c-1 – Client-Modus: Verbinden und Erfassen (kaleb233/mcas-app-android#2, Server mit API-Revision 2)
- [x] 3c-2 – Verlauf, Reaktionen, Kataloge, Notfallausweis (kaleb233/mcas-app-android#3)
- [x] 3d – Standalone: 3d-1 Profil in der App (kaleb233/mcas-app-android#4), 3d-3 Standalone mit Backups
  (kaleb233/mcas-app-android#5; Server-Kern 3d-2: kaleb233/mcas-backend#16)
- [x] 3e – Abgleich (Plan freigegeben 24.12.2026; Spezifikation in der Roadmap des Servers):
  - [x] 3e-1 Server und `core` (kaleb233/mcas-backend#18)
  - [x] 3e-2 Abgleich mit Daten vom Server (kaleb233/mcas-app-android#8)
  - [x] 3e-3 Standalone-Daten zum Server mitnehmen (kaleb233/mcas-app-android#13)
- [x] 3f – Einfacher erfassen (Plan freigegeben 25.12.2026):
  - [x] 3f-1 Energie jeden Tag: Karte in „Heute“ und Erinnerung (kaleb233/mcas-app-android#9)
  - [x] 3f-2 Dauermedikation in Server, `core` und Web; Energie im Vorher/Nachher (kaleb233/mcas-backend#19)
  - [x] 3f-3 Dauermedikation in der App (kaleb233/mcas-app-android#10)
  - [x] 3f-4 „Alles wie immer“ in Server und Web (kaleb233/mcas-backend#21)
  - [x] 3f-5 „Alles wie immer“ in der App (kaleb233/mcas-app-android#11)
  - [x] 3f-6 Versuche in Server und Web (kaleb233/mcas-backend#22)
  - [x] 3f-7 Versuche in der App (kaleb233/mcas-app-android#12)
- [ ] 3g – Sehen, was war, und festhalten, wann es losgeht (Plan freigegeben 26.12.2026; in der Roadmap des Servers):
  - [x] 3g-1 Kurven im Verlauf (kaleb233/mcas-app-android#14)
  - [x] 3g-2 Reaktion mit einem Tipp (kaleb233/mcas-app-android#15)
  - [x] 3g-3 Auslöser-Analyse in `core` (kaleb233/mcas-backend#24)
  - [ ] 3g-4 Was auffällt: Auslöser-Hinweise in allen Modi
