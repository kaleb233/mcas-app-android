---
paths:
  - "local/**"
  - "client/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/sync/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/setup/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/screens/{Sync,Setup}Screens.kt"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/data/{Session,Connection,ServerLink,PairingStore,Connectivity}.kt"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/AppGraph.kt"
---

# Abgleich, Kopplung und Server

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
- **Kopplung:** Token nur an die gekoppelte Adresse (ein HTTP-Client je Adresse, nie Weiterleitungen folgen); ein
  401 (`device_revoked`/`unauthorized`) zeigt „Kopplung ungültig“ – nie still löschen. Links (`mcas://pair`) füllen
  nur das Formular; immer Bestätigungsseite, nie automatisch koppeln oder die Zertifikatsprüfung abschalten. Ein Link wartet, solange ein
  Formular offen ist (`isForm`, auch über ein Drehen des Handys hinweg), und ersetzt die Koppeln-Seite, von der aus die Kamera geöffnet wurde.
- Event-Stream: `Accept: text/event-stream, application/json` – sonst antwortet Ktor bei Fehlern mit 406 statt 401.
- `java.net.URI` liefert für Hostnamen mit `_` keinen Host: `ServerAddress.parse` liest dann die Authority selbst.
- `:client` ist reines JVM: Java-APIs, die Android fehlen, fallen nur über `lint` (`checkDependencies`) auf.
