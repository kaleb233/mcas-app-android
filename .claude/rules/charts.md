---
paths:
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/history/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/screens/{Curves,History}Screen.kt"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/preview/CurveSamples.kt"
  - "designsystem/src/main/kotlin/io/github/kaleb233/mcas/designsystem/component/Charts.kt"
---

# Kurven und Diagramme

- Kurven zeigen, was war, und deuten nie: kein „besser seit“, kein Vergleich zweier Zeiträume. Gerechnet wird in `Curves` (reine Funktionen).
- Eine Lücke ist nicht null: Werte ohne Eintrag sind `null` und bleiben leer. Ein Mittel über 7 Tage gibt es erst ab 4 Tagen mit Wert (wie im Web),
  sonst entscheiden die Tage, die fehlen. Linien verbinden nur Werte, die höchstens 14 Tage auseinanderliegen (`LineChart(reach)`).
- Zeichen, die sich verdecken können, gibt es nicht: Jeder Tag hat seine Spalte, und was er bedeutet, sagt die Höhe, nicht Umriss oder Farbe allein.
  In drei Monaten ist eine Spalte 3 dp breit.
- Der letzte Tag einer Phase ist `endDate`: der letzte, an dem etwas fällig war, auch wenn sie an dem Abend abgeschaltet wurde (`SchedulePlan.stop`).
  `asDays` ist nur für das „sonst“ eines Versuchs da.
- Die Antwort auf „Nacht“ meint die davor, das Aufwachen steht bei dem Abend, an dem die Nacht beginnt: im Rückblick immer „Nacht davor“ nennen.
- Derselbe Tag steht in jedem Diagramm einer Seite an derselben Stelle: Alle bekommen denselben `ChartFrame`, und dessen Rand ist so breit wie die
  breiteste Beschriftung aller Skalen (`chartMargin`). Wer eine Skala ergänzt, nimmt sie dort dazu.
- Was zum gewählten Tag bekannt ist, steht unten, außerhalb des Scrollbereichs: Oben eingefügt spränge das Diagramm unter dem Finger weg.
- Diagramme sind für Screenreader stumm. Die Karte sagt dieselben Zahlen in Worten und bietet an, den neuesten Tag zu wählen; weiter geht es mit den
  Pfeilen. Was ein Diagramm neu zeigt, nennt deshalb auch die Karte des Tages (`DaySummary`) und der Woche (`WeekSummary`).
- `/api/days` ordnet Reaktionen nur innerhalb des gefragten Zeitraums zu: immer einen Tag davor und danach mitladen und danach abschneiden.
- Ein Jahr geht nach Wochen (`CurveRange.stepDays`), die mit heute enden: Ein Tag wäre zu schmal zum Sehen und zum Tippen.
