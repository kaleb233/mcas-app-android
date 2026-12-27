---
paths:
  - "app/src/*/kotlin/io/github/kaleb233/mcas/data/reaction/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/reaction/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/today/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/screens/{QuickReaction,Today}Screen.kt"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/{Opening,AppGraph,MainActivity}.kt"
  - "app/src/main/res/layout/reaction_widget.xml"
  - "app/src/main/AndroidManifest.xml"
---

# Reaktion mit einem Tipp

- **Erst festhalten, dann fragen, dann speichern.** `QuickReactions` schreibt jeden Schritt in den `ReactionStore`, bevor etwas angezeigt oder
  gesendet wird; das Fenster wartet nie auf den Server. Ohne Grad gibt es keinen Eintrag, und nie nimmt die App einen an.
- **Nie doppelt:** Angelegt wird immer mit derselben ID und nach unklarem Ausgang mit genau demselben Inhalt (`sendRow`, ADR 0018). Was danach
  gesagt wird, ist eine Änderung (`amend`): erst lesen, dann nur ein fehlendes Ende und nur einen Grad ersetzen, den die Person sah oder selbst
  gesagt hat (`replaces` – jeder davon kann ohne Antwort angekommen sein). Alles andere kam von woanders und bleibt.
- `QuickReactionsTest` spielt zufällige Verläufe mit verlorenen Anfragen, verlorenen Antworten, Absagen, Neustarts und allem, was im Web dazwischen
  passiert, im Client-Modus und mit Abgleich; nach einer Änderung an der Logik mit `MCAS_HISTORIES=1400`, gern mit mehreren
  `MCAS_FIRST` (je eine gute Minute). Nach jedem Schritt
  müssen die Benachrichtigungen zum Speicher passen, mit Abgleich auch das eigene Tagebuch.
- Ein Tipp meint die Reaktion, die läuft (6 h, wie die Analyse eine ohne Ende rechnet), sonst beginnt er eine neue. **Das Handy kann sich irren:**
  Vielleicht ist sie im Web längst vorbei oder gelöscht, vielleicht läuft dort eine andere. Jeder solche Tipp bleibt deshalb mit dem Stand davor
  vermerkt (`again`), bis das Tagebuch für seine Uhrzeit Bescheid weiß (`QuickReaction.decided`). Am Ende steht es so da, als hätte das Handy es beim
  Tipp schon gewusst: Alles danach Gesagte gehört der Reaktion, die da lief, oder einer eigenen ab dem Tipp (`insteadOf`). Nur wer nach dem Tipp
  binnen zehn Minuten bloß „Vorbei“ sagt, beginnt keine.
- **Ohne Server:** Im Client-Modus wartet das Gesagte, bis das geklärt ist. **Mit Abgleich steht es sofort im eigenen Tagebuch**, denn dessen Regeln
  müssen von etwas Schwerem gleich wissen (Versuche stoppen). Was so vorausgeschrieben wurde und wie der Eintrag vorher aussah, merkt sich `Ahead`;
  gehörte es zu einer anderen Reaktion, nimmt der nächste Blick es zurück. Bescheid weiß da nur der Server, außer er hat von der Reaktion nie gehört
  (`SyncEngine.mayKnow`). Fragt der Abgleich nur wegen des Vorausgeschriebenen, beantwortet die App das selbst (`withdraw`). Hat die Person an dem Eintrag
  noch etwas anderes geändert oder vor dem Tipp gesagt, bleibt es ihre Frage – auch wenn sie dann mehr gefragt wird als nötig.
- Wann etwas gelöscht wurde, weiß nur das eigene Tagebuch (`LocalConnection.deletedAt`). Im Client-Modus zählt eine gelöschte Reaktion als vor dem
  Tipp gelöscht: Lieber kommt eine zu viel zurück, als dass ein Tipp verschwindet.
- Die Reihenfolge von Tipp und Aussage zählt `grades`, nie die Uhr: Die stellt das Netz auch einmal zurück. Ist nicht zu erkennen, welcher von zwei
  Graden zuletzt gesagt wurde, bleibt der schwerere (`told`).
- Hat der Tipp eine neue begonnen und das Handy hört erst danach von einer aus dem Web, die da schon lief, stellt nur das offene Fenster darauf um
  (`reconsider`), und nur solange noch nichts gesagt ist. Sonst ginge still ein Beginn verloren; zwei Einträge kann man zusammenlegen.
- Wer nach einem Tipp fragt, fragt mit dessen Uhrzeit (`find`, `say`, `sayOver`, `OpenSymptoms`, `EntryRoute` mit `tap`): Die Reaktion dazu kann in
  der Zwischenzeit eine andere geworden sein. Das Fenster schließt sich nie von selbst, solange es „112 wählen“ zeigt. Solange niemand weiß, zu
  welcher Reaktion Symptome gehören, werden sie ohne Reaktion zur Uhrzeit des Tipps eingetragen; `core` rechnet sie nach der Zeit dazu.
- `refresh` liest das Tagebuch nach jeder Änderung an Reaktionen und Symptomen, egal auf welcher Seite, nach jedem Abgleich und wenn die App
  sichtbar wird (`AppGraph`), nie im Hintergrund. Offene aus dem Web kennt das Handy damit auch, aber ohne Benachrichtigung.
- Alles, was den Speicher ändert, geht über `update`: Dort ziehen die Benachrichtigungen nach. Eine weggewischte kommt nur wieder, wenn sie etwas
  Neues sagt.
- „Neu koppeln“ nimmt mit, was noch nicht im Tagebuch steht oder ungeklärt ist (`pairAgain`, `carried`): Ein Beginn lässt sich nicht noch einmal
  herausfinden. Bewusstes Trennen vergisst alles, Löschen im Blatt auch die Tipps darauf (`deleted`).
- **Sperrbildschirm:** Das Fenster zeigt dort nichts von vorher (`old`), weder Uhrzeit noch Grad, auch nicht in der kurzen Meldung am Ende. Geht der
  Bildschirm aus, schließt es sich; nur der Weg zu 112 bleibt noch zehn Minuten. Benachrichtigungen haben eine öffentliche Fassung ohne Inhalt.
  Alles, was in die App führt, geht über `unlocked`.
- Die Kachel hält den Beginn selbst fest, bevor sie das Fenster öffnet. Ab Android 14 braucht `startActivityAndCollapse` einen `PendingIntent`;
  Robolectric kann nur den alten Weg, den neuen prüft `ReactionDeviceTest`.
- Das Menü am App-Symbol setzt `Shortcuts` beim Start, statt einer `shortcuts.xml`: Die liest das System ohne die Ressourcen der App, das Paket
  müsste also je Build ausgeschrieben darin stehen, sonst öffnet sich nichts.
- Android vergisst Benachrichtigungen beim Neustart und nach einem Update der App; `ReactionRestartReceiver` ist nur an, solange eine Reaktion läuft.
- Meldungen wegräumen immer nur nach der eigenen Nummer (`AndroidReactionNotifier.ID`, Erinnerung: 1), nie `cancelAll`.
- Texte des Knopfs setzt `ReactionWidget` im Code: Der Startbildschirm nähme sonst die Sprache des Handys statt der App.
