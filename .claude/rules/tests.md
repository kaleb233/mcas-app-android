---
paths:
  - "**/src/test/**"
  - "**/src/testFixtures/**"
  - "**/src/androidTest/**"
  - "**/src/integrationTest/**"
  - "scripts/**"
  - ".github/**"
  - "**/build.gradle.kts"
  - "gradle.properties"
---

# Tests, Emulatoren und CI

- Tests: JUnit 4 + Robolectric 4.18 (`@Config(sdk = [36])`, `@GraphicsMode(NATIVE)`) + Roborazzi 1.79. Die eigene
  Datenbank läuft in Unit-Tests auf echtem SQLite (Bibliothek des Rechners, siehe Stolpersteine) und je CI-Lauf auf
  Emulatoren mit Android 10 und 16 (`app/src/androidTest`: `StandaloneDeviceTest`, `SyncDeviceTest`, `ReminderDeviceTest`,
  `ReactionDeviceTest` – die beiden letzten tippen mit UI Automator auf Benachrichtigung und Kachel (`Screen`); Bilder davon als Artefakt
  `shade-android-…`). Abgleich: `core`s
  `SyncContract` auf diesem SQLite, `SyncEngineTest` mit `InProcessServer`, `:local:integrationTest` gegen den echten
  Server. `:app:appFlowTest` (`AppFlowTest`) bedient die ganze App: Navigation, Ansichten, ViewModels, SQLite. Update-Test
  (`scripts/update_test.py`, Emulator mit Android 16): vorige Version einrichten und etwas erfassen, diese darüber
  installieren – der Eintrag muss noch da sein und sich öffnen lassen.
- CI `.github/workflows/ci.yml`: `lint testDebugUnitTest :app:appFlowTest verifyRoborazziDebug :client:test :local:test
  :client:integrationTest :local:integrationTest assemblePreview`, danach `scripts/check_apk.py` (Migrationen, SQLite je
  ABI, 16-KB-Seiten), Vorschau-APK als Artefakt; Job `device` (Emulatoren API 29 und 36, x86_64) führt
  `connectedDebugAndroidTest` aus; Job `update` (Emulator API 36) baut die vorige Version (letztes Release, sonst `HEAD^1`) und diese und führt den
  Update-Test aus; Job `server-image` prüft beide `integrationTest` gegen `ghcr.io/kaleb233/mcas-backend:latest`; auf
  `main` signiertes Release `v0.1.N` (Tag + GitHub Release mit APK und SHA-256), nur nach `check`, `device` und `update`
  und nur mit dem Schlüssel des letzten Releases.
- Testmethoden, die einen Wert zurückgeben, überspringt JUnit – Screenshot-Tests liefern `Unit`.
- Robolectric-Qualifier mit Region (`de-rDE`, `en-rGB`): ohne Region beginnt die Woche am Sonntag und Datumsformate
  fallen auf US-Englisch zurück.
- Keine Zeitzonen- oder Uhrzeit-Abhängigkeit in Beispieldaten: alles hängt an `Samples.TODAY` (20.11.2026) und
  `Samples.ZONE`; Ansichten mit Uhrzeiten nehmen die Zone als Parameter.
- Coroutine-Tests: `backgroundScope` führt `advanceUntilIdle` nicht aus – App-Scope in Tests ist `TestScope.appScope()`
  (eigener SupervisorJob auf dem Test-Scheduler); `MainDispatcherRule` für `viewModelScope`.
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
- Testmethoden in `androidTest` ohne Leerzeichen: D8 lehnt solche Namen unter API 30 ab (minSdk 29) – deshalb läuft
  `ApiContract` (Backtick-Namen) nur auf der JVM.
- Der Update-Test bedient die vorige und diese Version über die Oberfläche. Ändert sich der Weg durch die Einrichtung
  oder das Blatt „Trinken“, muss `set_up()` in `scripts/update_test.py` vorübergehend beide Wege können; neue Texte
  allein stören nicht, umbenannte Schlüssel schon. `uiautomator dump` liefert auch Texte, die nie gezeichnet wurden:
  Ob die App lebt, zeigt erst eine Reaktion auf einen Tipp. Ein frisch gestarteter Emulator verschluckt Tipps (Meldung
  „… isn't responding“ über seinen Startbildschirm, Neustart der App für neue Systemfarben): Jeder Tipp geht über
  `tap(…, worked)`, das ihn wiederholt, bis der Bildschirm die Wirkung zeigt. Meldungen mit „Close app“ schließen (auch in
  `ReminderDeviceTest`) – nach „Wait“ kommen sie alle fünf Sekunden wieder.
- Baut ein Test selbst Activities mit Compose, lässt er am Ende den Haupt-Looper leerlaufen: Compose hat einen Dispatcher für die ganze JVM, und
  was dort hängen bleibt, hält ihn für alle folgenden Tests an (`MainActivityTest`).
- Robolectric startet die echte `McasApplication` mit: Ihr Graph läuft nebenher und räumt z. B. Benachrichtigungen weg. Tests
  mit Androids `NotificationManager` beenden zuerst `app.graph.appScope`. `preferencesDataStore` gibt es je Prozess nur
  einmal, über alle Testklassen hinweg – Speicher-Tests bekommen eine eigene Datei (`ReminderStoreTest`).
- Ein Eingabefeld in einem Dialog, der so groß ist wie sein Inhalt (`AlertDialog`, also auch die Suchauswahl), lässt Robolectric
  nie zur Ruhe kommen („Compose did not get idle“). `AppFlowTest` geht deshalb an der Auswahl vorbei; die Blätter der App sind
  bildschirmgroße Dialoge und nicht betroffen.
- Setzt ein Test in `AppFlowTest` selbst einen Compose-Zustand (`openToday`), danach `Snapshot.sendApplyNotifications()`: Liefen
  in derselben JVM schon andere Tests, merkt es sonst niemand.
- Endet ein Test in `AppFlowTest`, räumt Android die offenen Ansichten in wechselnder Reihenfolge ab, und eine Seite lädt dabei
  vielleicht noch einmal nach. `InProcessServer` ist deshalb nach `close()` nicht erreichbar, statt irgendwie zu scheitern. Ein
  Test, der nur manchmal scheitert, fällt mit acht Kopien von sich selbst in einem Lauf auf.
