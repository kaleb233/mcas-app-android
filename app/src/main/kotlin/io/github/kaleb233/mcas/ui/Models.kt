package io.github.kaleb233.mcas.ui

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Tone

/** The eight entry kinds of the journal with icon, colour family (as in the web app's timeline) and table. */
enum class EntryKind(val icon: ImageVector, val tone: Tone, @StringRes val label: Int, val table: String) {
    Drink(TablerIcons.Cup, Tone.Blue, R.string.kind_drink, "drink_entries"),
    Meal(TablerIcons.ToolsKitchen2, Tone.Orange, R.string.kind_meal, "meal_entries"),
    Medication(TablerIcons.Pill, Tone.Grape, R.string.kind_medication, "medication_entries"),
    Tag(TablerIcons.Tag, Tone.Teal, R.string.kind_tag, "day_tags"),
    Night(TablerIcons.Zzz, Tone.Indigo, R.string.kind_night, "night_entries"),
    Symptom(TablerIcons.Stethoscope, Tone.Pink, R.string.kind_symptom, "symptom_entries"),
    Reaction(TablerIcons.AlertTriangle, Tone.Red, R.string.kind_reaction, "episodes"),

    // Cyan instead of the web's pink: in the quick-add grid it would sit next to two other reds/pinks.
    Vitals(TablerIcons.Heartbeat, Tone.Cyan, R.string.kind_vitals, "vital_entries"),
}
