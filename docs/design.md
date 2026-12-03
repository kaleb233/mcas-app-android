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
| Auswahl | `ChoiceChip`, `SeverityChip` (Antippen: leicht → mittel → stark → aus; auch nur zur Anzeige), `ChipGroup`, `ChoiceCard` |
| Struktur | `McasTopBar`, `McasNavigationBar`, `SheetSurface`, `DialogCard`, `NavRow`, `QuickAddTile`, `OverlayFrame` (Sheets/Dialoge in Vorschau und Tests) |
| Icons | Tabler Icons (MIT, Kontur, 24 px) als `ImageVector` in `icon/TablerIcons.kt` |

Neues Icon: die `d`-Attribute aus `icons/outline/<name>.svg` des npm-Pakets `@tabler/icons` übernehmen (ohne den
unsichtbaren Rahmenpfad `M0 0h24v24H0z`) und in `TablerIcons` eintragen.

Der **Komponenten-Katalog** (`catalog/Catalog.kt`, fünf Seiten) zeigt alle Bausteine; zu sehen in den Kontaktbögen
`catalog_*` (die Design-Vorschau der APK aus 3b ist mit dem Client-Modus entfallen).

## Ansichten und Navigation

Unten vier Ziele: **Heute** (Tagebuch eines Tages: Schnellerfassen für alle acht Arten, Check-in, Kennzahlen,
Tagesverlauf), **Verlauf** (Monatskalender: Energie als Farbe, Punkt für Tage mit Reaktion), **Reaktionen** (Liste mit
Grad, Organsystemen, Symptomen und Verdacht; Detail mit Vorgeschichte) und **Mehr** (Notfallausweis, Kataloge, Verbindung,
Darstellung, Gerät, Info). Den **Notfallausweis** erreicht man zusätzlich oben rechts in „Heute“, das **Profil** über
„Mehr“ und den Ausweis. Erfassen geschieht in
Blättern über „Heute“. Die erste Einrichtung erklärt, was die App ist (kein Medizinprodukt, 112), und fragt den Modus ab.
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
  `emergency_card_full`, `profile_full`; klein hell/de und dunkel/en),
- den Katalog nur auf Deutsch, klein, in voller Länge (seine Beispieltexte sind fest deutsch).

Referenzbilder: `app/src/test/screenshots/<ansicht>/<variante>.png`. Die CI vergleicht sie (`verifyRoborazziDebug`)
und hängt bei Abweichungen die Differenzbilder an. Nach einer gewollten Änderung `recordRoborazziDebug`, dann
`scripts/contact_sheets.py` für die Kontaktbögen in [docs/design/](design) – jedes Bild ansehen, bevor ein PR
entsteht.
