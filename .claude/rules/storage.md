---
paths:
  - "local/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/data/backup/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/data/Session.kt"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/backup/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/screens/BackupScreens.kt"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/{AppGraph,McasApplication}.kt"
  - "app/src/main/AndroidManifest.xml"
  - "app/proguard-rules.pro"
---

# Eigene Datenbank und Backups

- Standalone: gebündeltes SQLite (`androidx.sqlite:sqlite-bundled` 2.7.1; ABIs arm64-v8a, armeabi-v7a, x86_64) in
  `noBackupFilesDir/standalone/mcas.db`, Journal DELETE, eine Verbindung hinter einer Sperre. Backups über das Storage
  Access Framework (Datei von Hand, Ordner für die täglichen), täglich mit WorkManager 2.12 (startet nur bei Bedarf).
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
- WorkManager startet nur bei Bedarf: Das Manifest entfernt seinen Initializer, `McasApplication` liefert die
  Konfiguration mit eigener Factory; deshalb `-keepnames` für `BackupWorker` (gespeicherter Klassenname).
