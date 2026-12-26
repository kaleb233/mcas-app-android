---
paths:
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/trials/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/screens/TrialScreens.kt"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/preview/TrialSamples.kt"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/{card,standing,today,reactions}/**"
  - "app/src/*/kotlin/io/github/kaleb233/mcas/ui/screens/{EmergencyCard,Standing,Today,Reaction}*.kt"
---

# Versuche

- **Versuche** (ADR 0025): Tage, Einnahmen, Vergleich und Sicherheit rechnet nur `core` (`Trials`, `StandingIntakes`, `TrialEvaluator`,
  `Safety`).
  - Ein Versuch mit einem Mittel steht neben der Dauermedikation und ändert keine Phase. Wo die App sagt, was genommen wird, nimmt sie
    `triedMedications(running)` dazu (Dauermedikation, Notfallausweis); fehlt die Antwort dort, gibt es keinen Ausweis statt eines
    falschen.
  - Um welchen Versuch einer Gruppe es geht, sagt `current` (`trialId`), nie der erste der Liste: Ein geplanter darf den laufenden nicht
    verdecken. Vorbei sind nur die aus `over(today)`; was nicht begonnen hat (`TrialDto.held`, entscheidet und speichert `core`), gehört nie
    dazu und steht immer mit Grund da, auch neben einem anderen derselben Sache (`stage`). Er beginnt nur, wenn die Person ihn neu plant
    (anderer Beginn). Auch das Handy hält zurück, was es vom Server hört: `SyncEngine` gibt `PhoneSync` dafür `TrialService.holdBack` mit.
    Beides, das Zurückhalten und die Bestätigung, hängt an anderen Feldern (`SyncTable.attached`) und wird im Abgleich nie gefragt.
  - Er zählt ab dem Moment, in dem er gespeichert wird (`createdAt` beim Speichern, nicht beim Öffnen des Blatts wie sonst), und bis zu dem
    Moment, in dem man ihn beendet (`TrialEndInput.at`). Vorbei ist er dann sofort (`isOver`).
  - Beginn und Sicherheit prüft `core`; das Formular fragt vorher (`trialCheck`) und zeigt es. Bestätigt wird genau das, was daneben steht:
    Der Entwurf merkt sich `ChallengeSafetyDto.known` (`confirmedFor`) und schickt es mit; wird etwas anderes gewählt oder kommt ein Grund
    dazu, ist der Schalter wieder aus. Nur Nachgetragenes braucht keine Bestätigung. Lehnt `core` ab, stehen die Gründe in der Absage
    (`Problem.Server.details`); das Blatt zum Bearbeiten zeigt sie und fragt dort (`asking`). Austeste zeigt die App nicht, aber das Handy
    hört im Abgleich, wie sie ausgingen (`core`: `Challenges`), damit es auch nach einer schweren Stufe fragt.
  - Was im Katalog steht, muss die Auswahl finden, auch archiviert oder regelmäßig genommen (`offer`, `SelectOption.hidden`): Neu angelegt
    hätte es keine Vorgeschichte. Phasen hier immer als ganze Tage (`asDays`).
  - Der Rat, abzubrechen, gehört zum Versuch, nicht zu heute: Seine Karte zeigt ihn an jedem Tag. Konnte die App die Versuche nicht laden,
    sagt sie das (`trialsUnknown`, `triedUnknown`), auch über einem älteren Stand, sonst sähe es aus, als spräche nichts dagegen. Keine
    Versuche hat nur ein Server vor Revision 6 (`trialsIfAny`).
  - Als Verdacht angeboten wird Versuchtes nur, wenn keine Mahlzeit es nennt (`TrialDayDto.logged`), und ohne Uhrzeit ohne Stundenangabe.
  - Gespeichert wird nur, was auf dem Knopf stand. Blätter bleiben über Nacht offen: `shown()` rechnet bei jeder Rückkehr neu, und hat sich
    der Tag erst beim Tippen geändert, fragt das Blatt noch einmal (`moved`). Das gilt auch für einen selbst gewählten ersten Tag, der
    inzwischen vorbei ist; an welchem Tag das Blatt zuletzt zu sehen war, steht im `SavedStateHandle` (`seenOn`).
  - Was noch bevorsteht (`isAhead`), verschiebt sich mit allen seinen Tagen (`TrialEditViewModel.begin`); was nicht begonnen hat, nur auf
    Tage ab heute.
  - Eine Seite, deren erster Ladeversuch scheiterte, versucht es bei jeder Rückkehr noch einmal und hat einen Knopf dafür. Dass etwas
    „inzwischen gelöscht“ ist, sagt sie erst, wenn man sie sieht (`TrialViewModel.closing`), nicht unter einer anderen Seite.
  - Ein Tipp ohne Eingabe kann nicht falsch sein, nur veraltet: Was der Server daran ablehnt, heißt „inzwischen geändert“ (`asSeen`), und die
    Seite lädt neu. Absagen löscht endgültig, deshalb sieht `drop` vorher nach, ob der Versuch noch so dasteht.
  - Wurde nur die Energie verglichen (`energyOnly`) oder ist kein Vergleich möglich (`comparable`), sagen Titel und Satz genau das.
  - Nach einer schweren Reaktion lädt nichts zum Wiederholen ein: kein „Noch einmal“, kein „Zwei kurze Versuche zeigen mehr“.
