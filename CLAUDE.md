# CLAUDE.md – Gedächtnis für Claude Code Sessions (App)

## Projekt

Native Android-App zum MCAS Tracker Server (`kaleb233/mcas-backend`, Phase 3 der dortigen Roadmap). Drei Modi:
**Client** (nur API), **Standalone** (eigene SQLite), **Standalone + Sync**; Wahl bei der Einrichtung, Wechsel in beide
Richtungen. Reihenfolge: 3b Gerüst + Gestaltung (dieses Repo) → 3c Client-Modus → 3d Standalone → 3e Sync → 3f ff.
Plan, Entscheidungen und Spezifikation des nächsten Schritts stehen im Server-Repo: `docs/roadmap.md` (Phase 3),
ADR 0016 (mobiler Client), 0017 (Geräte koppeln), 0018 (Writes für Clients), 0019 (Gestaltung).
**Öffentlich**, Lizenz AGPL-3.0-only.

## Arbeitsweise

- Ablauf je Teilphase: planen → Nutzer gibt frei → umsetzen mit Tests → ein PR → Nutzer merged. Gearbeitet wird nur in
  `mcas-backend` und `mcas-app-android`; keine weiteren Repos einbinden.
- Gespräch, Doku und Oberfläche auf Deutsch, Code und Commits auf Englisch (conventional commits). Direkte
  Empfehlungen; Abweichungen vom freigegebenen Plan offen in PR und Doku nennen.
- **Gestaltung zuerst:** neue Ansichten erst nach Freigabe der Screenshots (ADR 0019). Vor jedem PR jedes Bild der
  Matrix ansehen (Kontaktbögen), der PR zeigt die Kontaktbögen.
- Öffentliches Repo: keine echten Gesundheitsdaten, Schlüssel, Tokens oder Passwörter – auch nicht in Tests,
  Screenshots oder Beispieldaten (`preview/Samples.kt` ist erfunden). Signierschlüssel nur als CI-Secrets.

## Tech-Stack

- AGP 9.5 (eingebautes Kotlin, kein `kotlin-android`-Plugin), Kotlin 2.4.21, Gradle 9.9.3 (wie das Backend – Pflicht
  für den Composite Build), JDK 21 zum Bauen, Bytecode Java 17.
- Compose-BOM 2026.11 (verlangt **compileSdk 37.2**: `compileSdk = 37; compileSdkMinor = 2`), Material 3,
  minSdk 29, **targetSdk 36** (höchste Robolectric-Stufe; Lint-Check `OldTargetApi` deshalb aus).
- Module: `:app` (Ansichten, Vorschau, Tests) und `:designsystem` (Theme, Farben, Schrift, Icons, Komponenten,
  Katalog). `core` (DTOs, Endpunkte, Regeln, IDs, Merge) kommt aus dem Submodul `backend/` per Composite Build
  (`implementation(libs.mcas.core)`); lokal gegen den Arbeitsstand: `-Pmcas.backendDir=../mcas-backend`.
- Tests: JUnit 4 + Robolectric 4.18 (`@Config(sdk = [36])`, `@GraphicsMode(NATIVE)`) + Roborazzi 1.79.
- Build-Typen: `debug` (`.debug`), `preview` (`.preview`, Vorschau-Schlüssel oder Debug-Schlüssel), `release` (R8,
  Release-Schlüssel). Schlüssel über `MCAS_KEYSTORE_FILE`/`_PASSWORD`, `MCAS_KEY_ALIAS`/`_PASSWORD` (nur CI).
- CI `.github/workflows/ci.yml`: `lint testDebugUnitTest verifyRoborazziDebug assemblePreview`, Vorschau-APK als
  Artefakt; auf `main` signiertes Release `v0.1.N` (Tag + GitHub Release mit APK und SHA-256).

## Struktur

```
app/src/main/kotlin/io/github/kaleb233/mcas/
├── MainActivity.kt         Edge-to-edge, McasTheme, (3b) DesignPreviewApp
├── ui/Models.kt            UI-Zustände der Ansichten (3c füllt sie aus den DTOs)
├── ui/Chrome.kt            Destination (Heute, Verlauf, Reaktionen, Mehr), AppScaffold, SheetActions
├── ui/Format.kt            Datum über Androids ICU-Skeletons (Sprache + Region), Zahlen, 24-h-Zeit (3b)
├── ui/Labels.kt            Symptom-Namen je Seed-Schlüssel, Organsysteme, Grade, Schwere, Energie
├── ui/screens/             Setup (Modus, Koppeln), Heute, Erfassen-Sheets, Verlauf, Reaktionen, Notfallausweis, Mehr
└── preview/                Samples (erfundene Daten) und DesignPreviewApp (klickbare Vorschau, nur 3b)
app/src/test/kotlin/…       ScreenshotTest (Matrix), Variant, StringsTest (Wortwahl, de/en), LabelsTest (Seeds aus core)
app/src/test/screenshots/   Referenzbilder <ansicht>/<variante>.png
designsystem/…/designsystem/{theme, component, icon, catalog}
backend/                    Git-Submodul kaleb233/mcas-backend (core)
docs/design.md, docs/design/*.jpg   Gestaltung und Kontaktbögen
scripts/contact_sheets.py   Kontaktbögen aus den Referenzbildern (Pillow)
LICENSES/                   Figtree (OFL 1.1), Tabler Icons (MIT)
```

## Regeln (wichtig!)

- **Sicherheit (ADR 0008, 0012–0015) gilt auch hier:** nie einen Verträglichkeitsstatus automatisch setzen, keine
  Diagnose und keine Dosis vorschlagen, ab Grad 3 oder bei Atemwegen/Kreislauf (`Rules.CRITICAL_ORGANS`) „mit
  Ärztin/Arzt besprechen“, Grad 4 mit Notruf 112. Wortwahl nie „positiv“, „negativ“, „normal“, „unauffällig“,
  „durch“ (englisch auch „caused by“, „due to“, „because of“) – `StringsTest` prüft Ressourcen **und** alle
  Kotlin-String-Literale in `:app` und `:designsystem`.
- Texte nur über `res/values/strings.xml` (Englisch, britisch) **und** `res/values-de/strings.xml`; gleiche Schlüssel
  und Platzhalter. Wortwahl aus `web/src/i18n/{de,en}.ts` übernehmen. Symptom-Seeds: `SYMPTOM_LABELS` muss jeden
  Schlüssel aus `SeedCatalog.symptoms` kennen (`LabelsTest`).
- Grenzen und erlaubte Werte aus `com.mcas.core.Rules` nehmen, nie eigene Konstanten.
- Status nie nur über Farbe (Text, wo es hilft Icon). Farben nur über `McasTheme.tone(…)`/`DomainTones`; Text auf
  Tönung erreicht 4,5 : 1 (`ensureContrast`).
- Ansichten sind zustandslos (`State` + Callbacks) und nehmen für lange Inhalte einen `ScrollState` (Screenshots ans
  Ende gescrollt).

## Arbeiten in der Cloud-Session

- Android-SDK unter `/opt/android-sdk` (`local.properties`: `sdk.dir=/opt/android-sdk`, nicht im Repo). Das
  Setup-Skript der Umgebung (Text in der Server-Roadmap, Phase 3b) installiert `platforms;android-37.2` und
  `build-tools;36.0.0`, legt `local.properties` an, holt das Submodul und trägt den Maven-Spiegel ein.
- Maven Central antwortet über den Proxy oft mit 404/429; das Init-Skript
  `~/.gradle/init.d/maven-central-mirror.init.gradle.kts` (nur Session) leitet auf Googles Spiegel um. Robolectric lädt
  `android-all-instrumented` selbst nach `~/.m2` – beim ersten Lauf braucht es Netz.
- Submodul nach dem Klonen: `git submodule update --init --recursive`. Neue Backend-Commits für die App:
  `git -C backend fetch && git -C backend checkout <commit>`, dann den neuen Stand committen.
- Screenshots: `./gradlew recordRoborazziDebug` (neu aufnehmen), `./gradlew verifyRoborazziDebug` (vergleichen),
  `python3 scripts/contact_sheets.py` (Kontaktbögen).

## Stolpersteine

- Texte außerhalb einer `Surface` brauchen eine Inhaltsfarbe – `McasTheme` setzt `LocalContentColor` auf
  `onBackground` (sonst schwarz im Dunkelmodus).
- Robolectric-Qualifier mit Region (`de-rDE`, `en-rGB`): ohne Region beginnt die Woche am Sonntag und Datumsformate
  fallen auf US-Englisch zurück.
- `LocalResources.current` statt `LocalContext.current.resources` (Lint, konfigurationsabhängig).
- Kein `verticalScroll` in einem `verticalScroll`: `SheetSurface` scrollt selbst und braucht eine begrenzte Höhe.
- Testmethoden, die einen Wert zurückgeben, überspringt JUnit – Screenshot-Tests liefern `Unit`.
- Keine Zeitzonen- oder Uhrzeit-Abhängigkeit in Beispieldaten: alles hängt an `Samples.TODAY` (20.11.2026).

## Status

- [x] 3b – Gerüst, CI, Design-System, Muster-Ansichten, Screenshot-Matrix (wartet auf Design-Freigabe)
- [ ] 3c – Client-Modus v1 (nach Merge von Backend-PR #12 und Freigabe des Designs)
