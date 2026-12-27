# MCAS Tracker – Android

Native Android-App zum [MCAS Tracker Server](https://github.com/kaleb233/mcas-backend): Symptome, Reaktionen,
Mahlzeiten und Messungen unterwegs erfassen. Drei Modi, die man bei der Einrichtung wählt:

- **Client** – redet nur mit dem eigenen MCAS-Server (Phase 3c)
- **Standalone** – eigene Datenbank auf dem Handy, ganz ohne Server, mit täglichen Backups (Phase 3d)
- **Standalone + Sync** – eigene Datenbank, gleicht mit dem Server ab (Phase 3e)

Kein Medizinprodukt. Bei Anzeichen einer Anaphylaxie sofort 112 anrufen.

## Stand

**Phase 3g – Sehen, was war, und festhalten, wann es losgeht.** Die App arbeitet mit dem eigenen MCAS-Server (Client-Modus: alles über dessen REST-API, auf
dem Handy liegen nur Einstellungen, der Geräte-Schlüssel, die Namen der üblichen Mahlzeiten, Reaktionen, die noch
laufen, und Antworten, die noch auf den Server warten), ganz ohne Server mit einer eigenen Datenbank (Standalone) oder mit beidem (Abgleich). Alle Modi rechnen mit demselben Code: Prüfregeln, Speichern, Tagesansichten,
Reaktionen und die Regeln des Abgleichs kommen aus dem Modul `core` des Servers. Seit **Phase 3f – Einfacher erfassen** reicht ein
Tipp am Tag für die Energie, die Dauermedikation zählt ohne Eintragen, und die Abendfrage „Sonst alles wie immer?“ trägt übliche
Mahlzeiten ein. Phase 3g zeigt, was daraus wird, zuerst als Kurven im Verlauf. Plan und Entscheidungen:
[Roadmap des Servers](https://github.com/kaleb233/mcas-backend/blob/main/docs/roadmap.md), Phase 3,
[ADR 0021](https://github.com/kaleb233/mcas-backend/blob/main/docs/adr/0021-standalone-core.md) (Standalone),
[ADR 0022](https://github.com/kaleb233/mcas-backend/blob/main/docs/adr/0022-sync.md) (Abgleich),
[ADR 0023](https://github.com/kaleb233/mcas-backend/blob/main/docs/adr/0023-standing-medication.md) (Dauermedikation),
[ADR 0024](https://github.com/kaleb233/mcas-backend/blob/main/docs/adr/0024-evening-answer-usual-meals.md) (Alles wie immer) und
[ADR 0025](https://github.com/kaleb233/mcas-backend/blob/main/docs/adr/0025-trials.md) (Versuche). Gestaltung:
[docs/design.md](docs/design.md), Kontaktbögen aller Ansichten in [docs/design/](docs/design).

### Energie jeden Tag

Ein Wert je Tag, auch wenn sonst nichts zu erfassen ist: Nur so bleiben auch die guten Tage im Bild. In jedem Modus gleich.

- **Oben in „Heute“** steht die Skala −3 … +3, solange der Wert für heute fehlt, darunter „Noch offen“ für die letzten
  drei Tage. Ein Tipp speichert. Weiter zurück fragt die App nicht, weil man sich dann kaum noch zuverlässig erinnert, und
  auch nicht nach Tagen, bevor das Tagebuch in Gebrauch war.
- **Erinnerung:** *Mehr → Erinnerung* einschalten und eine Uhrzeit wählen (Vorgabe 21:00). Fehlt der Wert dann noch, fragt
  eine Benachrichtigung mit derselben Skala; ein Tipp darauf speichert, ohne die App zu öffnen, und fragt gleich weiter (nächster
  Abschnitt). Einen Vertipper ändert man in „Heute“. Ohne Antwort kommt sie am nächsten Morgen um 9 Uhr noch einmal. Ab Android 13
  fragt das Handy beim Einschalten, ob die App Benachrichtigungen zeigen darf.
- **Nie still überschrieben:** Steht für den Tag schon ein anderer Wert (etwa aus dem Web), bleibt er, und die App sagt es.
- **Ohne Verbindung im Client-Modus** bleibt der Wert auf dem Handy und wird gespeichert, sobald der Server erreichbar ist.
  Nur die Energie und die Abendantwort gehen dort offline. Mit Abgleich geht die Antwort aus der Benachrichtigung sofort an den Server.
- **Im Hintergrund** macht die App dafür zur Erinnerungszeit eine Abfrage beim Server (steht der Wert schon da?) und sendet
  die Antwort. Sonst redet sie weiterhin nur mit ihm, solange sie offen ist.
- **Sperrbildschirm:** Verbirgt das Handy dort private Inhalte, steht nur „Tageseintrag“; den Namen der App zeigt Android
  immer. Zeigt das Handy alle Inhalte, ist auch die Skala zu sehen.
- **Pünktlichkeit:** Android stellt die Erinnerung ohne besondere Berechtigung zu, meist in den ersten zehn Minuten, bei
  schlafendem Handy bis zu einer Stunde und im Stromsparmodus auch später.

### Alles wie immer

Nach der Energie eine zweite Frage: „Sonst alles wie immer?“ Gemeint sind Durst, die letzte Nacht und Beschwerden, verglichen mit den
eigenen üblichen Tagen. So zählen auch die ruhigen Tage, die sonst niemand aufschreibt, und was sich beim Essen von Tag zu Tag gleicht,
steht trotzdem im Tagebuch.

- **In der Benachrichtigung:** „Ja“ speichert und trägt die üblichen Mahlzeiten ein, deren Uhrzeit vorbei ist; aufgeklappt steht dabei,
  welche. „Nein“ öffnet die App mit „Was war anders?“: nur antippen, was anders war.
- **In „Heute“** steht die Frage ab 17 Uhr, oder ab der Uhrzeit der Erinnerung, wenn die früher ist, und für die letzten drei Tage unter
  „Noch offen“. Für andere Tage geht es im Check-in. Eine Antwort lässt sich ändern und löschen. **Ohne Antwort nimmt die App nichts an.**
- **Übliche Mahlzeiten:** *Mehr → Übliche Mahlzeiten → Mahlzeit merken*, oder im Blatt einer eingetragenen Mahlzeit „Als übliche Mahlzeit
  merken“. In „Heute“ trägt ein Tipp eine davon ein, „Ändern“ öffnet den Eintrag. Es werden normale Mahlzeiten daraus.
- **Nie doppelt:** Steht um diese Zeit schon eine Mahlzeit im Tagebuch, trägt „Ja“ dafür nichts ein. Was man aus dem Tag löscht, gilt als
  nicht gegessen.
- **Ohne Verbindung** wartet die Antwort wie die Energie. Steht inzwischen eine andere da, etwa aus dem Web, bleibt die, und die App
  sagt es. Eine Antwort zählt immer als Ganzes, mit ihren Mahlzeiten: Zwei verschiedene werden nie gemischt.
- **Server-Version:** Client-Modus und Abgleich brauchen dafür einen Server ab API-Revision 5. Im Client-Modus mit älterem Server bleibt
  es bei der Energie.

### Dauermedikation

Was man regelmäßig nimmt, richtet man einmal ein. Danach zählt es jeden Tag als genommen, und eingetragen wird nur, was
anders war. In jedem Modus gleich, auch ohne Verbindung (außer im Client-Modus).

- **Einrichten:** *Mehr → Dauermedikation → Dauermedikation einrichten*: Medikament, seit wann, Dosis, Uhrzeiten und Rhythmus
  (jeden Tag oder alle n Tage). Als Beginn den echten Tag nehmen, auch wenn er lange her ist: Danach richtet sich
  „Vorher/Nachher“ in der Web-App. Ohne Eintragen zählt es ab heute, auch was heute schon fällig war; was heute schon eingetragen
  ist, zählt nicht doppelt, und frühere Tage bleiben, wie sie erfasst sind.
- **Im Tagesverlauf** von „Heute“ steht jede Einnahme an ihrer Uhrzeit, ohne dass ein Eintrag entsteht. Grau heißt: kommt noch und zählt
  dann von selbst. War etwas anders, antippen und „ausgelassen“ oder „andere Dosis“ wählen, auch für frühere Tage; heute lässt sie sich dort
  auch pausieren. Was nur mit Eintrag zählt, steht mit da, bis es eingetragen ist, mit „Ohne Eintragen zählen …“.
- **Ändern:** Der Schalter gilt ab jetzt. „Pausieren …“ geht bis zu einem Tag (danach läuft es von selbst weiter) oder bis auf
  Weiteres, „Dosis oder Zeiten ändern“ für immer oder nur für eine Weile. Beendetes bleibt im Verlauf stehen; Löschen ist nur
  für falsch Angelegtes. Eine Dosis schlägt die App nie vor: Änderungen mit Ärztin/Arzt besprechen.
- **Zusätzlich genommen?** Wer ein Medikament einträgt, das um diese Zeit schon von selbst zählt, sieht das im Blatt.
- **Notfallausweis, Verlauf und Vorgeschichte einer Reaktion** kennen die Dauermedikation. Hervorgehoben wird, was ausgelassen
  oder anders dosiert wurde.
- **Grenze:** Die App nimmt an, dass genommen wurde, was eingerichtet ist. Vergessenes stimmt nur, wenn man es antippt.
- **Server-Version:** Client-Modus und Abgleich brauchen dafür einen Server ab API-Revision 4 (Version 0.0.19).

### Versuche

Ein paar Tage etwas anders machen und danach sehen, ob diese Tage anders waren als sonst. In jedem Modus gleich, auch ohne
Verbindung (außer im Client-Modus).

- **Starten:** *Mehr → Versuche → Versuch starten*: ein Lebensmittel, ein neues Mittel, eine andere Dosis, ein Mittel weglassen oder
  etwas im Alltag, dazu ab wann und wie lange. Vergangenes lässt sich nachtragen.
- **In „Heute“** zählt er jeden Tag von selbst. Getippt wird nur „Heute nicht“ oder „Beenden …“. Beenden wirkt ab jetzt: Was heute noch
  kommt, ist wieder wie sonst.
- **Das Ergebnis** vergleicht Energie, Durst, Nacht und Beschwerden mit den zwei Wochen davor und danach, gemessen daran, wie stark die
  eigenen Tage sonst schwanken. Dafür braucht es rund neun Wochen lang die Energie und die Abendfrage; vorher stehen dort nur Zahlen.
- **Das Urteil setzt nur der Mensch.** In den Katalog kommt es erst mit „Als Status übernehmen“.
- **Wiederholen:** „Noch einmal versuchen“ rechnet alle Versuche mit derselben Sache zusammen. Zwei kurze zeigen mehr als ein langer.
- **Mit einem Medikament** steht der Versuch neben der Dauermedikation. Die bleibt, wie sie ist, und gilt danach wieder.
- **Nach einer schweren Reaktion** (ab Grad 3 oder mit Atemwegen oder Kreislauf) steht dort „Abbrechen und mit Ärztin/Arzt besprechen“.
  Ein neuer Versuch damit verlangt eine Bestätigung, ein geplanter beginnt nicht und sagt, warum. Die App schlägt nie vor, was zu versuchen ist, und
  nie eine Dosis.
- **Grenzen:** Ein einzelner Versuch übersieht mehr, als er findet; „kein klarer Unterschied“ heißt noch nicht, dass man etwas verträgt.
  Gesagt wird, dass diese Tage anders waren, nie warum.
- **Server-Version:** Client-Modus und Abgleich brauchen dafür einen Server ab API-Revision 6.

### Abgleich

- **Einrichtung:** „Auf dem Handy, mit dem Server abgleichen“ wählen und koppeln, oder im Client-Modus *Mehr → Daten
  auch auf dem Handy speichern*. Die App lädt zuerst alles in eine neue Datei; bis das fertig ist, ändert sich nichts.
  Bricht das Laden ab, geht es mit „Erneut versuchen“ weiter – oder vorerst nur online.
- **Aus dem Standalone-Modus:** *Mehr → Mit Server abgleichen* und koppeln (oder den Link `mcas://pair` öffnen). Danach zeigt
  eine Seite, was auf dem Handy und was auf dem Server ist und an wie vielen Tagen beide Einträge haben. **Vereint wird erst mit
  „Jetzt vereinen“**; bis dahin bleibt alles wie bisher, auch über einen Neustart hinweg.
  - Danach haben beide dieselben Einträge. Gleich benannte Lebensmittel, Medikamente und Tags werden eins; wo sich beide
    widersprechen, fragt die App. Einträge vergleicht sie nicht: Was in App und Web getrennt erfasst wurde, steht danach zweimal da.
  - Bricht der erste Abgleich ab, geht er beim nächsten Öffnen dort weiter, ohne Doppel. Die App lässt sich dabei benutzen.
  - Der Stand davor bleibt auf dem Handy, der Server legt vorher selbst ein Backup an.
  - Wer nach „Ohne Server weiter“ ein Backup einspielt und später wieder verbindet, wird bei allem gefragt, was sich unterscheidet, auch bei
    Gelöschtem und Geleertem. Ein Backup aus der Zeit vor dem ersten Vereinen zählt dabei wie beim ersten Mal: Leere Felder werden ergänzt.
- **Was aufs Handy kommt:** alles, was die App zeigt – Tagebuch, Reaktionen, Kataloge, Vitalwerte, Profil, Dauermedikation und
  Versuche. Labor, Austeste, Stehtests und Dokumente bleiben auf dem Server.
- **Wann abgeglichen wird:** nur solange die App offen ist – beim Öffnen, eine Sekunde nach dem Speichern, bei
  Änderungen im Web, sobald das Netz zurück ist und beim Verlassen der App; von Hand mit *Mehr → Abgleich → Jetzt
  abgleichen*. Offline Erfasstes liegt bis dahin nur auf dem Handy; „Heute“ erinnert nach drei Tagen.
- **Fragen statt raten:** Haben Handy und Server dasselbe verschieden geändert, bleibt jede Seite bei ihrem Stand, bis
  man unter *Abgleich klären* entscheidet – je Eintrag oder für alle auf einmal. Gefragt wird auch, wenn eine Seite
  etwas gelöscht hat, das die andere geändert hat oder noch benutzt, und wenn der Server einen Eintrag ablehnt. Alles
  andere läuft weiter. Änderungen an verschiedenen Feldern kommen ohne Frage zusammen.
- **Server aus einem Backup wiederhergestellt:** Der Abgleich hält an, bis man wählt: „Zusammenführen“ (was dem Server
  fehlt, kommt vom Handy zurück) oder „Stand des Servers übernehmen“ (das Handy lädt neu, sein Stand bleibt als
  vorheriger Stand).
- **Kopplung verloren:** Die Daten bleiben auf dem Handy und alles geht weiter; „Neu koppeln“ setzt den Abgleich fort.
- **Beenden:** „Nur noch online arbeiten“ löscht die Daten auf dem Handy (vorher steht dort, wie viele Änderungen noch
  nicht auf dem Server sind). „Ohne Server weiter“ trennt die Kopplung und behält sie; danach ist die App im Standalone-Modus.
  Wieder verbinden geht wie von dort: Hat der Server die Daten noch, macht der Abgleich da weiter, wo beide sich getrennt haben.
  Bei einem anderen Server wird alles neu verglichen. „Vorherigen Stand zurückholen“ geht erst nach dem Trennen.
- **Backups** gehen wie im Standalone-Modus, aber ohne Erinnerung in „Heute“. Einspielen gibt es mit Abgleich nicht,
  weil gleich darauf wieder der Stand des Servers käme – zurück geht es mit einem Server-Backup in der Web-App.
- **Schutz:** Die Gesundheitsdaten liegen dann auch auf dem Handy, geschützt wie alles dort mit der Displaysperre.
  „Trennen“ in der Web-App beendet den Abgleich, löscht aber nichts auf dem Handy.
- **Server-Version:** Der Abgleich braucht einen MCAS-Server ab API-Revision 6. Ist der Server älter, steht
  in „Heute“ „Server zu alt“; Erfasstes bleibt so lange auf dem Handy und geht danach hinaus.

### Standalone

- **Einrichtung:** „Nur auf diesem Handy“ wählen, dann neu beginnen oder ein Backup einspielen, dann einen Ordner für
  die täglichen Backups wählen (oder später). Android erlaubt weder das Hauptverzeichnis des Speichers noch „Download“
  selbst – also einen eigenen Ordner anlegen, z. B. „MCAS-Backups“ unter „Dokumente“; auch der Ordner einer
  Cloud-App geht, wenn sie Ordner anbietet.
- **Backups** sind normale SQLite-Dateien ohne Passwort (`mcas-JJJJ-MM-TT-HHMM-manual.db` bzw. `-auto.db`). Sie
  enthalten die Gesundheitsdaten unverschlüsselt, auch frühere Stände – sicher aufbewahren. Von Hand speichert
  *Mehr → Backups und Daten → Backup jetzt speichern* an einen frei wählbaren Ort; die App liest die Datei danach
  zurück und vergleicht sie. Täglich schreibt die App ein Backup in den gewählten Ordner (bei genug Akku und
  Speicher) und löscht automatische Backups nach 7, 14 oder 30 Tagen; die drei neuesten bleiben immer, Backups von
  Hand und fremde Dateien fasst sie nie an.
- **Warnung:** „Heute“ erinnert, wenn das letzte Backup älter als drei Tage ist (oder es noch keins gibt). Schlägt das
  tägliche Backup fehl, zeigt *Mehr* „Backup fehlgeschlagen“ und *Backups und Daten* den Grund (Speicherort nicht
  erreichbar, Speicher voll, Schreibfehler); erneutes Wählen des Ordners behebt eine verlorene Berechtigung.
- **Einspielen:** Die App prüft eine gewählte Datei, bevor sich etwas ändert (Kennung, Version, Unversehrtheit,
  Verweise, Aufbau), und zeigt Stand und Anzahl der Einträge. Erst nach der Bestätigung ersetzt das Backup die Daten;
  der Stand davor bleibt auf dem Handy und lässt sich mit „Vorherigen Stand zurückholen“ wiederherstellen.
- **Daten beschädigt:** Lässt sich die Datenbank nicht öffnen, löscht die App nichts. Sie bietet an, ein Backup
  einzuspielen, die Datei zu sichern (z. B. um Hilfe zu holen) oder – zweistufig – zu löschen und neu zu beginnen.
- **Modus wechseln:** Zum Abgleich nimmt man die Daten mit (*Mehr → Mit Server abgleichen*, siehe oben). Von vorn geht es mit
  *Backups und Daten → Alle Daten löschen*, vorher ein Backup speichern. Android-Cloud-Backup bleibt aus.
- **Notfallausweis, Profil und Dauermedikation** kommen im Standalone-Modus aus der Datenbank auf dem Handy. Wer die
  Medikamente bisher unter „Weitere Hinweise“ im Profil stehen hat, richtet sie jetzt als Dauermedikation ein und löscht sie
  dort, sonst stehen sie doppelt auf dem Ausweis.

### Client-Modus

- **Koppeln:** In der Web-App unter *Einstellungen → Geräte → Gerät koppeln* einen Code erzeugen. In der App den
  QR-Code mit der Kamera-App scannen (sie öffnet den Link `mcas://pair` in dieser App) oder Adresse und Code von Hand
  eingeben. Die App zeigt zuerst, welcher Server antwortet; erst „Koppeln“ löst den Code ein.
- **HTTP und HTTPS:** Beides geht. Selbst installierte Zertifikate (eigene CA) gelten als vertrauenswürdig; für
  selbst signierte lässt sich die Prüfung je Server ausschalten. HTTP und „Zertifikat nicht prüfen“ zeigen eine
  Warnung – im fremden Netz könnte jemand mitlesen.
- **Erfassen:** alle acht Arten (Trinken, Mahlzeit, Medikament, Tag, Nacht, Symptom, Reaktion, Vitals) anlegen,
  ändern und löschen, Check-in Feld für Feld, Live-Aktualisierung bei Änderungen im Web.
- **Sicheres Speichern:** Jeder Eintrag bekommt beim Öffnen des Blatts eine eigene ID. Bricht die Verbindung ab,
  bevor die Antwort kommt, schickt „Erneut senden“ genau dieselben Daten noch einmal – doppelt wird nichts
  gespeichert. Gleichzeitige Änderungen im Web werden feldweise zusammengeführt, die App nennt die betroffenen Felder.
- **Verlauf:** Monatskalender mit Energie je Tag und Reaktions-Punkt; ein Tag öffnet sich in „Heute“. Unter **Kurven** stehen die Tage
  nebeneinander, für 4 Wochen, 3 Monate oder ein Jahr: Energie mit 7-Tage-Mittel, die Antworten vom Abend, Reaktionen mit Grad, Aufwachen,
  Trinken, Gewicht, Urin, Ruhepuls und Blutdruck, jeweils nur, wenn es eingetragen ist. Darüber steht, was anders war: Versuche und geänderte
  Medikamente. Ein Tipp auf einen Tag markiert ihn in jeder Kurve. Die Kurven zeigen nur und deuten nichts; Lücken bleiben Lücken.
- **Reaktion mit einem Tipp:** eine Kachel in den Schnelleinstellungen, ein Knopf auf dem Startbildschirm oder ein langer Druck aufs
  App-Symbol (*Mehr → Reaktion mit einem Tipp* bietet sie an). Der Beginn ist mit dem Tipp festgehalten, auch ohne Verbindung. Danach fragt ein
  kleines Fenster nur noch „Wie stark?“, auch über dem Sperrbildschirm. Bei Grad 4 führt es sofort zu 112 und zum
  Notfallausweis. Solange die Reaktion läuft, steht sie in den Benachrichtigungen und oben in „Heute“, mit „Vorbei“ und „Was war dabei?“ für die
  Symptome, die häufigsten zuerst. Ohne Grad entsteht kein Eintrag: „Heute“ fragt noch drei Tage lang nach, die App nimmt nie selbst einen
  an. Was die Person gesagt hat, liegt auf dem Handy, bis es im Tagebuch steht, und wird nie doppelt eingetragen; mit Abgleich steht es sofort im
  Tagebuch auf dem Handy, auch ohne Verbindung.
- **Reaktionen:** Liste (90 Tage, 1 Jahr, alles) und Detail mit Symptomen, Medikamenten und der Vorgeschichte der
  24/48/72 Stunden davor. Lebensmittel und Tags dort antippen markiert sie als Verdacht – nur der Mensch entscheidet.
  Ab Grad 3 oder bei Atemwegen/Kreislauf steht „Mit Ärztin/Arzt besprechen“, ab Grad 3 das Notfall-Labor, bei Grad 4
  der Hinweis auf 112.
- **Kataloge:** Lebensmittel, Medikamente, Tags, Behälter und Symptome anlegen, ändern, archivieren und löschen. Was
  noch verwendet wird, lässt sich nicht löschen – die App bietet dann „Archivieren“ an. Die Verträglichkeit eines
  Lebensmittels setzt nur der Mensch.
- **Notfallausweis:** Profil, laufende Dauermedikation und Hilfsstoffe aus dem Katalog, ungekürzt – im Client-Modus nur
  online (er wird bei jedem Öffnen vom Server geladen, nichts liegt auf dem Handy), mit Abgleich auch offline.
  Telefonnummern öffnen die Telefon-App.
- **Profil:** Grundlage von Notfallausweis und Arztbericht, in der App (*Mehr → Profil* oder der Stift im Ausweis)
  wie in der Web-App auszufüllen: Person, Diagnosen, Notfallmedikation, Notfallplan, Unverträglichkeiten, Narkose,
  Kontakte, Ärztinnen und Ärzte, Hinweise. Alles trägt der Mensch ein; aus dem Katalog lassen sich nur Namen
  übernehmen (Notfall-Medikamente ohne Dosis, „meiden“-Lebensmittel als Unverträglichkeit). Gespeichert wird wie bei
  Einträgen sicher: ohne Antwort ist das Formular gesperrt, und „Erneut senden“ schickt dieselben Daten.
- **Server-Version:** Die App braucht einen MCAS-Server ab API-Revision 2 (Server-Version mit Phase 3c-0), für die
  Dauermedikation ab Revision 4 (0.0.19), für Abendfrage und übliche Mahlzeiten ab Revision 5.

## Bauen

Die App bindet das Server-Repo als Git-Submodul `backend/` ein und baut daraus das gemeinsame Modul `core` (DTOs,
Endpunkte, Regeln, Speichern, Migrationen) per Composite Build mit. Module: `:app` (Ansichten, ViewModels, Daten),
`:designsystem`, `:client` (API-Client des Servers) und `:local` (die Datenbank auf dem Handy mit gebündeltem SQLite,
`LocalApi`, Backups, Abgleich).

```bash
git clone --recurse-submodules https://github.com/kaleb233/mcas-app-android
```

```bash
./gradlew lint testDebugUnitTest :app:appFlowTest verifyRoborazziDebug :client:test :local:test :client:integrationTest :local:integrationTest assemblePreview
```

`:client:integrationTest` startet den Server aus dem Submodul auf der JVM (ohne Docker) und prüft Koppeln,
Speichern, Wiederholen, Zusammenführen, Live-Ereignisse und Trennen; `:local:integrationTest` gleicht zwei Handys und
das Web mit ihm ab, mit Abbrüchen mitten im Senden und einem wiederhergestellten Backup. `:local:test` prüft die eigene
Datenbank mit der JVM-Ausgabe desselben SQLite: die Verträge von `core` (Speichern und Abgleich), denselben API-Vertrag
wie gegen den Server, Lebenszyklus der Datei, Backups und Einspielen. `:app:appFlowTest` bedient die ganze App –
einrichten, offline erfassen, Fragen klären, neu koppeln, beenden, die Energie eintragen, einen Abend beantworten. Gegen einen
laufenden Server
(z. B. das Image):

```bash
MCAS_TEST_SERVER=http://127.0.0.1:8420 ./gradlew :client:integrationTest :local:integrationTest
```

`python3 scripts/check_apk.py app/build/outputs/apk/preview/app-preview.apk` prüft, dass die Migrationen und SQLite
für alle ABIs in der APK stecken (16-KB-Seiten).

Auf einem echten Android laufen zwei Tests; die CI startet dafür Emulatoren:

- **Gerätetests** (Android 10, die älteste unterstützte Version, und Android 16): Datenbank, Backups, Einspielen, ein
  Abgleich zwischen zwei Datenbanken und die Erinnerung – der Test klappt die Benachrichtigungen auf, tippt auf die Skala, auf „Ja“
  und auf „Nein“ und legt Bilder davon als Artefakt `shade-android-…` ab.

```bash
./gradlew :app:connectedDebugAndroidTest
```

- **Update-Test** (Android 16): Die CI baut die vorige Version (das letzte Release, solange es keins gibt den Stand von
  `main` davor) und diese, beide wie das Release mit R8 und mit demselben Schlüssel. Das Skript richtet die vorige
  Version ein, erfasst ein Getränk, installiert diese Version darüber und prüft, dass das Getränk in „Heute“ steht und
  sich öffnen lässt; danach dasselbe von dieser Version auf sich selbst. Lokal mit einem laufenden Emulator, nach
  `./gradlew :app:assemblePreview` in beiden Checkouts:

```bash
python3 scripts/update_test.py ../mcas-app-android-previous .
```

Voraussetzungen: JDK 21 und das Android-SDK mit `platforms;android-37.2` und `build-tools;36.0.0`
(`local.properties` mit `sdk.dir=…`). Wer an Server und App zugleich arbeitet, nimmt statt des Submoduls den
eigenen Checkout: `./gradlew -Pmcas.backendDir=../mcas-backend …`.

### Screenshot-Tests

Jede Ansicht wird auf der JVM (Robolectric + Roborazzi) in hell/dunkel × deutsch/englisch × kleines (360 × 640 dp)
und großes Handy (412 × 915 dp) aufgenommen, dazu mit 130 % und 200 % Schriftgröße. Die Referenzbilder liegen in
`app/src/test/screenshots/`; die CI vergleicht jedes Bild.

```bash
./gradlew recordRoborazziDebug
```

```bash
python3 scripts/contact_sheets.py
```

Der erste Befehl nimmt die Bilder nach einer gewollten Änderung neu auf, der zweite erzeugt die Kontaktbögen in
`docs/design/` (braucht Pillow).

## Signatur (für Maintainer)

Die Schlüssel liegen **nur** als GitHub-Secrets vor, nie im Repository (`*.jks` steht in `.gitignore`). Ohne
Secrets signiert die CI die Vorschau mit dem Debug-Schlüssel und überspringt das Release.

```bash
keytool -genkeypair -v -keystore preview.jks -alias preview -keyalg RSA -keysize 4096 -validity 10000
```

```bash
keytool -genkeypair -v -keystore release.jks -alias release -keyalg RSA -keysize 4096 -validity 10000
```

```bash
base64 -w0 release.jks
```

Secrets im Repository (*Settings → Secrets and variables → Actions*):

| Secret | Inhalt |
|---|---|
| `PREVIEW_KEYSTORE_B64`, `RELEASE_KEYSTORE_B64` | Keystore, Base64-kodiert (letzter Befehl oben) |
| `PREVIEW_KEYSTORE_PASSWORD`, `RELEASE_KEYSTORE_PASSWORD` | Passwort des Keystores |
| `PREVIEW_KEY_ALIAS`, `RELEASE_KEY_ALIAS` | `preview` bzw. `release` |
| `PREVIEW_KEY_PASSWORD`, `RELEASE_KEY_PASSWORD` | Passwort des Schlüssels |

Den Release-Schlüssel sicher aufbewahren: Ohne ihn lassen sich installierte Releases nicht mehr aktualisieren. Die CI
veröffentlicht deshalb kein Release, das mit einem anderen Schlüssel signiert ist als das letzte.

## Lizenz

[AGPL-3.0-only](LICENSE) – wie der Server, dessen Modul `core` in der App steckt. Mitgeliefert:
Schrift [Figtree](https://github.com/erikdkennedy/figtree) (SIL Open Font License 1.1,
[LICENSES/Figtree-OFL-1.1.txt](LICENSES/Figtree-OFL-1.1.txt)) und [Tabler Icons](https://tabler.io/icons)
(MIT, [LICENSES/Tabler-Icons-MIT.txt](LICENSES/Tabler-Icons-MIT.txt)). Für den Standalone-Modus steckt
[SQLite](https://sqlite.org/copyright.html) (gemeinfrei) in der App, über `androidx.sqlite` (Apache 2.0).
