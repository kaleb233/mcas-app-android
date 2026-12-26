# Gestaltung der App

Die App übernimmt das Design-System der Web-App (`web/src/theme.ts` im Server-Repo): dieselben Farben, dieselbe
Schrift, dieselben Radien und dieselbe Wortwahl. Umgesetzt ist es im Modul `:designsystem` (Jetpack Compose,
Material 3). Grundsatz und Freigabe-Regel: [ADR 0019](https://github.com/kaleb233/mcas-backend/blob/main/docs/adr/0019-mobile-design.md)
– **neue Ansichten erst nach Freigabe der Screenshots**.

## Farben

**Rollen (Material 3, keine dynamischen Farben)** – Werte wie im Web, `theme/Theme.kt`:

| Rolle | Hell | Dunkel |
|---|---|---|
| Primär (Teal, Seed `#006B5E`) | `#006B5E` | `#58DBC6` |
| Hintergrund / Fläche | `#F5FAF7` | `#141817` |
| Karte | `#FFFFFF` | `#1C201F` |
| Container niedrig / normal / hoch | `#EFF5F1` / `#E9EFEC` / `#E3EAE6` | `#1C201F` / `#202423` / `#2A2F2D` |
| Outline-Variant (Ränder) | `#BFC9C4` | `#3F4945` |

**Farbfamilien** (`theme/Palette.kt`): Mantines Paletten (Rot, Orange, Gelb, Grün, Blau, Cyan, Grape, Violett,
Indigo, Pink, Grau) und das eigene Teal, je zehn Stufen. Daraus wird je Schema abgeleitet:

- *gefüllt*: Stufe 7 (hell) bzw. 3 (dunkel) mit automatischem Kontrast – wie `primaryShade { light: 7, dark: 3 }` und
  `autoContrast` im Web;
- *getönt* (Badges, Icon-Kreise, Hinweise): Stufe 1 (hell) bzw. ein Viertel von Stufe 6 auf der Kartenfarbe (dunkel);
- *Text auf Tönung*, *Rand* und *farbiger Text*: Stufe 9/7 (hell) bzw. 2/4 (dunkel).

**Kontrast (Abweichung vom Web):** Text auf Tönungen und farbiger Text erreichen immer mindestens 4,5 : 1, Ränder
3 : 1 (WCAG AA). Wo Mantines Stufe das nicht schafft (im hellen Schema Gelb, Orange, Grün, teils Rot, Cyan, Blau),
dunkelt `ensureContrast` den Ton ab, bis es passt – der Farbton bleibt. Ein Kandidat, das auch im Web zu übernehmen.

**Fachfarben** (`DomainTones`, wie im Web): Grad 1–4 Gelb/Orange/Rot/Grape; Organsysteme (Haut Pink, Magen-Darm
Orange, Herz-Kreislauf Rot, Atemwege Cyan, Nerven Violett, Muskeln Gelb, sonst Grau); Tag-Kategorien; Verträglichkeit;
Energie −3 … +3 und Urin-SG als eigene Skalen. **Status nie nur über Farbe** – immer mit Text, wo es hilft mit Icon.

**Eintragsarten:** Trinken Blau, Mahlzeit Orange, Medikament Grape, Tag Teal, Nacht Indigo, Symptom Pink, Reaktion Rot,
Vitals **Cyan** (im Web Pink – in der Schnellerfassen-Reihe stünden sonst Pink und Rot nebeneinander).

## Schrift, Abstände, Radien

- **Figtree** (400–800, OFL), Überschriften 700, Ziffern tabellarisch (`tnum`), Größen in `theme/Type.kt`.
- Abstände 4 / 8 / 12 / 16 / 20 / 24 / 32 dp; Radien 8 / 10 / 14 (Knöpfe, Felder) / 20 (Karten) / 28 (Dialoge, Sheets).
- Große Schrift: Texte brechen nie mitten im Wort. Einzeilige Beschriftungen (Schnellerfassen, Urin-SG, Kennzahlen,
  Kopfzeile des Notfallausweises) werden etwas kleiner statt umzubrechen; Kennzeichen rücken in die nächste Zeile.
- Sehr große Schrift (Android 14 erlaubt 200 %, seit 3c-1 in der Matrix): Knöpfe, Badges und Seitentitel dürfen
  zweizeilig werden statt abzuschneiden, die Knopfzeile der Blätter bricht um, Schnellerfassen zeigt zwei statt vier
  Kacheln je Zeile, und das Verbindungsbanner gibt seiner Aktion höchstens ein Drittel der Breite.

## Komponenten (`:designsystem`)

| Bereich | Komponenten |
|---|---|
| Grundlagen | `McasCard`, `CardTitle`, `SectionLabel`, `ToneIcon`, `StatusBadge` (getönt/gefüllt/Kontur), `TimelineRow`, `StatTile` |
| Knöpfe | `PrimaryButton`, `TonalButton`, `OutlineButton`, `SubtleButton`, `ConfirmDeleteButton` (zweistufig), `ActionRow` |
| Eingaben | `LabeledField` (mit Einheit, Hinweis, Fehler), `PickerField`, `SwitchRow`, `SegmentedPicker`, `EnergyPicker`, `SgPicker`, `DateSwitcher` |
| Hinweise | `Notice` (getönt, gefüllt nur für Notfälle), `DoctorBadge` („mit Ärztin/Arzt besprechen“), `EmptyState`, `ConnectionBanner`, `McasSnackbar` |
| Auswahl | `ChoiceChip`, `ActionChip` (ein Knopf, kein Schalter), `SeverityChip` (Antippen: leicht → mittel → stark → aus; auch nur zur Anzeige), `ChipGroup`, `ChoiceCard` |
| Struktur | `McasTopBar`, `McasNavigationBar`, `SheetSurface`, `DialogCard`, `NavRow`, `QuickAddTile`, `OverlayFrame` (Sheets/Dialoge in Vorschau und Tests) |
| Diagramme | `BarChart` (Balken, auch gestapelt, mit Linie und Grad-Kreisen), `LineChart`, `CellRow` (eine Zelle je Tag), `SpanRows` (was von wann bis wann war); alle auf demselben `ChartFrame`, gezeichnet mit `Canvas` |
| Icons | Tabler Icons (MIT, Kontur, 24 px) als `ImageVector` in `icon/TablerIcons.kt` |

Neues Icon: die `d`-Attribute aus `icons/outline/<name>.svg` des npm-Pakets `@tabler/icons` übernehmen (ohne den
unsichtbaren Rahmenpfad `M0 0h24v24H0z`) und in `TablerIcons` eintragen.

Der **Komponenten-Katalog** (`catalog/Catalog.kt`, fünf Seiten) zeigt alle Bausteine; zu sehen in den Kontaktbögen
`catalog_*` (die Design-Vorschau der APK aus 3b ist mit dem Client-Modus entfallen).

## Ansichten und Navigation

Unten vier Ziele: **Heute** (Tagebuch eines Tages: Schnellerfassen für alle acht Arten, Check-in, Kennzahlen,
Tagesverlauf; ganz oben die Energie und die Abendfrage, solange sie offen sind), **Verlauf** (Monatskalender: Energie als Farbe, Punkt für Tage mit Reaktion; dazu Kurven), **Reaktionen** (Liste mit
Grad, Organsystemen, Symptomen und Verdacht; Detail mit Vorgeschichte) und **Mehr** (Notfallausweis, Profil,
Dauermedikation, übliche Mahlzeiten, Kataloge, Verbindung bzw. „Abgleich“ oder im Standalone-Modus „Daten auf diesem Handy“, Erinnerung, Darstellung, Gerät, Info). Den
**Notfallausweis** erreicht man zusätzlich oben rechts in „Heute“, das **Profil** über „Mehr“ und den Ausweis. Erfassen
geschieht in Blättern über „Heute“. Die erste Einrichtung erklärt, was die App ist (kein Medizinprodukt, 112), und fragt
den Modus ab.
Unterseiten (Reaktion, Katalog, Notfallausweis) behalten den Tab, aus dem sie kommen; ein Tipp auf den aktiven Tab
führt zu dessen Startseite zurück.

**Mit 3c-1** kamen dazu: **Koppeln** in zwei Schritten (Eingabe, dann Bestätigung mit Adresse und Server-Version,
Fehler mit Titel und Abhilfe je Ursache), **Blätter für alle acht Arten** mit Bearbeiten, zweistufigem Löschen und
dem Zustand „Unklar, ob gespeichert“ (Felder gesperrt, „Erneut senden“), **Heute** mit echten Daten und **Mehr, Teil 1**
(Verbindung, Darstellung, Gerät, Lizenzen).

**Stand 3c-2:** alle vier Ziele sind aktiv. Verlauf, Reaktionsliste und Notfallausweis folgen der Gestaltung aus 3b,
jetzt mit echten Daten; neu und mit dem PR zur Freigabe:

- **Reaktion (Detail):** Kopf mit Zeit, Grad, Organsystemen, Symptomen mit Schwere, Medikamenten während der Reaktion,
  Notiz und „Mit Ärztin/Arzt besprechen“; darunter ab Grad 3 das Notfall-Labor und bei Grad 4 der gefüllte
  112-Hinweis. Die **Vorgeschichte** (24/48/72 h, nach Tagen gruppiert, neueste oben) zeigt Uhrzeit und „x h vorher“;
  Lebensmittel und Tags mit Uhrzeit sind Chips, die man als Verdacht an- und abwählt (Symptom-Tags nicht). Bearbeiten
  oben rechts öffnet das Reaktions-Blatt.
- **Kataloge:** je Katalog eine Liste mit Suche und „Archivierte anzeigen“ (archivierte mit Kontur-Badge), Symptome
  nach Organsystem gruppiert; ein Blatt je Eintrag mit den Feldern des Webs. Wird ein benutzter Eintrag gelöscht,
  erklärt ein Hinweis, warum das nicht geht, und bietet „Archivieren“ an (Löschen verschwindet dann). In der Liste
  der Lebensmittel steht die Verträglichkeit nur, wenn sie nicht „unbekannt“ ist.
- **Notfallausweis** mit allem aus dem Profil, ungekürzt: Diagnosen, Notfallplan, Notfallmedikation mit Hilfsstoffen,
  Dauermedikation aus den laufenden Therapiephasen, Unverträglichkeiten (Arzneimittel und Hilfsstoffe zuerst, schwere
  zuerst), Narkose, Kontakte, Ärztinnen und Ärzte, Hinweise. Ohne Profil ein Hinweis, wo man es ausfüllt; ohne
  Verbindung keiner (nur online).
- **Mehr komplett:** oben Notfallausweis, dann Kataloge mit Anzahl der Einträge.
- **Auswahl-Chips mit Häkchen:** Gewählte Chips (Behälter, Lebensmittel, Verdacht, Kategorien) zeigen jetzt ein
  Häkchen – Status nicht nur über Farbe. Das ändert auch die Bilder der Blätter aus 3c-1.
- **200 % Schrift:** Die Tab-Beschriftung wird kleiner statt „Reakti…“ abzuschneiden, die Legende des Kalenders bricht
  zwischen ihren Teilen um, die rote Kopfzeile des Ausweises stellt „Notruf 112“ notfalls in die zweite Zeile, lange
  Wörter aus dem Profil trennen an Silben („Mastzellaktivierungs-syndrom“), und die Zeilen der Vorgeschichte stellen
  Uhrzeit und „x h vorher“ über den Inhalt statt daneben.

**Abweichungen vom Web fürs Handy:** Die Nacht wählt man als „Letzte Nacht / Diese Nacht“ (vorbelegt nach Uhrzeit;
gespeichert wird wie im Web der Abend). Das Ende einer Reaktion hat ein Datum, damit auch Reaktionen über Mitternacht
und mehrere Tage gehen. Eine unveränderte Uhrzeit behält ihre Sekunden. Uhrzeiten folgen der 12/24-Stunden-Einstellung
des Handys. Die Vorgeschichte einer Reaktion beginnt mit 24 statt 72 Stunden (kürzer auf dem kleinen Bildschirm;
48 und 72 h sind einen Tipp entfernt) und reicht bis zwei Stunden nach dem Ende, damit Medikamente und Symptome der
Reaktion dabei sind. Die Reaktionsliste zeigt Symptome ohne Schwere und keine Medikamente (die Liste der API nennt nur
deren Art bzw. IDs); beides steht im Detail. Der Notfallausweis erscheint in der Sprache der App (im Web zweisprachig
für den Druck), und Telefonnummern öffnen die Telefon-App.

**Mit 3d-1** kam das **Profil** dazu (Freigabe mit dem PR): eine eigene Seite über den Tabs, erreichbar über
*Mehr → Profil*, den Stift oben rechts im Notfallausweis und „Profil ausfüllen“ beim leeren Ausweis. Abschnitte wie
das Formular der Web-App als Karten: Person (Blutgruppe als Chips mit „keine Angabe“), Diagnosen (Status
gesichert/Verdacht), Notfallmedikation, Notfallplan, Unverträglichkeiten (Art als Chips, „Schwer“ als Schalter),
Narkose, Notfallkontakte, Ärztinnen und Ärzte, Weitere Hinweise. Listenzeilen haben „Entfernen“ darunter;
„… hinzufügen“ weicht an der Grenze aus `Rules.Profile` dem Hinweis „Höchstens N.“. Unten fest „Abbrechen“ und
„Profil speichern“ (erst aktiv mit einer Änderung), darüber die Hinweise: unklarer Ausgang (Formular gesperrt,
„Erneut senden“), Fehler des Servers oder „Bitte prüfe die markierten Felder“ mit den betroffenen Abschnitten. Zurück
mit ungespeicherten Änderungen fragt „Änderungen verwerfen?“. Nach dem Speichern schließt die Seite, ein Hinweis
„Profil gespeichert“ nennt Felder, die auch im Web geändert wurden, und der Ausweis lädt neu.

**Abweichungen vom Web-Formular:** Eine angefangene Zeile ohne Pflichtfeld (etwa ein Kontakt ohne Telefonnummer)
fällt nicht still weg wie im Web, sondern wird markiert; nur ganz leere Zeilen verschwinden. Die Hinweise zu Blutgruppe
und Unverträglichkeiten verweisen nicht aufs Beiblatt – die App zeigt alles auf einem Ausweis. Bei einer einzelnen
Freitext-Karte (Notfallplan, Narkose, Hinweise) nennt der Kartentitel das Feld, ohne zweites Label. Lange Texte
(Diagnose, Präparat, Stoff, Reaktion, Anwendung, Adresse) brechen um, statt seitlich zu scrollen.

**Mit 3d-3** kam der **Standalone-Modus** dazu (Freigabe mit dem PR) – alles bleibt auf dem Handy, Backups sind Dateien:

- **Einrichtung:** Die Karte „Nur auf diesem Handy“ ist wählbar (lässt sich SQLite nicht laden: „auf diesem Handy nicht
  möglich“); „Auf dem Handy, mit dem Server abgleichen“ bleibt „kommt später“. Danach „Neu beginnen“ oder „Backup
  einspielen“, dann der Ordner für tägliche Backups mit „Später“ als Ausweg. Der Ordner-Schritt erklärt, was Android
  erlaubt (nicht das Hauptverzeichnis, nicht „Download“ selbst) und dass Backups unverschlüsselt sind.
- **Backup einspielen** (Einrichtung, Daten-Seite, Daten nicht lesbar): erst Prüfung, dann ein grüner Kasten „Backup
  geprüft“ mit Anzahl der Einträge, neuestem Tag und letzter Änderung und der Folge („ersetzt den aktuellen Stand, der
  jetzige bleibt als vorheriger Stand“), erst danach „Einspielen“. Abgelehnte Dateien nennen den Grund (kein Backup,
  neuere App, beschädigt, fehlende Verweise, von einem anderen Programm verändert) und bieten „Andere Datei wählen“.
- **Daten auf diesem Handy** (aus *Mehr*): letztes Backup und „Backup jetzt speichern“ (der Dialog des Systems, danach
  zurückgelesen und geprüft), ein fehlgeschlagenes automatisches Backup mit Zeit, Grund und Abhilfe; tägliches Backup
  mit Ordner, Schalter „Jeden Tag sichern“ und Aufbewahrung 7/14/30 Tage; Einspielen samt „Vorherigen Stand
  zurückholen“; der Hinweis „Backups sind unverschlüsselt“; zuletzt „Alle Daten löschen“ (zweistufig, mit „Backup jetzt
  speichern“ davor) zurück zur Einrichtung.
- **Mehr** zeigt oben eine Karte „Daten auf diesem Handy“: Modus, Backup-Status als Badge mit Icon und Text (an, kein
  tägliches Backup, fehlgeschlagen), letztes Backup und „Backups und Daten“. Verbindung und Gerät entfallen.
- **Heute** warnt mit einem gelben Hinweis, solange es kein Backup gibt oder das letzte länger als 72 Stunden
  zurückliegt („Zu den Backups“). Gleich nach der Ordnerwahl, solange das erste tägliche Backup noch läuft, nicht.
- **Daten nicht lesbar:** Lässt sich die Datenbank nicht öffnen, erscheint statt der Tabs eine Seite mit dem Grund
  („Daten beschädigt“ oder „App aktualisieren“) und „Nichts wird gelöscht, solange du es nicht entscheidest“: Backup
  einspielen (die Datei bleibt als vorheriger Stand), Datei sichern, zweistufig „Löschen und neu beginnen“.
- **Notfallausweis** im Standalone-Modus ohne Offline-Hinweis (die Dauermedikation fehlte dort bis 3f-3).
- **Wortwahl, die in beiden Modi gilt:** „auch anderswo geändert“ statt „auch im Web geändert“; der Hinweis der
  Einrichtung nennt, dass Wechseln unter *Mehr* geht und Daten erst mit dem Abgleich in einen anderen Modus mitkommen.

**Abweichungen vom Plan:** „Erneut speichern“ entfällt – Fehler der eigenen Datenbank sind nie „unklar, ob
gespeichert“ (ein Rollback schreibt nichts), Formulare bleiben bei „Speicher voll“ oder „Speicherfehler“ einfach offen.
Ein Link `mcas://pair` zeigte im Standalone-Modus bis 3e-3 nur einen Hinweis.

**Mit 3e-2** kam der **Abgleich** dazu (Freigabe mit dem PR) – Daten auf dem Handy und auf dem Server:

- **Einrichtung:** „Auf dem Handy, mit dem Server abgleichen“ ist wählbar. Die drei Karten sind jetzt Optionsfelder mit
  Kreis rechts (auch der Screenreader sagt, welche gewählt ist). Die Bestätigung beim Koppeln nennt, dass die Daten auch
  auf dem Handy liegen werden. Im Client-Modus führt *Mehr → Daten auch auf dem Handy speichern* zu einer Seite, die sagt,
  was sich ändert, was auf dem Server bleibt und wie die Daten geschützt sind.
- **Daten laden:** Fortschritt „n von m Einträgen“; bricht es ab, steht der Grund da, mit „Erneut versuchen“ und
  „Vorerst nur online arbeiten“. Bis alles da ist, ändert sich nichts.
- **Mehr** zeigt oben die Karte „Abgleich“: ein Badge mit Icon und Text (abgeglichen, gleicht ab, Änderungen warten, zu
  klären, angehalten, nicht mehr gekoppelt), wann zuletzt abgeglichen wurde, offene Fragen, „Abgleich“ und „Backups und
  Daten“.
- **Abgleich:** Stand, was wartet und seit wann, „Jetzt abgleichen“, die Verbindung und „Abgleich beenden“ mit beiden
  Wegen, je mit ihrer Folge („Nur noch online arbeiten“ nennt, wie viele Änderungen verloren gingen). Kommt vom Server ein
  anderer Datenstand, steht oben die Wahl „Zusammenführen“ oder „Stand des Servers übernehmen“.
- **Abgleich klären:** eine Liste der Fragen mit Eintrag, Zeit und Grund, darunter „Alle vom Handy“ / „Alle vom Server“
  mit Bestätigung. Je Frage eine Seite mit beiden Werten, wann und wo sie entstanden; nichts ist vorausgewählt. Ist ein
  Eintrag auf einer Seite gelöscht, stehen beide Seiten ganz da, dann „Behalten“ oder zweistufig „Löschen“ (bei noch
  benutzten „Archivieren“). Vom Server Abgelehntes nennt den Grund und führt zum Bearbeiten.
- **Heute** meldet sich nur, wenn etwas zu tun ist: Fragen offen, seit mehr als drei Tagen nicht abgeglichen, nicht mehr
  gekoppelt, anderer Datenstand, Server zu alt.
- **Daten auf diesem Handy** erklärt mit Abgleich, warum es „Backup einspielen“ dort nicht gibt. Sind die Daten nicht
  lesbar, bietet die Seite „Vom Server neu laden“ statt eines Backups an.

**Abweichungen vom Plan (3e-2):** „Vorherigen Stand zurückholen“ geht auch mit Abgleich; danach fragt die App, wie es mit
dem Server weitergeht. Ändert sich ein Wert, während man gerade entscheidet, gilt die Auswahl nicht mehr, und ein Hinweis
bittet, noch einmal hinzusehen. „Heute“ meldet auch einen anderen Datenstand und einen zu alten Server, nicht nur Fragen,
Wartendes und die Kopplung – der Abgleich steht dann genauso still.

**Mit 3f-1** kam die **Energie jeden Tag** dazu (Freigabe mit dem PR) – der eine Wert, der an jedem Tag da sein soll:

- **Heute** beginnt mit der Karte „Energie heute?“, solange der Wert fehlt; die Skala steht dann dort und nicht noch einmal
  im Check-in. Unter „Noch offen“ folgen Tage der letzten drei ohne Wert, je mit eigener Skala. Das Wort zum gewählten Wert
  („okay“) erscheint rechts neben der Überschrift, die Legende (sehr schlecht … sehr gut) nur einmal – ein Tipp verschiebt
  nichts. Ein beantworteter Tag bleibt stehen, bis man wieder in „Heute“ kommt, damit sich ein Vertipper sofort ändern lässt.
  Nachts bis 5 Uhr fragt die Karte nur nach dem Tag davor („Energie noch offen“).
- **Hinweise je Tag:** gelb „Wird gespeichert, sobald der Server erreichbar ist“, blau „War schon eingetragen“, rot der
  Grund, wenn es nicht ging – immer mit Icon und Text.
- **Mehr → Erinnerung:** Schalter „Nach der Energie fragen“, Uhrzeit und ein Satz, was wann kommt. Zeigt das Handy keine
  Benachrichtigungen der App, sagt das ein gelber Hinweis mit „Einstellungen öffnen“.
- **Benachrichtigung** (`reminder` in den Kontaktbögen, in Androids eigenem Rahmen): zugeklappt Frage und Skala in 48 dp,
  aufgeklappt fingergroße Felder mit Legende, oben Tag und Zeit. Nach dem Tipp „Gespeichert: +1 · okay“ mit umrandetem
  Feld, nach 30 Sekunden verschwindet sie. Felder statt Kreise, weil in der Breite je Wert nur 33 dp bleiben. Farben wie in
  der App, hell und dunkel. Auf dem Sperrbildschirm, wenn das Handy dort private Inhalte verbirgt, nur „Tageseintrag“.

**Abweichungen vom Plan (3f-1):** Auch die Karte in „Heute“ nimmt die Energie ohne Verbindung an, nicht nur die
Benachrichtigung. Bleibt die App über Nacht offen, springt „Heute“ beim nächsten Öffnen auf den neuen Tag (vorher blieb sie
auf dem alten stehen und nannte ihn weiter „Heute“).

**Mit 3f-3** kam die **Dauermedikation** dazu (Freigabe mit dem PR): einmal einrichten, dann zählt sie jeden Tag, und
eingetragen wird nur, was anders war.

- **Heute** (bis 3g-2, seitdem im Tagesverlauf selbst): eine Karte direkt über dem Tagesverlauf, je Medikament eine Zeile mit seinen Uhrzeiten. Violett mit Häkchen
  zählt schon, Kontur mit Uhr kommt noch, Orange mit Kreuz wurde ausgelassen, Orange mit Pfeilen steht für eine andere
  Dosis. Die ganze Zeile ist der Knopf. Das Blatt dahinter zeigt jede Uhrzeit des Tages mit „wie geplant“, „ausgelassen“
  und „andere Dosis“.
- **Mehr → Dauermedikation:** eine Karte je Medikament mit Dosis, Zeiten, seit wann, was danach geplant ist und einem
  Schalter, der ab jetzt gilt. Ausgeschaltetes sagt, ob und wann es von selbst weitergeht; Beendetes steht unten. Im
  Client-Modus kommen „Vorschläge aus deinen Einnahmen“ dazu. Eingerichtet wird nichts von selbst.
- **Seite eines Medikaments:** „Dosis oder Zeiten ändern“ (ab wann, auf Wunsch bis wann, danach gilt wieder das Alte),
  „Pausieren …“ (bis zu einem Tag oder bis auf Weiteres), „Beenden …“ und der Verlauf aller Phasen. Antippen berichtigt eine
  Phase oder löscht sie, mit dem Hinweis, dass Löschen nur für falsch Angelegtes ist. Entfiele beim Ausschalten etwas
  Geplantes, steht das vorher da. Überall dort „Änderungen mit Ärztin/Arzt besprechen“, nie ein Vorschlag für eine Dosis.
- **Formular:** Medikament (neue legt die Auswahl an), seit wann, bis, Dosis, Uhrzeiten als Chips, Rhythmus, „Zählt ohne
  Eintragen als genommen“ und Anlaufzeit. Frühere Tage bleiben, wie sie erfasst wurden. Schaltet man das Zählen bei einer
  Phase aus, die schon gezählt hat, warnt ein gelber Hinweis: Auch die bisherigen Tage zählen dann nicht mehr.
- **Blatt „Medikament“:** Zählt das Mittel bis zu zwei Stunden davor oder danach schon von selbst, steht das dort, mit
  „Speichere nur, was du zusätzlich genommen hast“.
- **Vorgeschichte einer Reaktion:** Nur Ausgelassenes und andere Dosen sind eigene Einträge (orange), alles andere steht in
  einer Zeile darüber. **Verlauf** nennt beim Tag, was ausgelassen wurde.
- **Notfallausweis:** Dauermedikation jetzt auch im Standalone-Modus, ohne Ausgeschaltetes und mit „alle n Tage“.
- **Abgleich klären:** Phasen und Notizen in Worten. Haben Handy und Server dieselben Tage geplant, nennt die Seite den Grund
  und führt in den Verlauf des Medikaments, wo beide stehen.
- **Löschen fragt überall genau einmal.** Bei Einträgen, Katalogen und „Verbindung trennen“ musste man die Rückfrage bisher
  zweimal antippen.
- **Zurück während des Speicherns:** Scheitert es danach oder bleibt die Antwort aus, sagt das eine Meldung unten, auch bei den
  älteren Blättern („Nicht gespeichert: …“, „Unklar, ob gespeichert: …“). Die Seite darunter lädt neu.
- **Lange Blätter:** Kommt oben im Blatt eine Meldung dazu, etwa vom Server abgelehnt, springt es dorthin. Beim Einrichten
  kommt das erste markierte Feld ins Bild.
- **200 % Schrift:** Titel und Namen trennen an Silben („Cromoglicin-säure“) statt mitten im Wort.

**Abweichungen vom Plan (3f-3):** In „Heute“ öffnet die ganze Zeile ein Blatt mit „Speichern“, statt einzelne Uhrzeiten
antippbar zu machen, denn die wären zu klein für einen Finger. Im Tagesverlauf steht keine eigene Zeile, weil die Karte
direkt darüber liegt. Statt eines Menüs wie im Web hat jedes Medikament eine eigene Seite. Vorschläge gibt es nur im
Client-Modus, denn sie kommen aus der Auswertung des Servers.

**Mit 3f-5** kam **„Alles wie immer“** dazu (Entwurf mit dem Plan freigegeben, Freigabe der Ansichten mit dem PR): abends zwei Tipps.

- **Benachrichtigung** (`reminder_evening`): Nach dem Tipp auf die Energie bleibt sie stehen, sagt „Gespeichert: +1 · okay“ und fragt
  „Sonst alles wie immer?“ mit „Ja“ und „Nein“, zugeklappt in 48 dp. Aufgeklappt steht darunter, was „Ja“ einträgt. Wurde der getippte
  Wert nicht gespeichert, weil schon einer dastand oder der Server nicht erreichbar ist, sagt das auch die zugeklappte Zeile. Danach
  „Gespeichert: alles wie immer“ mit den Mahlzeiten, die jetzt im Tagebuch stehen.
- **Heute:** dieselbe Frage in der Karte oben, unter der Energie und je Tag unter „Noch offen“. „Nein“ macht aus der Karte „Was war
  anders?“: Durst, letzte Nacht und Beschwerden mit eigenem Icon, je drei Felder. „Wie immer“ ist nur umrandet, damit auffällt, was anders
  war. Darunter „Gegessen“ mit den üblichen Mahlzeiten zum Abwählen. Bei „mehr“ Beschwerden führt ein Knopf zum Symptom mit Uhrzeit.
  Beantwortet steht dort „Mehr Durst · Schlechtere Nacht · sonst wie immer“ mit „Ändern“, bis man wieder in „Heute“ kommt. Solange im
  Formular etwas geändert ist, sind „Nein“ und „Ändern“ der anderen Tage gesperrt.
- **Check-in:** die Antwort des Tages oder „Abendfrage beantworten“, für jeden Tag. Der Schalter „Heute symptomfrei“ ist weg; an Tagen mit
  der alten Angabe steht ein Kennzeichen, das sich entfernen lässt.
- **Übliche Mahlzeiten** in „Heute“ als Knöpfe: Kontur mit Plus trägt ein, orange mit Häkchen und Uhrzeit steht schon im Tagebuch und öffnet
  den Eintrag. Unten sagt eine Meldung „Frühstück eingetragen“ mit „Ändern“.
- **Mehr → Übliche Mahlzeiten:** Liste mit Uhrzeit und Lebensmitteln, Formular mit Name, Uhrzeit, Lebensmitteln, Größe und Zubereitung. „Als
  übliche Mahlzeit merken“ steht im Blatt einer eingetragenen Mahlzeit, solange es noch keine mit denselben Lebensmitteln gibt.
- **Verlauf** nennt beim Tag, was anders war.

**Abweichungen vom Plan (3f-5):** Ein Vertipper bei der Energie lässt sich nicht mehr in der Benachrichtigung ändern, weil dort jetzt die
zweite Frage steht; in „Heute“ geht es weiter. Übliche Mahlzeiten haben keinen eigenen Ordner im Code, sie sind ein sechster Katalog mit
eigener Seite.

**Mit 3f-7** kamen **Versuche** dazu (Entwurf mit dem Plan freigegeben, Freigabe der Ansichten mit dem PR): ein paar Tage etwas anders
machen und danach sehen, ob diese Tage anders waren als sonst.

- **Mehr → Versuche** (`trials`): was läuft, was geplant ist, was auf Vergleichstage wartet, was geht und was nicht. Jede Zeile hat das Icon
  ihrer Art, darunter in Worten, wo es steht, rechts ein Kennzeichen; bei sehr großer Schrift steht es darunter.
- **Starten** (`sheet_trial_…`): erst die Art, dann ein Formular für alle: was, ab wann, wie lange (3, 5, 7 Tage oder bis …), bei
  Lebensmitteln wie viel und wann, bei Mitteln Dosis und Uhrzeiten. Neues legt die Auswahl an. Beginnen soll er am ersten Tag, der ganz dazu
  gehört: Was um 8 Uhr gegessen wird, beginnt nachmittags eingerichtet morgen, bis man selbst ein Datum wählt. Der Knopf nennt den Tag
  („Ab Sa., 21. Nov. starten“). Darunter steht, was vorher zu wissen ist: ein anderer Versuch in diesen Tagen (mit „Danach starten, ab …“),
  einer direkt davor oder danach, ein Austest im Web. Die Auswahl findet auch, was archiviert ist oder schon regelmäßig genommen wird, und
  sagt es dazu; neu angelegt hätte es keine Vorgeschichte. Ein hier angelegtes Mittel hat zuerst die Einheit mg, „Andere Einheit als mg“
  öffnet es im Katalog. Blieb das Blatt über Nacht offen, beginnt nichts an einem anderen Tag, als der Knopf sagte: Es zeigt den neuen Tag und
  fragt noch einmal (`sheet_trial_late`).
- **Bearbeiten** (`sheet_trial_edit…`): alles, was man über ihn gesagt hat, für alle seine Tage. Einer, der noch bevorsteht, verschiebt sich als
  Ganzes. Ist der gewählte erste Tag inzwischen vorbei, sagt das Blatt es, bevor etwas gespeichert wird (`sheet_trial_edit_late`).
- **Ergebnis** (`trial`): oben der Versuch, um den es gerade geht, mit allen Tagen auf einen Blick. Eine Zelle je Tag und Anzeichen: die Energie
  in ihren Farben, sonst fällt nur auf, was anders war, gefüllt für mehr oder schlechter, umrandet für weniger oder besser, gestrichelt für
  nicht eingetragen. Was nicht verglichen wird, tritt zurück. Darunter dieselben Tage als Zahlen, ein Satz dazu, das eigene Urteil und die
  anderen Versuche mit derselben Sache. Bei großer Schrift stehen die Zahlen untereinander. Fehlen Abendantworten, heißt es „Weniger Energie
  als sonst“ statt „Insgesamt schlechter“, und liegt ein anderer Versuch zu nah, „Kein Vergleich möglich“ statt eines Datums.
- **Beenden** (`sheet_trial_end…`): ein Tipp, in den Worten dessen, was er bedeutet („Ab jetzt nicht mehr nehmen“, „Ab jetzt wieder wie sonst“,
  „Heute war der letzte Tag“), oder „Gestern war der letzte Tag“. Danach steht an diesem Tag „Versuch · beendet um 12:05“, ohne Knöpfe.
- **Heute:** Karte mit grünem Rand, „Versuch · Tag 3 von 5“, mit „Heute nicht“ und „Beenden …“. Sie steht unter den Fragen des Tages: Erst sagt
  man, wie der Tag war, dann kommt der Versuch in den Blick, und nichts verschiebt sich unter dem Finger. Ist ein Ergebnis da und das Urteil
  fehlt noch, sagt das vier Wochen lang eine Karte. Spricht etwas gegen den Versuch, steht es an jedem seiner Tage dort; ließ es sich nicht
  laden, auch das (`today_trial_unknown`).
- **Nach einer schweren Reaktion** steht oben rot „Abbrechen und mit Ärztin/Arzt besprechen“, und nichts lädt mehr zum Wiederholen ein. War sie
  schon vor dem Versuch, heißt es „Erst mit Ärztin/Arzt besprechen“. Ein neuer Versuch damit verlangt eine Bestätigung, ebenso eine
  Berichtigung, mit der er weiterginge. Ein geplanter beginnt dann nicht: „Versuch · nicht begonnen“ mit dem Grund und „Absagen“, in der
  Liste auch neben einem anderen Versuch mit derselben Sache.
- **Dauermedikation, Notfallausweis:** Während eines Versuchs steht unter dem Plan, was wirklich genommen wird („Im Versuch bis So., 22. Nov.:
  300 mg“). Etwas Neues, das nur versucht wird, hat dort eine eigene Karte.
- **Vorgeschichte einer Reaktion:** Was gerade versucht wurde, steht in einer Zeile darüber; ein Lebensmittel mit Uhrzeit steht zwischen den
  Mahlzeiten und lässt sich als Verdacht antippen.

**Abweichungen vom Plan (3f-7):** Die Karte in „Heute“ steht unter den Fragen, nicht ganz oben. Starten ist ein Blatt wie jeder andere Eintrag,
keine eigene Seite.

**Mit 3e-3** lassen sich **Daten aus dem Standalone-Modus zum Server mitnehmen** (Freigabe mit dem PR):

- **Mehr:** In der Karte „Daten auf diesem Handy“ steht „Mit Server abgleichen“, gekoppelt mit dem Zusatz „Gekoppelt, aber noch nicht
  gestartet“. Auch der Link `mcas://pair` führt jetzt zum Koppeln; ist gerade ein Formular offen, wartet er, bis es zu ist.
- **Koppeln** (`pairing_confirm_join`) sagt, dass mit den Daten noch nichts passiert.
- **Mit Server abgleichen** (`join`): zuerst, was zusammenkommt – Tage mit Einträgen und der Zeitraum auf dem Handy und auf dem Server. Haben
  beide an denselben Tagen etwas, steht das gelb darunter, mit der Folge: Doppeltes bleibt doppelt. Dann in sechs Sätzen, wie es läuft,
  „Jetzt vereinen“, und ganz unten „Doch nicht abgleichen“ mit „Trennen“. Kennt der Server die Daten schon, steht statt der Warnung, dass es
  dort weitergeht. Hat das Handy wieder einen älteren Stand oder ist es ein neues mit einem Backup des alten, sind es dieselben Einträge: Dann
  steht dort, dass nichts doppelt wird (`join_same`). Ist er nicht erreichbar, bleibt der Knopf grau, und „Erneut versuchen“ steht beim Grund. Reicht der Speicher nicht, um den
  jetzigen Stand aufzubewahren, beginnt nichts, und das steht dort (`join_no_space`). Nach „Trennen“ geht es zurück zu „Mehr“.
- **Danach** öffnet sich „Abgleich“ (`sync_first`) und zeigt, wie viele Einträge noch kommen und wie viele Änderungen warten, mit dem Hinweis,
  dass das erste Mal länger dauert und die App dabei benutzbar bleibt.
- **Daten auf diesem Handy** (`data_joined`) sagt, dass der Stand vor dem Vereinen aufbewahrt ist und wie man ihn zurückholt.

**Mit 3g-1** bekam der **Verlauf Kurven** (Entwurf mit dem Plan freigegeben, Freigabe der Ansichten mit dem PR):

- **Umschalter „Kalender | Kurven“** oben, darunter der Zeitraum (4 Wochen, 3 Monate, 1 Jahr) und Pfeile für die Zeit davor (`curves`).
- **Was anders war** steht zuerst: geänderte Medikamente und Versuche, jedes in Worten mit seinem Streifen über denselben Tagen darunter, das
  Neueste zuerst. Ab sechs klappt der Rest ein.
- **Eine Karte je Thema**, nur wenn es eingetragen ist: Titel, rechts die wichtigste Zahl, darunter, wie man das Diagramm liest. Die Energie steht
  in ihren Farben über und unter der Null, mit einer Linie für das Mittel aus 7 Tagen. Die Antworten vom Abend sind Zellen, jede Zeile mit Namen
  und Anzahl: hoch für mehr oder schlechter, niedrig für weniger oder besser. Reaktionen haben zwei Balkenreihen, oben den Grad, unten die
  Symptomlast.
- **Derselbe Tag steht in jedem Diagramm an derselben Stelle.** Ein Tipp oder ein Finger, der seitwärts streicht, markiert ihn überall, und unten
  steht, was zu ihm bekannt ist, mit Pfeilen zum Tag davor und danach und „Tag öffnen“ (`curves_day`).
- **Ein Jahr** geht nach Wochen (`curves_year`). Eine angetippte Woche führt zu ihren vier Wochen aus der Nähe.
- **Lücken bleiben Lücken:** Ein Mittel gibt es erst ab 4 von 7 Tagen, ein Tag ohne Antwort ist nicht einer „wie immer“, und eine Linie verbindet
  nur Werte, die höchstens zwei Wochen auseinanderliegen.
- **Der Tag im Kalender** nennt jetzt alles, was die Kurven von ihm zeigen (auch Gewicht, Urin, Ruhewerte, Grad und Symptomlast), und nur, was
  eingetragen ist, nicht mehr „Getrunken: 0 ml“.
- Quer gehalten steht der gewählte Tag neben den Kurven statt darunter (`curves_wide`).

**Abweichungen vom Entwurf (3g-1):**

- Die Karte zum gewählten Tag steht unten statt oben, sonst spränge das Diagramm unter dem Finger weg.
- Der Grad einer Reaktion ist ein Balken statt einer Zahl im Kreis: An aufeinanderfolgenden Tagen verdeckte ein Kreis den anderen, und eine
  Reaktion war nicht mehr zu sehen.
- „Weniger“ und „besser“ sind niedrige Zellen statt umrandeter: In drei Monaten sind die Zellen so schmal, dass eine umrandete aussah wie eine
  gefüllte, also wie das Gegenteil.
- Jedes Medikament und jeder Versuch hat seinen Streifen direkt unter seinem Namen; mehrere Streifen in einer Farbe ließen sich sonst nicht zuordnen.
- Dazu kamen die Pfeile für frühere Zeiträume, die Anzahl neben jeder Zeile der Abendantworten und der Weg von einer Woche des Jahres zu vier Wochen.

**Mit 3g-2** kam die **Reaktion mit einem Tipp** (Entwurf mit dem Plan freigegeben, Freigabe der Ansichten mit dem PR):

- **Kleines Fenster nach dem Tipp** (`quick`): Titel mit dem Beginn, „Ging es schon früher los?“ als Auswahl, darunter vier große Knöpfe in den
  Farben der Grade mit Zahl, Wort und Bedeutung. „War ein Versehen“ und „Später“ stehen unten, ein Tipp daneben heißt „Später“.
- **Grad 4** zeigt sofort „Notfall: 112 anrufen“ mit dem einzigen gefüllten roten Knopf der App und dem Weg zum Notfallausweis
  (`quick_emergency`), Grad 3 „Mit Ärztin/Arzt besprechen“ und das Notfall-Labor (`quick_severe`). „Anderer Grad“ führt nach einem Vertipper zurück.
- **Läuft schon eine Reaktion,** geht es im Fenster um sie: Der Grad ist markiert, dazu „Vorbei“ und „Neue Reaktion“ (`quick_goes_on`).
- **In „Heute“ steht sie ganz oben** (`today_reaction`): ohne Grad mit vier Kacheln (zwei mal zwei, wo ein Wort nicht passt: `grade_tiles`), sonst
  mit „Vorbei“, „Was war dabei?“ und „Bearbeiten“. Bei Atemwegen oder Kreislauf steht „Mit Ärztin/Arzt besprechen“ bei jedem Grad.
- **„Was war dabei?“** ist das Blatt „Symptom“ mit ausgefüllter Reaktion und Uhrzeit (`sheet_reaction_symptoms`). „Hattest du zuletzt oft“ steht
  auch im gewöhnlichen Blatt vorn, und der Knopf nennt, wie viele Symptome es werden.
- **Knopf für den Startbildschirm** (`quick_widget`): ein Wort je Zeile, wo er schmal ist, nie mitten im Wort getrennt.
- Bei sehr großer Schrift entfallen die Erklärungen der Grade, damit alle vier ohne Scrollen zu sehen sind. Im Querformat stehen sie nebeneinander
  (`quick_landscape`).

**Dauermedikation im Tagesverlauf** (Rückmeldung vom 26.12.2026, `today`, `today_medication`, `sheet_intake_pause`): Die eigene Karte in „Heute“
ist weg. Jede Einnahme steht als Zeile an ihrer Uhrzeit, wie im Web: lila „zählt als genommen“, grau mit Uhr „zählt um … von selbst als
genommen“, orange, wenn etwas anders war. Je Mittel eine Zeile, die sich als Ganzes antippen lässt; „Pausieren …“ steht im Blatt der Einnahmen
von heute. Darüber steht nur, was die Zeilen nicht sagen: heute ausgeschaltet, oder zählt nur mit Eintrag.

**Abweichungen vom Entwurf (3g-2):**

- Läuft schon eine Reaktion, legt der nächste Tipp keine zweite an, sondern fragt nach ihr; „Neue Reaktion um …“ behält die Uhrzeit des Tipps. Hört
  das Handy erst danach von einer aus dem Web, stellt sich das offene Fenster darauf um, solange noch nichts gesagt ist.
- Auf dem Sperrbildschirm nennt das Fenster weder Uhrzeit noch Grad einer Reaktion, die schon läuft, nur dass es eine gibt. „War ein Versehen“
  fehlt dann, weil es deren Beginn verwerfen würde. Geht der Bildschirm aus, schließt sich das Fenster; „112 wählen“ bleibt noch zehn Minuten.
- „112 wählen“ verlangt dort das Entsperren, einen öffentlichen Weg darum herum gibt es in Android nicht. Das Fenster nennt deshalb „Notruf“ auf dem
  Sperrbildschirm.
- „Alle“ im Symptom-Blatt bleibt nach Organsystemen gegliedert wie bisher.

## Wortwahl

Texte nur in `res/values/strings.xml` (Englisch, britische Schreibweise wie im Web) und `res/values-de/strings.xml`,
übernommen aus der geprüften Wortwahl der Web-App. `StringsTest` prüft gleiche Schlüssel, gleiche Platzhalter und die
Sicherheitsregeln (ADR 0008, 0012–0015): kein „positiv“, „negativ“, „normal“, „unauffällig“, „durch“ (englisch
„positive“, „negative“, „normal“, „unremarkable“, „caused by“, „due to“, „because of“) – auch in den Beispieldaten
und im Katalog. Nie einen Verträglichkeitsstatus setzen, keine Diagnose oder Dosis vorschlagen; ab Grad 3 oder bei
Atemwegen/Kreislauf „mit Ärztin/Arzt besprechen“.

## Screenshot-Matrix

`app/src/test/.../ScreenshotTest.kt` (Robolectric, `sdk = 36`, Roborazzi) nimmt jede Ansicht auf in

- hell / dunkel × Deutsch (`de-DE`) / Englisch (`en-GB`) × klein (360 × 640 dp) / groß (412 × 915 dp), 2× Dichte,
- zusätzlich klein, hell, Deutsch mit 130 % und mit 200 % Schrift,
- lange Ansichten außerdem ans Ende gescrollt (klein: hell/de, dunkel/en, 130 %, 200 %),
- „Heute“, die Reaktion, der Notfallausweis und das Profil zusätzlich als ganze Seite (`today_full`, `reaction_full`,
  `emergency_card_full`, `profile_full`; klein hell/de und dunkel/en), ebenso die Daten-Seite des Standalone-Modus
  (`data_full`, mit Einspielen `data_restore_full` und danach `data_restored_full`), die selteneren Zustände des Abgleichs
  (`sync_…_full`, `settle_…_full`, `today_sync_…_full`, `data_sync_full`, `unavailable_sync_full`) und des Vereinens (`join_…_full`,
  `data_joined_full`), der Kurven (`curves…_full`), der Energie-Karte
  (`today_energy_…_full`), der Abendfrage (`today_evening_…_full`), der üblichen Mahlzeiten (`usual_meals_…_full`), der
  Dauermedikation (`standing_…_full`, `sheet_phase_…_full`, `sheet_intake_outdated_full`) und der Versuche (`trial…_full`,
  `sheet_trial_…_full`, `today_trial_…_full`, `standing_trial…_full`, `card_trial_full`); „Heute“, „Was war anders?“, die
  Dauermedikation, die Versuche und ihre Formulare als ganze Seite auch mit 200 % Schrift,
- die Benachrichtigung der Erinnerung in der Vorlage, die Android selbst um sie legt (`reminder`, `reminder_evening`),
- den Katalog nur auf Deutsch, klein, in voller Länge (seine Beispieltexte sind fest deutsch).

Referenzbilder: `app/src/test/screenshots/<ansicht>/<variante>.png`. Die CI vergleicht sie (`verifyRoborazziDebug`)
und hängt bei Abweichungen die Differenzbilder an. Nach einer gewollten Änderung `recordRoborazziDebug`, dann
`scripts/contact_sheets.py` für die Kontaktbögen in [docs/design/](design) – jedes Bild ansehen, bevor ein PR
entsteht.
