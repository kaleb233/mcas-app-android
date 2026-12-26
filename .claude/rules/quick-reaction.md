---
paths:
  - "app/src/*/kotlin/io/github/kaleb233/mcas/data/reaction/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/reaction/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/today/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/screens/{QuickReaction,Today}Screen.kt"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/{Opening,AppGraph,MainActivity}.kt"
  - "app/src/main/res/xml/shortcuts.xml"
  - "app/src/main/res/layout/reaction_widget.xml"
  - "app/src/main/AndroidManifest.xml"
---

# Reaktion mit einem Tipp

- **Erst festhalten, dann fragen, dann speichern.** `QuickReactions` schreibt jeden Schritt in den `ReactionStore`, bevor etwas angezeigt oder
  gesendet wird; das Fenster wartet nie auf den Server. Ohne Grad gibt es keinen Eintrag, und nie nimmt die App einen an.
- **Nie doppelt:** Angelegt wird immer mit derselben ID und nach unklarem Ausgang mit genau demselben Inhalt (`sendRow`, ADR 0018). Was danach
  gesagt wird, ist eine Änderung (`amend`): erst lesen, dann nur ein fehlendes Ende und nur einen Grad ersetzen, den die Person sah oder selbst
  gesagt hat (`replaces` – jeder davon kann ohne Antwort angekommen sein). Alles andere kam von woanders und bleibt.
- `QuickReactionsTest` spielt zufällige Verläufe mit verlorenen Anfragen, verlorenen Antworten und Neustarts; nach einer Änderung an der Logik
  mit `MCAS_HISTORIES=4000`.
- Ein Tipp meint die Reaktion, die läuft (6 h, wie die Analyse eine ohne Ende rechnet), sonst beginnt er eine neue. Offene aus dem Web kennt das
  Handy, sobald „Heute“ geladen hat (`learn`), aber ohne Benachrichtigung.
- **Sperrbildschirm:** Das Fenster zeigt dort nichts, was vorher gespeichert war, weder Uhrzeit noch Grad; Benachrichtigungen haben eine öffentliche
  Fassung ohne Inhalt. Alles, was in die App führt, geht über `unlocked`.
- Die Kachel hält den Beginn selbst fest, bevor sie das Fenster öffnet: Bis Android 13 verlangt das System vorher das Entsperren. Ab Android 14
  braucht `startActivityAndCollapse` einen `PendingIntent`; Robolectric kann nur den alten Weg, den neuen prüft `ReactionDeviceTest`.
- `shortcuts.xml` nennt das Paket dieses Builds über `@string/application_id` (`resValues` in `app/build.gradle.kts`), sonst öffnete die Vorschau die
  Release-App.
- Meldungen wegräumen immer nur nach der eigenen Nummer (`AndroidReactionNotifier.ID`, Erinnerung: 1), nie `cancelAll`.
- Texte des Knopfs setzt `ReactionWidget` im Code: Der Startbildschirm nähme sonst die Sprache des Handys statt der App.
