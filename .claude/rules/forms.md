---
paths:
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/{entry,catalog,profile,card,reactions,components,trials,standing}/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/data/Writes.kt"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/screens/{Catalog,Profile,EmergencyCard,Reaction,Reactions}Screen.kt"
---

# Blätter, Speichern, Kataloge und Profil

- **Sicheres Speichern (ADR 0018):** neue Zeilen bekommen Client-ID und `createdAt` beim Öffnen des Blatts; jede
  Zeile wird **vor** dem Senden als `Unknown` mit dem exakten JSON im `SavedStateHandle` vermerkt (`RowBook`); bei
  unklarem Ausgang (`Problem.outcomeUnknown`) nur dieselben Daten erneut senden (Blatt gesperrt), bis der Server antwortet – nach
  einem Löschen ohne Antwort wiederholt „Erneut senden“ das Löschen, nach einem nebenbei angelegten Katalog-Eintrag diesen; Änderungen mit `baseRev`, Merge-Header und Bearbeitungszeit;
  Speichern läuft im App-Scope weiter, auch wenn das Blatt schließt. Gilt auch für Kataloge und den Verdacht im
  Reaktions-Detail.
- Ein Blatt kann jederzeit verschwinden (Zurück-Geste, anderer Tab): `onCleared` setzt `done` und ruft `graph.sheetLeft(…)`.
  Sonst erfährt niemand, dass ein noch laufendes Speichern gescheitert ist, und die Seite darunter zeigt Altes.
- Meldungen stehen oben im Blatt: Jedes Blatt nennt sie auch als `SheetSurface(attention = …)`, dann springt es dorthin.
- Zweistufig löschen: `ConfirmDeleteButton` fragt selbst nach. Merkt sich auch das ViewModel die Rückfrage, bekommt der Knopf
  `confirming` **und** `onAsk`, sonst muss man dreimal tippen.
- **Kataloge:** Verträglichkeit setzt nur der Mensch (Vorgabe `UNKNOWN`); Löschen zweistufig, `in_use` → „Archivieren“
  anbieten, nie still archivieren. Symptom-Tags (`SYMPTOM`) sind nie Verdacht.
- **Profil** (ADR 0015): alles trägt der Mensch ein; aus dem Katalog nur Namen übernehmen (Notfall-Medikamente nie mit
  Dosis, „meiden“-Lebensmittel nie als schwer); Grenzen nur aus `Rules.Profile`. Angefangene Zeilen ohne Pflichtfeld
  markieren statt still verwerfen. Gespeichertes Profil meldet `Notice.ProfileSaved` (der Ausweis lädt neu – eigene
  Änderungen kommen nicht als Live-Ereignis zurück).
- **Notfallausweis im Client-Modus nur online** (Entscheidung 30.11.2026): bei jedem Öffnen laden, nichts speichern,
  nichts kürzen. Mit eigener Datenbank (Standalone, Abgleich) kommt er von dort (offline).
