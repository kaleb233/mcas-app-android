package io.github.kaleb233.mcas.designsystem.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import io.github.kaleb233.mcas.designsystem.theme.Radii
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kaleb233.mcas.designsystem.component.BadgeStyle
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ChoiceChip
import io.github.kaleb233.mcas.designsystem.component.ConfirmDeleteButton
import io.github.kaleb233.mcas.designsystem.component.ConnectionBanner
import io.github.kaleb233.mcas.designsystem.component.DialogCard
import io.github.kaleb233.mcas.designsystem.component.McasNavigationBar
import io.github.kaleb233.mcas.designsystem.component.McasSnackbar
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.NavItem
import io.github.kaleb233.mcas.designsystem.component.NavRow
import io.github.kaleb233.mcas.designsystem.component.QuickAddTile
import io.github.kaleb233.mcas.designsystem.component.SheetSurface
import io.github.kaleb233.mcas.designsystem.component.DoctorBadge
import io.github.kaleb233.mcas.designsystem.component.EmptyState
import io.github.kaleb233.mcas.designsystem.component.EnergyPicker
import io.github.kaleb233.mcas.designsystem.component.LabeledField
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.PickerField
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.component.SectionLabel
import io.github.kaleb233.mcas.designsystem.component.SegmentedPicker
import io.github.kaleb233.mcas.designsystem.component.SeverityChip
import io.github.kaleb233.mcas.designsystem.component.SgPicker
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.component.SubtleButton
import io.github.kaleb233.mcas.designsystem.component.SwitchRow
import io.github.kaleb233.mcas.designsystem.component.TimelineRow
import io.github.kaleb233.mcas.designsystem.component.TonalButton
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone

// The component catalogue: every token and component on four pages, for the design review (developer screen,
// sample texts are fixed German).

@Composable
private fun CatalogPage(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) { content() }
}

@Composable
private fun Swatch(name: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(36.dp).background(color, RoundedCornerShape(8.dp)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)))
        val style = MaterialTheme.typography.labelSmall
        androidx.compose.foundation.text.BasicText(
            name,
            style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
            maxLines = 1,
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = style.fontSize),
        )
    }
}

@Composable
fun CatalogColors() = CatalogPage {
    val scheme = MaterialTheme.colorScheme
    McasCard {
        SectionLabel("Flächen und Rollen")
        val roles = listOf(
            "primary" to scheme.primary, "onPrimary" to scheme.onPrimary, "primaryCont." to scheme.primaryContainer, "surface" to scheme.surface,
            "card" to McasTheme.extra.card, "cont.Low" to scheme.surfaceContainerLow, "container" to scheme.surfaceContainer, "cont.High" to scheme.surfaceContainerHigh,
            "onSurface" to scheme.onSurface, "onSurfVar." to scheme.onSurfaceVariant, "outlineVar." to scheme.outlineVariant, "error" to scheme.error,
        )
        for (row in roles.chunked(4)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) { row.forEach { (name, color) -> Swatch(name, color, Modifier.weight(1f)) } }
        }
    }
    McasCard {
        SectionLabel("Farbfamilien (hell / gefüllt / Text)")
        for (tone in Tone.entries) {
            val colors = McasTheme.tone(tone)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                Text(tone.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1.2f))
                Box(Modifier.weight(1f).height(22.dp).background(colors.light, RoundedCornerShape(6.dp)))
                Box(Modifier.weight(1f).height(22.dp).background(colors.filled, RoundedCornerShape(6.dp)))
                Box(Modifier.weight(1f).height(22.dp).background(colors.text, RoundedCornerShape(6.dp)))
            }
        }
    }
    McasCard {
        SectionLabel("Energie und Urin-SG")
        EnergyPicker(value = 1, onChange = {})
        SgPicker(value = 1.020, onChange = {})
    }
}

@Composable
fun CatalogTypography() = CatalogPage {
    McasCard {
        SectionLabel("Schrift: Figtree")
        val type = MaterialTheme.typography
        Text("Tagebuch", style = type.headlineMedium)
        Text("Check-in", style = type.titleMedium)
        Text("Grad 3 – schwer", style = type.titleSmall)
        Text("Nach Tomate kam in 23 von 25 Fällen eine Reaktion.", style = type.bodyLarge)
        Text("Gewicht morgens, Urin, Schlafbeginn, Notiz zum Tag", style = type.bodyMedium)
        Text("Tag 2530 · Nacht 150 – Ziffern tabellarisch: 11:11 / 08:08", style = type.bodySmall)
        Text("Speichern", style = type.labelLarge)
        Text("ZEIT UNGEFÄHR", style = type.labelSmall)
        Text("SpO₂ 98 % · −2 · „Zitat“ – äöü ß", style = type.bodyMedium)
    }
    McasCard {
        SectionLabel("Abstände und Radien")
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.Bottom) {
            listOf(4, 8, 12, 16, 20, 24, 32).forEach { size ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(size.dp).background(MaterialTheme.colorScheme.primaryContainer))
                    Text("$size", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            listOf(8, 10, 14, 20, 28).forEach { radius ->
                Box(Modifier.size(44.dp).border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(radius.dp)), contentAlignment = Alignment.Center) {
                    Text("$radius", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
fun CatalogControls() = CatalogPage {
    McasCard {
        SectionLabel("Schaltflächen")
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            PrimaryButton("Speichern", {})
            OutlineButton("Abbrechen", {})
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            TonalButton("Trinken", {}, icon = TablerIcons.Cup)
            TonalButton("Symptom", {}, icon = TablerIcons.Stethoscope)
        }
        ChipGroup {
            SubtleButton("Neuer Code", {}, icon = TablerIcons.Refresh)
            ConfirmDeleteButton("Löschen", "Wirklich löschen?", {}, icon = TablerIcons.Trash)
            ConfirmDeleteButton("Löschen", "Wirklich löschen?", {}, confirming = true)
        }
    }
    McasCard {
        SectionLabel("Eingaben")
        var volume by remember { mutableStateOf("250") }
        LabeledField("Menge", volume, { volume = it }, suffix = "ml", number = true, hint = "1–5000 ml")
        LabeledField("Gewicht morgens", "1000", {}, suffix = "kg", number = true, error = "Erlaubt sind 10–400 kg")
        PickerField("Uhrzeit", "14:45", {}, icon = TablerIcons.Clock)
        SwitchRow("Heute symptomfrei", true, {}, description = "Der Tag zählt in der Analyse als beobachtet – ohne Reaktion.")
        var grade by remember { mutableIntStateOf(3) }
        SegmentedPicker(listOf(1 to "1", 2 to "2", 3 to "3", 4 to "4"), grade, { grade = it }, tone = DomainTones::grade)
    }
    McasCard {
        SectionLabel("Chips")
        ChipGroup {
            ChoiceChip("Flasche · 500 ml", true, {})
            ChoiceChip("Glas · 250 ml", false, {})
            SeverityChip("Flush", 0, Tone.Pink, {})
            SeverityChip("Juckreiz · leicht", 1, Tone.Pink, {})
            SeverityChip("Übelkeit · mittel", 2, Tone.Orange, {})
            SeverityChip("Atemnot · stark", 3, Tone.Cyan, {})
        }
    }
}

@Composable
fun CatalogFeedback() = CatalogPage {
    McasCard {
        SectionLabel("Kennzeichen")
        ChipGroup {
            StatusBadge("verdächtig", Tone.Red, style = BadgeStyle.Filled, icon = TablerIcons.AlertTriangle)
            StatusBadge("beobachten", Tone.Yellow, icon = TablerIcons.Search)
            StatusBadge("Grad 3 – schwer", Tone.Red)
            StatusBadge("Haut", Tone.Pink)
            StatusBadge("Zeit ungefähr", Tone.Gray, style = BadgeStyle.Outline)
            DoctorBadge("mit Arzt besprechen")
        }
    }
    McasCard {
        SectionLabel("Zeitleiste")
        TimelineRow("03:53", TablerIcons.Zzz, Tone.Indigo, "Aufgewacht · 150 ml")
        TimelineRow("07:07", TablerIcons.Pill, Tone.Grape, "Cromoglicinsäure 200 mg")
        TimelineRow("07:31", TablerIcons.ToolsKitchen2, Tone.Orange, "Quark, Haferflocken", details = "Groß")
        TimelineRow("14:45", TablerIcons.Stethoscope, Tone.Pink, "Flush / Rötung · mittel", details = "Zeit ungefähr")
    }
    Notice("Notfall-Labor (mit Arzt abstimmen)", Tone.Red, TablerIcons.FirstAidKit, lines = listOf("Serum-Tryptase am besten 0,5–2 h nach Beginn", "Basiswert frühestens 24 h nach dem Abklingen"))
    Notice("Bei Atemnot oder Kreislaufproblemen: Notruf 112", Tone.Red, TablerIcons.Phone, filled = true)
    Notice("Zertifikat wird nicht geprüft", Tone.Yellow, TablerIcons.ShieldExclamation, text = "Jemand im selben Netz könnte mitlesen. Besser HTTPS oder VPN.")
    ConnectionBanner("Keine Verbindung zum Server", action = "Erneut versuchen")
    McasCard { EmptyState(TablerIcons.Book2, "Noch keine Einträge an diesem Tag.") }
}

@Composable
fun CatalogStructure() = Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    McasTopBar("Reaktionen", subtitle = "Schübe mit Vorgeschichte", actions = {
        androidx.compose.material3.IconButton({}) { androidx.compose.material3.Icon(TablerIcons.Plus, null) }
    })
    Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        McasCard {
            SectionLabel("Schnellerfassen")
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                QuickAddTile("Trinken", TablerIcons.Cup, Tone.Blue, {}, Modifier.weight(1f))
                QuickAddTile("Mahlzeit", TablerIcons.ToolsKitchen2, Tone.Orange, {}, Modifier.weight(1f))
                QuickAddTile("Symptom", TablerIcons.Stethoscope, Tone.Pink, {}, Modifier.weight(1f))
                QuickAddTile("Reaktion", TablerIcons.AlertTriangle, Tone.Red, {}, Modifier.weight(1f))
            }
        }
        McasCard {
            SectionLabel("Listenzeilen")
            NavRow("Notfallausweis", TablerIcons.Id, Tone.Red, {}, description = "Für Rettungsdienst und Praxis")
            NavRow("Lebensmittel", TablerIcons.Apple, Tone.Orange, {}, value = "48")
        }
        // A sheet over the dimmed screen, as it appears in the app.
        Box(
            Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(Radii.lg)).background(Color.Black.copy(alpha = 0.4f)),
            contentAlignment = Alignment.BottomCenter,
        ) {
            SheetSurface("Trinken", onClose = {}, actions = {
                androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    OutlineButton("Abbrechen", {})
                    androidx.compose.foundation.layout.Spacer(Modifier.size(Spacing.xs))
                    PrimaryButton("Speichern", {})
                }
            }) {
                ChipGroup {
                    ChoiceChip("Glas · 250 ml", true, {})
                    ChoiceChip("Flasche · 500 ml", false, {})
                }
            }
        }
        DialogCard("Gerät trennen?", "Die App meldet sich ab; Einträge auf dem Server bleiben erhalten.", icon = TablerIcons.PlugConnectedX) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                SubtleButton("Abbrechen", {})
                PrimaryButton("Trennen", {})
            }
        }
        McasSnackbar("Gespeichert", action = "Rückgängig")
    }
    McasNavigationBar(
        listOf(NavItem("Heute", TablerIcons.LayoutDashboard), NavItem("Verlauf", TablerIcons.Calendar), NavItem("Reaktionen", TablerIcons.AlertTriangle), NavItem("Mehr", TablerIcons.Dots)),
        selected = 0,
        onSelect = {},
    )
}
