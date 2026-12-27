---
paths:
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/**"
  - "designsystem/**"
---

# Ansichten

- Texte außerhalb einer `Surface` brauchen eine Inhaltsfarbe – `McasTheme` setzt `LocalContentColor` auf
  `onBackground` (sonst schwarz im Dunkelmodus).
- `LocalResources.current` statt `LocalContext.current.resources` (Lint, konfigurationsabhängig).
- Kein `verticalScroll` in einem `verticalScroll`: `SheetSurface` scrollt selbst und braucht eine begrenzte Höhe.
- 200 % Schrift: Namen und Titel mit `TextStyle.wholeWords()` (Silbentrennung), Knöpfe und Badges zweizeilig, Knopfzeilen als
  `FlowRow`, Schnellerfassen zwei Kacheln je Zeile, Tab-Beschriftung mit `autoSize`, Legenden und Kopfzeilen als `FlowRow`.
- Compose beobachtet nur, was die Composition selbst liest – ein Zustand, der nur in `SideEffect { }` gelesen wird,
  löst nichts aus. So blieb der Start im Standalone-Modus leer, sobald die Datenbank nach den Einstellungen geladen
  war (`MainActivity`, seit 3c-1; fiel erst im Update-Test auf, jetzt `MainActivityTest`).
- Hängt eine Seite an der Uhrzeit („zählt um 08:00“), nimmt sie `rememberNow` (`McasApp`): `clock()` in der Composition wird erst beim nächsten
  Neuzeichnen wieder gelesen, und so blieb die Zeile auch nach ihrer Zeit grau. „Heute“ gehört nie in einen `SavedStateHandle`: Am nächsten Tag
  ist es ein anderer.
- `NavController.currentBackStack` ist `@RestrictTo` (Lint): Der markierte Tab ist der, dessen Startseite im Stapel liegt
  (`tabOf`, über `getBackStackEntry`). Ihn sich beim Wechsel zu merken reicht nicht: Von zwei Sprüngen in einem Bild sieht man nur den letzten. Ein ViewModel eines anderen Tabs: `viewModel(nav.getBackStackEntry<TodayRoute>())`.
- Parallele Anfragen (`async`) immer in `coroutineScope { }` innerhalb von `try`: Ein scheiterndes `async` direkt im
  `viewModelScope.launch` bricht die Coroutine ab, statt im `catch` zu landen.
- Tipps, die nichts bewirken sollen (Blatt, abgedunkelter Hintergrund), fängt `Modifier.takesTaps`, nie `clickable`: Das macht für Screenreader alles
  darin zu einem einzigen Element. Knöpfe mit eigener Ansage bekommen `semantics {}` am Knopf und `clearAndSetSemantics {}` an seinem Inhalt.
