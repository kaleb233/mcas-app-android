# Aufbau der App

Was in welcher Datei liegt. Die Kurzfassung steht in `CLAUDE.md`.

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
│                           EnergyTap, EveningYes), ReminderStore, ReminderAndroid (AlarmManager, Empfänger,
│                           WorkManager-Wiederholung)
├── Opening.kt              wohin die App von außen geöffnet wird: Heute, Symptome einer Reaktion, neuer Eintrag, Notfallausweis
├── data/reaction/          QuickReaction (was das Handy über eine Reaktion weiß, und welche ein Tipp meinte: reine Funktionen), QuickReactions
│                           (Reaktion mit einem Tipp: erst festhalten, dann fragen, dann speichern), ReactionStore, ReactionNotification
│                           (mit Empfängern für „Vorbei“ und für Neustart oder Update)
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
├── ui/history/             Monat aus /api/days (ab dem Vortag), Tagesauswahl, „Tag öffnen“ setzt das Heute-ViewModel; Curves (Reihen und Mittel aus
│                           den Tagen, reine Funktionen), Scale (runde Skalen), CurvesViewModel (Zeitraum, gewählter Tag)
├── ui/reaction/            das Fenster nach dem Tipp (QuickReactionActivity mit ViewModel), ReactionTile, ReactionWidget, Shortcuts (App-Symbol)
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
└── ui/screens/             Setup, Koppeln, Heute, Verlauf (Kalender, Kurven), Reaktionen, Reaktion, Kataloge, Notfallausweis, Profil,
                            Mehr, Übliche Mahlzeiten, QuickReactionScreen, Lizenzen, BackupScreens (Standalone-Einrichtung, Daten, nicht lesbar), SyncScreens
                            (Vereinen, Laden, Abgleich, Klären), StandingScreens (Dauermedikation, Seite eines Medikaments), TrialScreens
app/src/main/res/layout/    die Benachrichtigung der Erinnerung und der Knopf für den Startbildschirm (RemoteViews; Farben in values/, values-night/)
app/src/main/res/xml/       reaction_widget, Netz, Sprachen, Datensicherung
app/src/test/kotlin/…       Fakes (testGraph, standaloneGraph, syncGraph), BackupFakes, ReminderFakes, ReactionFakes, ScreenshotTest
                            (Matrix), Variant, preview/Samples (synthetische DTOs), MainActivityTest (erstes Bild),
                            AppFlowTest (die ganze App, eigener Task), StringsTest, LabelsTest, ViewModel-, Entwurfs-,
                            Speicher-, Sitzungs-, Abgleich- und Backup-Tests; androidx/sqlite/SQLiteException (Test-Ersatz)
app/src/androidTest/kotlin/…  StandaloneDeviceTest, SyncDeviceTest, ReminderDeviceTest, ReactionDeviceTest, Screen (nur auf den CI-Emulatoren)
app/src/test/screenshots/   Referenzbilder <ansicht>/<variante>.png
designsystem/…/designsystem/{theme, component, icon, catalog}   component/Charts: Balken, Linien, Zellen und Spannen auf gemeinsamer Achse
backend/                    Git-Submodul kaleb233/mcas-backend (core)
docs/design.md, docs/design/*.jpg   Gestaltung und Kontaktbögen
scripts/contact_sheets.py   Kontaktbögen aus den Referenzbildern (Pillow)
scripts/check_apk.py        APK-Prüfung: Migrationen, SQLite je ABI, 16-KB-Ausrichtung der nativen Bibliotheken
scripts/update_test.py      Update-Test im Emulator über die Oberfläche (R8-Build, Texte aus strings.xml je Version)
LICENSES/                   Figtree (OFL 1.1), Tabler Icons (MIT)
```
