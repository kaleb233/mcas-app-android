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
Grad, Organsystemen, Symptomen, Medikamenten, Verdacht) und **Mehr** (Notfallausweis, Kataloge, Verbindung,
Darstellung, Gerät, Info). Den **Notfallausweis** erreicht man zusätzlich oben rechts in „Heute“. Erfassen geschieht in
Blättern über „Heute“. Die erste Einrichtung erklärt, was die App ist (kein Medizinprodukt, 112), und fragt den Modus ab.

**Stand 3c-1:** aktiv sind **Heute** und **Mehr** (Verbindung, Darstellung, Gerät, Info, Lizenzen); Verlauf,
Reaktionen, Kataloge und Notfallausweis kommen mit 3c-2 dazu (Gestaltung aus 3b freigegeben, die Bilder bleiben in der
Matrix). Neu mit 3c-1 und mit dem PR zur Freigabe:

- **Koppeln** in zwei Schritten: Eingabe (Kamera-App öffnen statt eingebautem Scanner, oder von Hand), dann eine
  Bestätigungsseite mit Adresse, Server-Version und Hinweis auf HTTP bzw. ungeprüftes Zertifikat; Fehler mit Titel
  und Abhilfe je Ursache (Name nicht auflösbar, nicht erreichbar, Zertifikat, Proxy-Seite, Server zu alt …).
- **Blätter für alle acht Arten** mit Bearbeiten (Löschen links, zweistufig) und dem Zustand „Unklar, ob gespeichert“
  (Felder gesperrt, Knopf „Erneut senden“). Auswahl aus Katalogen über eine Suche, Neuanlage mit Namen direkt im Blatt.
- **Heute** mit echten Daten: Check-in mit allen Feldern des Webs, Kennzahlen Tag/Nacht, Tages-Tags über der
  Zeitleiste, Hinweise bei abweichender Uhr oder Zeitzone, Banner ohne Netz, Fehlerkarte statt leerer Seite.
- **Mehr, Teil 1:** Verbindung mit Live-Status, Server-Version und Zeitzone, Darstellung (System/Hell/Dunkel, Sprache
  ab Android 13), Gerät trennen (bei unerreichbarem Server: „Nur auf diesem Handy trennen“), Lizenzen.

**Abweichungen vom Web fürs Handy:** Die Nacht wählt man als „Letzte Nacht / Diese Nacht“ (vorbelegt nach Uhrzeit;
gespeichert wird wie im Web der Abend). Das Ende einer Reaktion hat ein Datum, damit auch Reaktionen über Mitternacht
und mehrere Tage gehen. Eine unveränderte Uhrzeit behält ihre Sekunden. Uhrzeiten folgen der 12/24-Stunden-Einstellung
des Handys.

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
- „Heute“ zusätzlich als ganze Seite (`today_full`, klein hell/de und dunkel/en),
- den Katalog nur auf Deutsch, klein, in voller Länge (seine Beispieltexte sind fest deutsch).

Referenzbilder: `app/src/test/screenshots/<ansicht>/<variante>.png`. Die CI vergleicht sie (`verifyRoborazziDebug`)
und hängt bei Abweichungen die Differenzbilder an. Nach einer gewollten Änderung `recordRoborazziDebug`, dann
`scripts/contact_sheets.py` für die Kontaktbögen in [docs/design/](design) – jedes Bild ansehen, bevor ein PR
entsteht.
