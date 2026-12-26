---
paths:
  - "app/src/*/kotlin/io/github/kaleb233/mcas/data/reminder/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/today/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/screens/TodayScreen.kt"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/screens/UsualMealsScreen.kt"
  - "app/src/main/res/layout/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/{AppGraph,McasApplication,MainActivity}.kt"
  - "app/src/main/AndroidManifest.xml"
---

# Energie, Abendfrage und Erinnerung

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
- Benachrichtigung mit eigenem Inhalt (`RemoteViews`): Android zeichnet sie außerhalb der App. Farben als Ressourcen
  (`values`, `values-night`; `ReminderAndroidTest` vergleicht sie mit `EnergyColors`), Texte im Code setzen (`@string` im
  Layout nähme die Sprache des Handys statt der App), zugeklappt nur 48 dp hoch (kleinste Schrift in dp, sonst bei 200 %
  abgeschnitten). Robolectric rendert Androids echte Vorlage: `Notification.Builder.recoverBuilder(…).createBigContentView()`.
