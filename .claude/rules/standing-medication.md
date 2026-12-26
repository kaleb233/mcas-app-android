---
paths:
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/standing/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/screens/StandingScreens.kt"
---

# Dauermedikation

- **Dauermedikation** (ADR 0023): Was eine Phase bedeutet, rechnet nur `core` (`SchedulePlan`, `StandingIntakes`); die App
  schickt, was die Person will, mit der `rev` und dem Zeitpunkt (`at`), die sie sah.
  - Einnahmen (`standing` in Tag und Zeitleiste) sind abgeleitet: zeigen, nie als Einträge speichern. Im Tagesverlauf hat jede ihre Zeile an
    ihrer Uhrzeit (`timeline`), grau und mit „zählt dann von selbst“, solange sie noch kommt. In Verlauf und Vorgeschichte fällt nur auf, was
    anders war (`StandingIntakeDto.isDifferent`).
  - Nichts Eingerichtetes darf heute fehlen: Was nur mit Eintrag zählt (`withoutEntry`) und was heute ausgeschaltet wurde (`switchedOff`), steht
    über dem Tagesverlauf, mit dem Weg, es zu ändern. Beides gilt nur für heute.
  - Einrichten zählt ab dem Beginn von heute, sonst fehlt es im heutigen Tagesverlauf; nach einem Eintrag von heute erst zwei Stunden danach
    (`countsSince`, wie im Web). Der Schalter gilt ab jetzt.
  - Phasen und Notizen mergt niemand: Bei `stale` zeigt das Blatt den neuen Stand (`outdated`), und die Person entscheidet noch
    einmal. Nach einer verlorenen Antwort prüft `sendRow(…, arrived)`, ob die Änderung schon da ist.
  - Einmal gezählt bleibt gezählt: Eine Phase, die ohne Eintrag zählte, zählt auch nach einer Berichtigung weiter (`canCount`).
    Den Schalter dafür auszuschalten löscht auch, was bisher zählte; das Blatt sagt es vorher.
  - „Dosis oder Zeiten ändern“ gilt immer der Phase, die jetzt läuft, nicht der, von der aus das Blatt geöffnet wurde: Dazwischen
    kann jemand den Plan geändert haben oder ein Tag vergangen sein. Seiten dazu laden bei jeder Rückkehr neu.
  - Anfragen, die nebenbei eine Zeile anlegen (`newId`), bekommen nach jeder Ablehnung eine neue ID (`RowBook.forget`): Die alte
    kann von einem Versuch verbraucht sein, dessen Antwort verloren ging.
  - Entfällt beim Ausschalten etwas Geplantes, vorher zeigen (`StandingActions.toggle`). Löschen nur für falsch Angelegtes.
  - Nie eine Dosis oder Änderung vorschlagen; Ändern, Pausieren und Beenden zeigen „Änderungen mit Ärztin/Arzt besprechen“.
    Vorschläge kommen nur vom Server (Client-Modus), und eingerichtet wird nur, was die Person speichert.
