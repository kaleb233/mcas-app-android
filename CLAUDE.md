# CLAUDE.md – Gedächtnis für Claude Code Sessions (App)

## Projekt

Native Android-App zum MCAS Tracker Server (`kaleb233/mcas-backend`, Phase 3 der dortigen Roadmap). Drei Modi:
**Client** (nur API), **Standalone** (eigene SQLite), **Standalone + Sync**; Wahl bei der Einrichtung, Wechsel in beide
Richtungen. Reihenfolge: 3b Gerüst + Gestaltung (dieses Repo) → 3c Client-Modus → 3d Standalone → 3e Sync → 3f Einfacher
erfassen → 3g ff.
Plan, Entscheidungen und Spezifikation des nächsten Schritts stehen im Server-Repo: `docs/roadmap.md` (Phase 3),
ADR 0016 (mobiler Client), 0017 (Geräte koppeln), 0018 (Writes für Clients), 0019 (Gestaltung), 0020 (Versionen),
0021 (Standalone-Kern), 0022 (Abgleich), 0023 (Dauermedikation), 0024 (Alles wie immer), 0025 (Versuche).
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
- Standalone: gebündeltes SQLite (`androidx.sqlite:sqlite-bundled` 2.7.1; ABIs arm64-v8a, armeabi-v7a, x86_64) in
  `noBackupFilesDir/standalone/mcas.db`, Journal DELETE, eine Verbindung hinter einer Sperre. Backups über das Storage
  Access Framework (Datei von Hand, Ordner für die täglichen), täglich mit WorkManager 2.12 (startet nur bei Bedarf).
- Tests: JUnit 4 + Robolectric 4.18 (`@Config(sdk = [36])`, `@GraphicsMode(NATIVE)`) + Roborazzi 1.79. Die eigene
  Datenbank läuft in Unit-Tests auf echtem SQLite (Bibliothek des Rechners, siehe Stolpersteine) und je CI-Lauf auf
  Emulatoren mit Android 10 und 16 (`app/src/androidTest`: `StandaloneDeviceTest`, `SyncDeviceTest`, `ReminderDeviceTest` –
  der tippt mit UI Automator auf die Benachrichtigung; Bilder davon als Artefakt `shade-android-…`). Abgleich: `core`s
  `SyncContract` auf diesem SQLite, `SyncEngineTest` mit `InProcessServer`, `:local:integrationTest` gegen den echten
  Server. `:app:appFlowTest` (`AppFlowTest`) bedient die ganze App: Navigation, Ansichten, ViewModels, SQLite. Update-Test
  (`scripts/update_test.py`, Emulator mit Android 16): vorige Version einrichten und etwas erfassen, diese darüber
  installieren – der Eintrag muss noch da sein und sich öffnen lassen.
- Build-Typen: `debug` (`.debug`), `preview` (`.preview`, Vorschau-Schlüssel oder Debug-Schlüssel), `release` (R8,
  Release-Schlüssel). Schlüssel über `MCAS_KEYSTORE_FILE`/`_PASSWORD`, `MCAS_KEY_ALIAS`/`_PASSWORD` (nur CI).
- CI `.github/workflows/ci.yml`: `lint testDebugUnitTest :app:appFlowTest verifyRoborazziDebug :client:test :local:test
  :client:integrationTest :local:integrationTest assemblePreview`, danach `scripts/check_apk.py` (Migrationen, SQLite je
  ABI, 16-KB-Seiten), Vorschau-APK als Artefakt; Job `device` (Emulatoren API 29 und 36, x86_64) führt
  `connectedDebugAndroidTest` aus; Job `update` (Emulator API 36) baut die vorige Version (letztes Release, sonst `HEAD^1`) und diese und führt den
  Update-Test aus; Job `server-image` prüft beide `integrationTest` gegen `ghcr.io/kaleb233/mcas-backend:latest`; auf
  `main` signiertes Release `v0.1.N` (Tag + GitHub Release mit APK und SHA-256), nur nach `check`, `device` und `update`
  und nur mit dem Schlüssel des letzten Releases.

## Struktur

```
client/src/main/…/client/   McasApi (Aufruf über core-Endpunkte), RemoteApi (Ktor/OkHttp, ein Client je Adresse, keine
                            Weiterleitungen, TrustMode), Problem (Fehlerklassen, outcomeUnknown), ServerAddress,
                            Pairing + Compatibility (API-Revision), LiveConnection (SSE, Backoff)
client/src/test, integrationTest/   Unit-Tests (MockEngine, eigener SSE-Server, TLS) / gegen den echten Server
client/src/testFixtures/    ApiContract: gemeinsamer McasApi-Vertrag (echter Server und LocalApi); TestServer (startet den
                            echten Server), WebSession, LosingProxy (verliert Antworten)
local/src/main/…/local/     LocalStore (Datei anlegen/öffnen/migrieren, Backup-Kopie, Einspielen prüfen und tauschen,
                            vorheriger Stand, Vermerk „gleicht ab“, geladene Datei übernehmen), LocalDatabase (SqlDatabase
                            von core über androidx.sqlite; `committed` sagt, ob der Abgleich schrieb), LocalApi (Operations
                            von core hinter McasApi), Backups (Namen, Prüfung, Aufbewahrung), LocalErrors, SyncEngine (wann
                            abgeglichen wird, SyncState, Antworten als Decision), ServerLoad (alles vom Server in eine neue
                            Datei), JoinPreview (was auf beiden Seiten ist, bevor eigene Daten mit dem Server vereint werden)
local/src/test/             echtes SQLite (JVM): Verträge von core, ApiContract, Lebenszyklus, Backups, SyncEngine, ServerLoad
local/src/integrationTest/  SyncIT: Handys und Web am echten Server, Abbrüche, Wiederherstellung
local/src/testFixtures/     InProcessServer: Server-Hälfte im selben Prozess (auch für :app und den Emulator)
app/src/main/kotlin/io/github/kaleb233/mcas/
├── McasApplication.kt, AppGraph.kt  Verdrahtung, App-Scope, Notices (Snackbars), Live nur im Vordergrund,
│                           WorkManager-Konfiguration (eigene Factory für den BackupWorker)
├── MainActivity.kt         Edge-to-edge, Splash wartet auf Kopplung bzw. Datenbank, Deep Link einmalig, keine
│                           Recents-Vorschau
├── data/                   PairingStore (verschlüsselt), Settings (DataStore), Session (Laden, nicht eingerichtet,
│                           bereit, Daten werden geladen, nicht lesbar; alle Wechsel des Modus) + Connection
│                           (RemoteConnection, LocalConnection mit optionalem Sync), ServerLink (API, Live, Status und
│                           Trennen des gekoppelten Servers), Writes (RowSave, sendRow: sicheres Speichern), Connectivity
├── data/reminder/          Outbox (Antworten, die auf den Server warten, ohne Fremdes zu überschreiben), DailyEnergy und DailyEvening
│                           (die beiden Fragen), Reminder (wann gefragt wird, ReminderTimes), ReminderNotification (Skala, Ja/Nein;
│                           EnergyTap, EveningYes, OpenToday), ReminderStore, ReminderAndroid (AlarmManager, Empfänger,
│                           WorkManager-Wiederholung)
├── data/backup/            BackupService (von Hand mit SHA-256-Prüfung, täglich mit .partial und Aufbewahrung,
│                           Prüfen vor dem Einspielen), BackupState (DataStore), BackupWork (WorkManager),
│                           Documents (SAF)
├── ui/McasApp.kt           Navigation: Einrichtung/Koppeln oder vier Tabs (Heute, Verlauf, Reaktionen, Mehr); Blätter
│                           (Einträge, Katalog-Einträge) als Dialog-Ziele; markierter Tab folgt der Tab-Startseite
├── ui/Models.kt            EntryKind (acht Arten mit Icon und Farbe)
├── ui/Chrome.kt            Destination, AppScaffold
├── ui/Format.kt            Datum über ICU-Skeletons, Zahlen, Uhrzeit nach 12/24-h-Einstellung (LocalClock24)
├── ui/Labels.kt, CatalogLabels.kt, Problems.kt   Namen, Kategorien, Konfliktfelder; Fehlertexte je Problem
├── ui/entry/               Drafts (Entwürfe, Regeln aus core.Rules), EntryViewModel, EntrySheets (acht Arten)
├── ui/today/, setup/, more/  ViewModels und Zuordnung (TodayMapping: Zeitleiste mit den Texten des Webs; EnergyDay und EveningDay:
│                           die Karte oben in „Heute“; Evenings: Abendfrage und übliche Mahlzeiten)
├── ui/backup/              Standalone-Einrichtung, „Daten auf diesem Handy“, Daten nicht lesbar (ViewModels)
├── ui/sync/                SyncNotice (was zu tun ist), ViewModels (Vereinen, Laden, Abgleich, Klären), IssueTexts (Einträge und
│                           Fragen in Worten)
├── ui/history/             Monat aus /api/days (ab dem Vortag), Tagesauswahl, „Tag öffnen“ setzt das Heute-ViewModel
├── ui/reactions/           Liste (Zeitraum), Detail mit Vorgeschichte; Verdacht sicher speichern; ReactionMapping
├── ui/catalog/             Fünf Kataloge und die üblichen Mahlzeiten: Liste, Entwürfe (Regeln aus core), Blatt mit Archivieren bei
│                           in_use
├── ui/card/                Notfallausweis: Profil + laufende Therapiephasen; nur im Client-Modus nur online
├── ui/standing/            Dauermedikation: Standing (was läuft, pausiert, geplant oder beendet ist; Texte), PhaseDraft
│                           (Formular einer Phase), ViewModels für Seite, Phase, Pause und die Einnahmen eines Tages, Blätter
├── ui/trials/              Versuche: Trials (Arten, Zustände, Ergebnis in Worten), TrialDraft (Formular, Regeln aus core), ViewModels für
│                           Liste, Seite, Start und Bearbeiten, Blätter, TrialStrips (die Tage auf einen Blick), TrialCards (Heute)
├── ui/profile/             Profil-Editor: Entwürfe (Aufräumen wie das Web, Prüfung mit Rules.Profile, Übernahme aus dem
│                           Katalog nur mit Namen), ViewModel mit sicherem Speichern; Seite als Vollbild-Dialogziel
├── ui/components/          Zeit-/Datumsauswahl, Suchauswahl mit Neuanlage, Felder einer Mahlzeit (MealParts), SheetParts (Meldungen, Knöpfe,
│                           Datum und Uhrzeiten der Blätter von Dauermedikation und Versuchen)
└── ui/screens/             Setup, Koppeln, Heute, Verlauf, Reaktionen, Reaktion, Kataloge, Notfallausweis, Profil,
                            Mehr, Übliche Mahlzeiten, Lizenzen, BackupScreens (Standalone-Einrichtung, Daten, nicht lesbar), SyncScreens
                            (Vereinen, Laden, Abgleich, Klären), StandingScreens (Dauermedikation, Seite eines Medikaments), TrialScreens
app/src/main/res/layout/    nur die Benachrichtigung der Erinnerung (RemoteViews; Farben in values/, values-night/)
app/src/test/kotlin/…       Fakes (testGraph, standaloneGraph, syncGraph), BackupFakes, ReminderFakes, ScreenshotTest
                            (Matrix), Variant, preview/Samples (synthetische DTOs), MainActivityTest (erstes Bild),
                            AppFlowTest (die ganze App, eigener Task), StringsTest, LabelsTest, ViewModel-, Entwurfs-,
                            Speicher-, Sitzungs-, Abgleich- und Backup-Tests; androidx/sqlite/SQLiteException (Test-Ersatz)
app/src/androidTest/kotlin/…  StandaloneDeviceTest, SyncDeviceTest, ReminderDeviceTest (nur auf den CI-Emulatoren)
app/src/test/screenshots/   Referenzbilder <ansicht>/<variante>.png
designsystem/…/designsystem/{theme, component, icon, catalog}
backend/                    Git-Submodul kaleb233/mcas-backend (core)
docs/design.md, docs/design/*.jpg   Gestaltung und Kontaktbögen
scripts/contact_sheets.py   Kontaktbögen aus den Referenzbildern (Pillow)
scripts/check_apk.py        APK-Prüfung: Migrationen, SQLite je ABI, 16-KB-Ausrichtung der nativen Bibliotheken
scripts/update_test.py      Update-Test im Emulator über die Oberfläche (R8-Build, Texte aus strings.xml je Version)
LICENSES/                   Figtree (OFL 1.1), Tabler Icons (MIT)
```

## Regeln (wichtig!)

- **Sicherheit (ADR 0008, 0012–0015) gilt auch hier:** nie einen Verträglichkeitsstatus automatisch setzen, keine
  Diagnose und keine Dosis vorschlagen, ab Grad 3 oder bei Atemwegen/Kreislauf (`Rules.CRITICAL_ORGANS`) „mit
  Ärztin/Arzt besprechen“, Grad 4 mit Notruf 112. Wortwahl nie „positiv“, „negativ“, „normal“, „unauffällig“,
  „durch“ (englisch auch „caused by“, „due to“, „because of“) – `StringsTest` prüft Ressourcen **und** alle
  Kotlin-String-Literale in `:app` und `:designsystem`.
- Texte nur über `res/values/strings.xml` (Englisch, britisch) **und** `res/values-de/strings.xml`; gleiche Schlüssel
  und Platzhalter. Wortwahl aus `web/src/i18n/{de,en}.ts` übernehmen. Symptom-Seeds: `SYMPTOM_LABELS` muss jeden
  Schlüssel aus `SeedCatalog.symptoms` kennen (`LabelsTest`).
- Grenzen und erlaubte Werte aus `com.mcas.core.Rules` nehmen, nie eigene Konstanten.
- Ein Blatt kann jederzeit verschwinden (Zurück-Geste, anderer Tab): `onCleared` setzt `done` und ruft `graph.sheetLeft(…)`.
  Sonst erfährt niemand, dass ein noch laufendes Speichern gescheitert ist, und die Seite darunter zeigt Altes.
- Meldungen stehen oben im Blatt: Jedes Blatt nennt sie auch als `SheetSurface(attention = …)`, dann springt es dorthin.
- Zweistufig löschen: `ConfirmDeleteButton` fragt selbst nach. Merkt sich auch das ViewModel die Rückfrage, bekommt der Knopf
  `confirming` **und** `onAsk`, sonst muss man dreimal tippen.
- Status nie nur über Farbe (Text, wo es hilft Icon). Farben nur über `McasTheme.tone(…)`/`DomainTones`; Text auf
  Tönung erreicht 4,5 : 1 (`ensureContrast`).
- Ansichten sind zustandslos (`State` + Callbacks) und nehmen für lange Inhalte einen `ScrollState` (Screenshots ans
  Ende gescrollt). ViewModels liefern Rohdaten (DTOs), formatiert wird in den Ansichten.
- **Sicheres Speichern (ADR 0018):** neue Zeilen bekommen Client-ID und `createdAt` beim Öffnen des Blatts; jede
  Zeile wird **vor** dem Senden als `Unknown` mit dem exakten JSON im `SavedStateHandle` vermerkt (`RowBook`); bei
  unklarem Ausgang (`Problem.outcomeUnknown`) nur dieselben Daten erneut senden (Blatt gesperrt), bis der Server antwortet – nach
  einem Löschen ohne Antwort wiederholt „Erneut senden“ das Löschen, nach einem nebenbei angelegten Katalog-Eintrag diesen; Änderungen mit `baseRev`, Merge-Header und Bearbeitungszeit;
  Speichern läuft im App-Scope weiter, auch wenn das Blatt schließt. Gilt auch für Kataloge und den Verdacht im
  Reaktions-Detail.
- **Kataloge:** Verträglichkeit setzt nur der Mensch (Vorgabe `UNKNOWN`); Löschen zweistufig, `in_use` → „Archivieren“
  anbieten, nie still archivieren. Symptom-Tags (`SYMPTOM`) sind nie Verdacht.
- **Notfallausweis im Client-Modus nur online** (Entscheidung 30.11.2026): bei jedem Öffnen laden, nichts speichern,
  nichts kürzen. Mit eigener Datenbank (Standalone, Abgleich) kommt er von dort (offline).
- **Profil** (ADR 0015): alles trägt der Mensch ein; aus dem Katalog nur Namen übernehmen (Notfall-Medikamente nie mit
  Dosis, „meiden“-Lebensmittel nie als schwer); Grenzen nur aus `Rules.Profile`. Angefangene Zeilen ohne Pflichtfeld
  markieren statt still verwerfen. Gespeichertes Profil meldet `Notice.ProfileSaved` (der Ausweis lädt neu – eigene
  Änderungen kommen nicht als Live-Ereignis zurück).
- **Standalone (ADR 0021):** Der Modus ist „Datei vorhanden“, ohne eigene Einstellung (mit einem Vermerk in der Datei:
  Abgleich). Schreibquelle `WriteContext.LOCAL`, Zeitzone des Handys. Fehler der eigenen Datenbank sind `Problem.Local`
  (nie `outcomeUnknown`, nie „Kopplung ungültig“). Eine Datei, die sich nicht öffnen lässt, nie still löschen: Seite mit
  dem Grund („Daten beschädigt“; von einer neueren App: „App aktualisieren“), Backup einspielen (mit Abgleich: vom Server
  neu laden), Datei sichern, zweistufig neu beginnen.
- **Backups:** normale SQLite-Datei ohne Passwort, Hinweis auf unverschlüsselte Gesundheitsdaten. Von Hand: zurücklesen
  und SHA-256 vergleichen, bei Fehler die Datei löschen. Täglich: erst `.partial`, dann umbenennen; Aufbewahrung nur für
  eigene `-auto.db` (die drei neuesten bleiben), Backups von Hand und fremde Dateien nie anfassen. Einspielen erst nach
  Prüfung (Kennung, Version, `integrity_check`, `foreign_key_check`, Schema wie frisch angelegt), Zusammenfassung und
  Bestätigung; der aktuelle Stand bleibt als `pre-restore.db` („Vorherigen Stand zurückholen“). Kein
  Android-Cloud-Backup. „Heute“ warnt nach 72 h ohne erfolgreiches Backup.
- **Abgleich (ADR 0022):** Zusammenführen, Fragen und Senden regelt nur `core` (`PhoneSync`); die App entscheidet, wann.
  - *Modus:* Datei mit Vermerk (`LocalStore.isSynced`) = Abgleich, auch ohne Kopplung („Nicht mehr gekoppelt“, nie still
    Standalone). Keine Datei, aber Kopplung mit `sync = true` = die Daten fehlen noch (`SessionState.Fetching`).
  - *Eigene Daten mitnehmen:* Koppelt ein Handy im Standalone-Modus, wartet die Kopplung (`StoredPairing.waiting`,
    `SessionState.Ready.joins`): Bis die Person „Jetzt vereinen“ tippt (`Session.join`), wird nichts geladen, verglichen oder gesendet,
    auch nicht nach einem Neustart. Ob vereint ist, sagt nur der Vermerk in der Datei; die Kopplung zieht nach (`joined`).
    - `LocalStore.startSync` hebt erst den Stand auf, dann vergisst es bei einem anderen Datenstand, was vom Server bekannt war
      (`anew`), zuletzt setzt es den Vermerk. Alles Weitere ist ein gewöhnlicher Abgleich, der nach einem Abbruch weitermacht.
    - Fallen die eigenen Daten weg (alles gelöscht, Datei nicht mehr da), fällt auch die wartende Kopplung weg. Sie lädt nie von
      selbst die Daten des Servers.
    - Wie alt etwas ist, das wartet, zählt ab dem Vereinen (`StoredPairing.since`), sonst mahnte „Heute“ sofort.
    - Ein zurückgeholter Stand (Backup, „Vorherigen Stand zurückholen“) kennt keinen Server mehr (`LocalStore.build`, `core`:
      `PhoneSync.forget`). Sonst machte der nächste Abgleich still rückgängig, was die Person gerade zurückgeholt hat. Hat der Server
      dieselben Einträge (`JoinPreview.same`), warnt die Seite nicht vor Doppeltem.
    - Die Seite sagt nur etwas über den Server, der gerade wartet, und `Session.join` nennt ihn. Fehler der eigenen Datenbank dort
      immer abfangen: Während sie nachsieht, kann die Datei schon geschlossen sein.
  - *Frühere Stände:* Ein heiler wird nie für eine kaputte Datei weggeworfen (`LocalStore.putAside`). Der Modus kann wechseln, während eine
    Sicherung noch schreibt; deren Kopie bleibt (`inUse`).
  - *Nur solange die App sichtbar ist* (`AppGraph.runWhileVisible`): Öffnen, 1 s nach dem Speichern, Live-Ereignis, Netz
    zurück, Verlassen, „Jetzt abgleichen“. Wo nur der Mensch weiterhilft (`SyncEngine.needsPerson`), kein Wiederholen.
  - *Nichts still entscheiden:* keine Vorauswahl; eine Antwort gilt nur für das, was die Person sah
    (`SyncEngine.answer(saw, …)`, sonst `Decision.Outdated` und „Inzwischen hat sich etwas geändert“).
  - Ansichten lesen und schreiben nur über `LocalApi`, nie am Abgleich vorbei. Jedes Formular nennt mit `baseRev` den
    gesehenen Stand (auch der Check-in), sonst merkt `core` nicht, dass dazwischen etwas vom Server kam.
  - Laden und Neuladen immer in `tmp/loading.db`, übernommen erst, wenn alles da ist; ein vorhandener Stand bleibt als
    vorheriger Stand. „Backup einspielen“ gibt es hier nicht, und „Heute“ erinnert nicht an Backups.
  - „Heute“ sagt nur etwas, wenn etwas zu tun ist (`SyncNotice`). Der Abgleich verlangt API-Revision 6
    (`Compatibility.SYNC_REVISION`), der Client-Modus 2, dort nur die Seite „Dauermedikation“ 4, die Abendfrage 5 und Versuche 6.
  - Kennt eine neue Version der App mehr Tabellen oder Felder, lädt `core` einmal alles neu (`SyncTables.signature`). Mit jeder
    solchen Migration den Test „an app that keeps more than the one before it“ in `SyncEngineTest` auf den neuen Stand bringen.
- **Dauermedikation** (ADR 0023): Was eine Phase bedeutet, rechnet nur `core` (`SchedulePlan`, `StandingIntakes`); die App
  schickt, was die Person will, mit der `rev` und dem Zeitpunkt (`at`), die sie sah.
  - Einnahmen (`standing` in Tag und Zeitleiste) sind abgeleitet: zeigen, nie als Einträge speichern. In „Heute“, Verlauf und
    Vorgeschichte fällt nur auf, was anders war (`StandingIntakeDto.isDifferent`).
  - Phasen und Notizen mergt niemand: Bei `stale` zeigt das Blatt den neuen Stand (`outdated`), und die Person entscheidet noch
    einmal. Nach einer verlorenen Antwort prüft `sendRow(…, arrived)`, ob die Änderung schon da ist.
  - Einmal gezählt bleibt gezählt: Eine Phase, die ohne Eintrag zählte, zählt auch nach einer Berichtigung weiter (`canCount`).
    Den Schalter dafür auszuschalten löscht auch, was bisher zählte; das Blatt sagt es vorher.
  - „Dosis oder Zeiten ändern“ gilt immer der Phase, die jetzt läuft, nicht der, von der aus das Blatt geöffnet wurde: Dazwischen
    kann jemand den Plan geändert haben oder ein Tag vergangen sein. Seiten dazu laden bei jeder Rückkehr neu.
  - Anfragen, die nebenbei eine Zeile anlegen (`newId`), bekommen nach jeder Ablehnung eine neue ID (`RowBook.forget`): Die alte
    kann von einem Versuch verbraucht sein, dessen Antwort verloren ging.
  - Entfällt beim Ausschalten etwas Geplantes, vorher zeigen (`StandingActions.toggle`). Löschen nur für falsch Angelegtes.
  - Nie eine Dosis oder Änderung vorschlagen; Ändern, Pausieren und Beenden zeigen „Änderungen mit Ärztin/Arzt besprechen“.
    Vorschläge kommen nur vom Server (Client-Modus), und eingerichtet wird nur, was die Person speichert.
- **Energie jeden Tag** (Plan vom 24.12.2026): der eine Wert, der an jedem Tag da sein soll.
  - Eintragen über `DailyEnergy.fill(day, level, seen)` – von der Karte in „Heute“ und der Benachrichtigung aus. Füllt nur
    Leeres oder ersetzt, was die Person sah (`seen`); ein Wert von anderswo bleibt (`Filled.Taken`). Die Antwort liegt zuerst
    im `ReminderStore` und erst danach geht sie an den Server: Android kann die App jederzeit beenden.
  - Höchstens eine Benachrichtigung, jede Frage nur einmal (`ReminderState.asked`), egal was die App weckt (Alarm, Neustart,
    Uhr oder Zeitzone verstellt). Kein genauer Alarm, keine Berechtigung dafür; `POST_NOTIFICATIONS` erst beim Einschalten.
  - Ausnahme von „im Hintergrund keine Verbindung“: zur Erinnerungszeit eine Abfrage, ob der Wert da ist, und die Antwort
    selbst. `Session(visible = …)` hält alles andere zurück (Katalog, Status), wenn niemand die App ansieht.
  - Uhrzeiten vor 12 Uhr meinen den Vortag (`NightTime`), bis 5 Uhr fragt auch „Heute“ nur nach ihm.
- **Alles wie immer** (ADR 0024): nach der Energie eine zweite Frage, „Ja“ trägt auch die üblichen Mahlzeiten ein.
  - Ohne Antwort nichts annehmen: `Ratings` mit `null` heißt „nicht gesagt“, nie „wie immer“. Wer die Frage noch nie beantwortet hat, wird nur
    nach heute gefragt, nicht nach den Tagen davor.
  - Antworten nur über `DailyEvening.answer(day, ratings, meals, seen)`, löschen nur über `clear(day, seen)`. Sie nennt die Mahlzeiten mit
    der `rev`, die die Person sah (`KnownMeal.seen`). Ein 409 `stale` heißt: noch einmal lesen, nicht scheitern.
  - Eine Antwort gilt als Ganzes, mit ihren Mahlzeiten, oder gar nicht: Steht eine andere da, die die Person nicht sah, bleibt die
    (`Filled.Taken`). Nie Wert für Wert vergleichen, sonst entsteht eine Antwort, die niemand gab.
  - Was aus einer Antwort wurde, die wartete, sagt `outcomes` (auch bei der Energie). Aus „wartet nicht mehr“ folgt nicht „gespeichert“.
  - Nach dem Speichern ist der geladene Tag noch der alte: Karte, Check-in und Formular gehen von `evenings[date]` aus, bis der Tag die
    Antwort selbst zeigt. Ein Formular mit Änderungen räumt nichts weg (`canOpenEvening`), auch nicht die Erinnerung (`remindedOf`).
  - Ob der Server die Frage kennt, weiß die App aus der letzten Info (`ReminderState.serverRevision`); im Zweifel fragt sie nur nach der Energie.
  - Einzelne Mahlzeit: `TodayViewModel.enterMeal`. War ihr Eintrag gelöscht, braucht sie eine neue ID, die bleibt, bis der geladene Tag den
    Eintrag zeigt.
- **Versuche** (ADR 0025): Tage, Einnahmen, Vergleich und Sicherheit rechnet nur `core` (`Trials`, `StandingIntakes`, `TrialEvaluator`,
  `Safety`).
  - Ein Versuch mit einem Mittel steht neben der Dauermedikation und ändert keine Phase. Wo die App sagt, was genommen wird, nimmt sie
    `triedMedications(running)` dazu (Dauermedikation, Notfallausweis); fehlt die Antwort dort, gibt es keinen Ausweis statt eines
    falschen.
  - Um welchen Versuch einer Gruppe es geht, sagt `current` (`trialId`), nie der erste der Liste: Ein geplanter darf den laufenden nicht
    verdecken. Vorbei sind nur die aus `over(today)`; was nicht begonnen hat (`TrialDto.held`, entscheidet und speichert `core`), gehört nie
    dazu und steht immer mit Grund da, auch neben einem anderen derselben Sache (`stage`). Er beginnt nur, wenn die Person ihn neu plant
    (anderer Beginn). Auch das Handy hält zurück, was es vom Server hört: `SyncEngine` gibt `PhoneSync` dafür `TrialService.holdBack` mit.
    Beides, das Zurückhalten und die Bestätigung, hängt an anderen Feldern (`SyncTable.attached`) und wird im Abgleich nie gefragt.
  - Er zählt ab dem Moment, in dem er gespeichert wird (`createdAt` beim Speichern, nicht beim Öffnen des Blatts wie sonst), und bis zu dem
    Moment, in dem man ihn beendet (`TrialEndInput.at`). Vorbei ist er dann sofort (`isOver`).
  - Beginn und Sicherheit prüft `core`; das Formular fragt vorher (`trialCheck`) und zeigt es. Bestätigt wird genau das, was daneben steht:
    Der Entwurf merkt sich `ChallengeSafetyDto.known` (`confirmedFor`) und schickt es mit; wird etwas anderes gewählt oder kommt ein Grund
    dazu, ist der Schalter wieder aus. Nur Nachgetragenes braucht keine Bestätigung. Lehnt `core` ab, stehen die Gründe in der Absage
    (`Problem.Server.details`); das Blatt zum Bearbeiten zeigt sie und fragt dort (`asking`). Austeste zeigt die App nicht, aber das Handy
    hört im Abgleich, wie sie ausgingen (`core`: `Challenges`), damit es auch nach einer schweren Stufe fragt.
  - Was im Katalog steht, muss die Auswahl finden, auch archiviert oder regelmäßig genommen (`offer`, `SelectOption.hidden`): Neu angelegt
    hätte es keine Vorgeschichte. Phasen hier immer als ganze Tage (`asDays`).
  - Der Rat, abzubrechen, gehört zum Versuch, nicht zu heute: Seine Karte zeigt ihn an jedem Tag. Konnte die App die Versuche nicht laden,
    sagt sie das (`trialsUnknown`, `triedUnknown`), auch über einem älteren Stand, sonst sähe es aus, als spräche nichts dagegen. Keine
    Versuche hat nur ein Server vor Revision 6 (`trialsIfAny`).
  - Als Verdacht angeboten wird Versuchtes nur, wenn keine Mahlzeit es nennt (`TrialDayDto.logged`), und ohne Uhrzeit ohne Stundenangabe.
  - Gespeichert wird nur, was auf dem Knopf stand. Blätter bleiben über Nacht offen: `shown()` rechnet bei jeder Rückkehr neu, und hat sich
    der Tag erst beim Tippen geändert, fragt das Blatt noch einmal (`moved`). Das gilt auch für einen selbst gewählten ersten Tag, der
    inzwischen vorbei ist; an welchem Tag das Blatt zuletzt zu sehen war, steht im `SavedStateHandle` (`seenOn`).
  - Was noch bevorsteht (`isAhead`), verschiebt sich mit allen seinen Tagen (`TrialEditViewModel.begin`); was nicht begonnen hat, nur auf
    Tage ab heute.
  - Eine Seite, deren erster Ladeversuch scheiterte, versucht es bei jeder Rückkehr noch einmal und hat einen Knopf dafür. Dass etwas
    „inzwischen gelöscht“ ist, sagt sie erst, wenn man sie sieht (`TrialViewModel.closing`), nicht unter einer anderen Seite.
  - Ein Tipp ohne Eingabe kann nicht falsch sein, nur veraltet: Was der Server daran ablehnt, heißt „inzwischen geändert“ (`asSeen`), und die
    Seite lädt neu. Absagen löscht endgültig, deshalb sieht `drop` vorher nach, ob der Versuch noch so dasteht.
  - Wurde nur die Energie verglichen (`energyOnly`) oder ist kein Vergleich möglich (`comparable`), sagen Titel und Satz genau das.
  - Nach einer schweren Reaktion lädt nichts zum Wiederholen ein: kein „Noch einmal“, kein „Zwei kurze Versuche zeigen mehr“.
- **Kopplung:** Token nur an die gekoppelte Adresse (ein HTTP-Client je Adresse, nie Weiterleitungen folgen); ein
  401 (`device_revoked`/`unauthorized`) zeigt „Kopplung ungültig“ – nie still löschen. Links (`mcas://pair`) füllen
  nur das Formular; immer Bestätigungsseite, nie automatisch koppeln oder die Zertifikatsprüfung abschalten. Ein Link wartet, solange ein
  Formular offen ist (`isForm`, auch über ein Drehen des Handys hinweg), und ersetzt die Koppeln-Seite, von der aus die Kamera geöffnet wurde.
- Protokoll-Konstanten nur aus `core` (`Protocol`, `McasJson`, `PairingLink`, `NightTime`), nie eigene.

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

- Texte außerhalb einer `Surface` brauchen eine Inhaltsfarbe – `McasTheme` setzt `LocalContentColor` auf
  `onBackground` (sonst schwarz im Dunkelmodus).
- Robolectric-Qualifier mit Region (`de-rDE`, `en-rGB`): ohne Region beginnt die Woche am Sonntag und Datumsformate
  fallen auf US-Englisch zurück.
- `LocalResources.current` statt `LocalContext.current.resources` (Lint, konfigurationsabhängig).
- Kein `verticalScroll` in einem `verticalScroll`: `SheetSurface` scrollt selbst und braucht eine begrenzte Höhe.
- Testmethoden, die einen Wert zurückgeben, überspringt JUnit – Screenshot-Tests liefern `Unit`.
- Keine Zeitzonen- oder Uhrzeit-Abhängigkeit in Beispieldaten: alles hängt an `Samples.TODAY` (20.11.2026) und
  `Samples.ZONE`; Ansichten mit Uhrzeiten nehmen die Zone als Parameter.
- Coroutine-Tests: `backgroundScope` führt `advanceUntilIdle` nicht aus – App-Scope in Tests ist `TestScope.appScope()`
  (eigener SupervisorJob auf dem Test-Scheduler); `MainDispatcherRule` für `viewModelScope`.
- Event-Stream: `Accept: text/event-stream, application/json` – sonst antwortet Ktor bei Fehlern mit 406 statt 401.
- `java.net.URI` liefert für Hostnamen mit `_` keinen Host: `ServerAddress.parse` liest dann die Authority selbst.
- `:client` ist reines JVM: Java-APIs, die Android fehlen, fallen nur über `lint` (`checkDependencies`) auf.
- 200 % Schrift: Namen und Titel mit `TextStyle.wholeWords()` (Silbentrennung), Knöpfe und Badges zweizeilig, Knopfzeilen als
  `FlowRow`, Schnellerfassen zwei Kacheln je Zeile, Tab-Beschriftung mit `autoSize`, Legenden und Kopfzeilen als `FlowRow`.
- Parallele Anfragen (`async`) immer in `coroutineScope { }` innerhalb von `try`: Ein scheiterndes `async` direkt im
  `viewModelScope.launch` bricht die Coroutine ab, statt im `catch` zu landen.
- SQLite in den Unit-Tests von `:app`: Die Android-Variante des gebündelten Treibers lädt `sqliteJni` aus
  `java.library.path`; `app/build.gradle.kts` entpackt dafür die Bibliothek des Rechners aus der JVM-Variante
  (`extractSqliteNatives`) in die jniLibs der Unit-Tests. `androidx.sqlite.SQLiteException` gibt es dort nicht (Androids
  Stub verliert die Meldung mit dem Fehlercode) – ein Test-Ersatz gleichen Namens liegt in `app/src/test`. Tests mit
  Robolectric dürfen SQLite nicht öffnen: Die JVM lädt die Bibliothek nur in einem Klassenlader, danach scheitern alle
  anderen Tests mit Datenbank (`unusedLocalStore` hat deshalb keinen echten Treiber).
- Tests mit echter Datenbank: `Session` und `BackupService` bekommen `io = Dispatchers.Unconfined`, damit
  `advanceUntilIdle` auch die Datenbank-Arbeit abwartet (`testGraph`, `standaloneGraph`).
- Robolectric und SQLite zusammen gibt es nur in `AppFlowTest`: eigener Task `appFlowTest` mit eigener JVM; die
  normalen Unit-Tests schließen ihn aus. Er bedient `McasApp` direkt: `MainActivity` hält das erste Bild zurück, bis die
  Daten gelesen sind, und Robolectric wartet darauf endlos. Beim Warten die Uhr weiterstellen (`until`), sonst startet
  kein Abgleich von selbst; auf Zeitüberschreitung nennt der Test, was auf dem Bildschirm steht.
- Wiederholungs-Timer enden nie, solange der Server „weg“ ist: In Tests `advanceTimeBy` statt `advanceUntilIdle`.
- In der CI laufen beide `integrationTest` nacheinander gegen dasselbe Server-Image (Job `server-image`), sonst hat jede
  Testreihe ihren eigenen Server. Deshalb eigene Beispieltage: `:client` September und Oktober 2026, `:local` Juli.
- 429 von Maven Central: In `gradle.properties` wirken nur `org.gradle.internal.repository.max.tentatives` und
  `.initial.backoff`; die ähnlichen Namen `…network.retry.*` tun beim Herunterladen nichts.
- WorkManager startet nur bei Bedarf: Das Manifest entfernt seinen Initializer, `McasApplication` liefert die
  Konfiguration mit eigener Factory; deshalb `-keepnames` für `BackupWorker` (gespeicherter Klassenname).
- Testmethoden in `androidTest` ohne Leerzeichen: D8 lehnt solche Namen unter API 30 ab (minSdk 29) – deshalb läuft
  `ApiContract` (Backtick-Namen) nur auf der JVM.
- Regex: Android kompiliert Muster mit ICU und lehnt ein einzelnes `}` ab (die JVM und Robolectric nicht) – `{` und
  `}` immer escapen. Ein solcher Fehler in `core` (`Endpoint`, seit 3a) fiel erst im Emulator-Test auf.
- Der Update-Test bedient die vorige und diese Version über die Oberfläche. Ändert sich der Weg durch die Einrichtung
  oder das Blatt „Trinken“, muss `set_up()` in `scripts/update_test.py` vorübergehend beide Wege können; neue Texte
  allein stören nicht, umbenannte Schlüssel schon. `uiautomator dump` liefert auch Texte, die nie gezeichnet wurden:
  Ob die App lebt, zeigt erst eine Reaktion auf einen Tipp. Ein frisch gestarteter Emulator verschluckt Tipps (Meldung
  „… isn't responding“ über seinen Startbildschirm, Neustart der App für neue Systemfarben): Jeder Tipp geht über
  `tap(…, worked)`, das ihn wiederholt, bis der Bildschirm die Wirkung zeigt. Meldungen mit „Close app“ schließen (auch in
  `ReminderDeviceTest`) – nach „Wait“ kommen sie alle fünf Sekunden wieder.
- Compose beobachtet nur, was die Composition selbst liest – ein Zustand, der nur in `SideEffect { }` gelesen wird,
  löst nichts aus. So blieb der Start im Standalone-Modus leer, sobald die Datenbank nach den Einstellungen geladen
  war (`MainActivity`, seit 3c-1; fiel erst im Update-Test auf, jetzt `MainActivityTest`).
- Benachrichtigung mit eigenem Inhalt (`RemoteViews`): Android zeichnet sie außerhalb der App. Farben als Ressourcen
  (`values`, `values-night`; `ReminderAndroidTest` vergleicht sie mit `EnergyColors`), Texte im Code setzen (`@string` im
  Layout nähme die Sprache des Handys statt der App), zugeklappt nur 48 dp hoch (kleinste Schrift in dp, sonst bei 200 %
  abgeschnitten). Robolectric rendert Androids echte Vorlage: `Notification.Builder.recoverBuilder(…).createBigContentView()`.
- Baut ein Test selbst Activities mit Compose, lässt er am Ende den Haupt-Looper leerlaufen: Compose hat einen Dispatcher für die ganze JVM, und
  was dort hängen bleibt, hält ihn für alle folgenden Tests an (`MainActivityTest`).
- Robolectric startet die echte `McasApplication` mit: Ihr Graph läuft nebenher und räumt z. B. Benachrichtigungen weg. Tests
  mit Androids `NotificationManager` beenden zuerst `app.graph.appScope`. `preferencesDataStore` gibt es je Prozess nur
  einmal, über alle Testklassen hinweg – Speicher-Tests bekommen eine eigene Datei (`ReminderStoreTest`).
- Einen Test wirklich wiederholen: `--rerun`, sonst kommt das Ergebnis aus dem Build-Cache.
- Ein Eingabefeld in einem Dialog, der so groß ist wie sein Inhalt (`AlertDialog`, also auch die Suchauswahl), lässt Robolectric
  nie zur Ruhe kommen („Compose did not get idle“). `AppFlowTest` geht deshalb an der Auswahl vorbei; die Blätter der App sind
  bildschirmgroße Dialoge und nicht betroffen.
- Setzt ein Test in `AppFlowTest` selbst einen Compose-Zustand (`openToday`), danach `Snapshot.sendApplyNotifications()`: Liefen
  in derselben JVM schon andere Tests, merkt es sonst niemand.
- Endet ein Test in `AppFlowTest`, räumt Android die offenen Ansichten in wechselnder Reihenfolge ab, und eine Seite lädt dabei
  vielleicht noch einmal nach. `InProcessServer` ist deshalb nach `close()` nicht erreichbar, statt irgendwie zu scheitern. Ein
  Test, der nur manchmal scheitert, fällt mit acht Kopien von sich selbst in einem Lauf auf.
- `NavController.currentBackStack` ist `@RestrictTo` (Lint): Der markierte Tab ist der, dessen Startseite im Stapel liegt
  (`tabOf`, über `getBackStackEntry`). Ihn sich beim Wechsel zu merken reicht nicht: Von zwei Sprüngen in einem Bild sieht man nur den letzten. Ein ViewModel eines anderen Tabs: `viewModel(nav.getBackStackEntry<TodayRoute>())`.

## Status

- [x] 3b – Gerüst, CI, Design-System, Muster-Ansichten, Screenshot-Matrix (kaleb233/mcas-app-android#1)
- [x] 3c-1 – Client-Modus: Verbinden und Erfassen (kaleb233/mcas-app-android#2, Server mit API-Revision 2)
- [x] 3c-2 – Verlauf, Reaktionen, Kataloge, Notfallausweis (kaleb233/mcas-app-android#3)
- [x] 3d – Standalone: 3d-1 Profil in der App (kaleb233/mcas-app-android#4), 3d-3 Standalone mit Backups
  (kaleb233/mcas-app-android#5; Server-Kern 3d-2: kaleb233/mcas-backend#16)
- [x] 3e – Abgleich (Plan freigegeben 24.12.2026; Spezifikation in der Roadmap des Servers):
  - [x] 3e-1 Server und `core` (kaleb233/mcas-backend#18)
  - [x] 3e-2 Abgleich mit Daten vom Server (kaleb233/mcas-app-android#8)
  - [x] 3e-3 Standalone-Daten zum Server mitnehmen (dieses Repo)
- [ ] 3f – Einfacher erfassen (Plan freigegeben 25.12.2026):
  - [x] 3f-1 Energie jeden Tag: Karte in „Heute“ und Erinnerung (kaleb233/mcas-app-android#9)
  - [x] 3f-2 Dauermedikation in Server, `core` und Web; Energie im Vorher/Nachher (kaleb233/mcas-backend#19)
  - [x] 3f-3 Dauermedikation in der App (kaleb233/mcas-app-android#10)
  - [x] 3f-4 „Alles wie immer“ in Server und Web (kaleb233/mcas-backend#21)
  - [x] 3f-5 „Alles wie immer“ in der App (kaleb233/mcas-app-android#11)
  - [x] 3f-6 Versuche in Server und Web (kaleb233/mcas-backend#22)
  - [x] 3f-7 Versuche in der App (dieses Repo)
