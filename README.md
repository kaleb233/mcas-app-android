# MCAS Tracker – Android

Native Android-App zum [MCAS Tracker Server](https://github.com/kaleb233/mcas-backend): Symptome, Reaktionen,
Mahlzeiten und Messungen unterwegs erfassen. Geplant sind drei Modi, die man bei der Einrichtung wählt und später
wechseln kann:

- **Client** – redet nur mit dem eigenen MCAS-Server (kommt zuerst, Phase 3c)
- **Standalone** – eigene Datenbank auf dem Handy, ganz ohne Server (Phase 3d)
- **Standalone + Sync** – eigene Datenbank, gleicht mit dem Server ab (Phase 3e)

Kein Medizinprodukt. Bei Anzeichen einer Anaphylaxie sofort 112 anrufen.

## Stand

**Phase 3c – Client-Modus**, dazu aus 3d das Profil. Die App koppelt sich mit dem eigenen MCAS-Server und erfasst und
zeigt alles über dessen REST-API; auf dem Handy liegen nur Einstellungen und der Geräte-Schlüssel, keine
Tagebuch-Daten. Als Nächstes kommt der Standalone-Modus (3d). Plan und Entscheidungen:
[Roadmap des Servers](https://github.com/kaleb233/mcas-backend/blob/main/docs/roadmap.md), Phase 3. Gestaltung:
[docs/design.md](docs/design.md), Kontaktbögen aller Ansichten in [docs/design/](docs/design).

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
- **Verlauf:** Monatskalender mit Energie je Tag und Reaktions-Punkt; ein Tag öffnet sich in „Heute“.
- **Reaktionen:** Liste (90 Tage, 1 Jahr, alles) und Detail mit Symptomen, Medikamenten und der Vorgeschichte der
  24/48/72 Stunden davor. Lebensmittel und Tags dort antippen markiert sie als Verdacht – nur der Mensch entscheidet.
  Ab Grad 3 oder bei Atemwegen/Kreislauf steht „Mit Ärztin/Arzt besprechen“, ab Grad 3 das Notfall-Labor, bei Grad 4
  der Hinweis auf 112.
- **Kataloge:** Lebensmittel, Medikamente, Tags, Behälter und Symptome anlegen, ändern, archivieren und löschen. Was
  noch verwendet wird, lässt sich nicht löschen – die App bietet dann „Archivieren“ an. Die Verträglichkeit eines
  Lebensmittels setzt nur der Mensch.
- **Notfallausweis:** Profil, laufende Therapiephasen und Hilfsstoffe aus dem Katalog, ungekürzt – nur online (er wird
  bei jedem Öffnen vom Server geladen, nichts liegt auf dem Handy). Telefonnummern öffnen die Telefon-App.
- **Profil:** Grundlage von Notfallausweis und Arztbericht, in der App (*Mehr → Profil* oder der Stift im Ausweis)
  wie in der Web-App auszufüllen: Person, Diagnosen, Notfallmedikation, Notfallplan, Unverträglichkeiten, Narkose,
  Kontakte, Ärztinnen und Ärzte, Hinweise. Alles trägt der Mensch ein; aus dem Katalog lassen sich nur Namen
  übernehmen (Notfall-Medikamente ohne Dosis, „meiden“-Lebensmittel als Unverträglichkeit). Gespeichert wird wie bei
  Einträgen sicher: ohne Antwort ist das Formular gesperrt, und „Erneut senden“ schickt dieselben Daten.
- **Server-Version:** Die App braucht einen MCAS-Server ab API-Revision 2 (Server-Version mit Phase 3c-0).

## Bauen

Die App bindet das Server-Repo als Git-Submodul `backend/` ein und baut daraus das gemeinsame Modul `core` (DTOs,
Endpunkte, Regeln) per Composite Build mit.

```bash
git clone --recurse-submodules https://github.com/kaleb233/mcas-app-android
```

```bash
./gradlew lint testDebugUnitTest verifyRoborazziDebug :client:test :client:integrationTest assemblePreview
```

`:client:integrationTest` startet den Server aus dem Submodul auf der JVM (ohne Docker) und prüft Koppeln,
Speichern, Wiederholen, Zusammenführen, Live-Ereignisse und Trennen. Gegen einen laufenden Server (z. B. das Image):

```bash
MCAS_TEST_SERVER=http://127.0.0.1:8420 ./gradlew :client:integrationTest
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

Den Release-Schlüssel sicher aufbewahren: Ohne ihn lassen sich installierte Releases nicht mehr aktualisieren.

## Lizenz

[AGPL-3.0-only](LICENSE) – wie der Server, dessen Modul `core` in der App steckt. Mitgeliefert:
Schrift [Figtree](https://github.com/erikdkennedy/figtree) (SIL Open Font License 1.1,
[LICENSES/Figtree-OFL-1.1.txt](LICENSES/Figtree-OFL-1.1.txt)) und [Tabler Icons](https://tabler.io/icons)
(MIT, [LICENSES/Tabler-Icons-MIT.txt](LICENSES/Tabler-Icons-MIT.txt)).
