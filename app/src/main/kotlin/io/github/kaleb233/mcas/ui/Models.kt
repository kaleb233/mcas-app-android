package io.github.kaleb233.mcas.ui

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Tone

/** The eight entry kinds of the journal with icon and colour family (as in the web app's timeline). */
enum class EntryKind(val icon: ImageVector, val tone: Tone, @StringRes val label: Int) {
    Drink(TablerIcons.Cup, Tone.Blue, R.string.kind_drink),
    Meal(TablerIcons.ToolsKitchen2, Tone.Orange, R.string.kind_meal),
    Medication(TablerIcons.Pill, Tone.Grape, R.string.kind_medication),
    Tag(TablerIcons.Tag, Tone.Teal, R.string.kind_tag),
    Night(TablerIcons.Zzz, Tone.Indigo, R.string.kind_night),
    Symptom(TablerIcons.Stethoscope, Tone.Pink, R.string.kind_symptom),
    Reaction(TablerIcons.AlertTriangle, Tone.Red, R.string.kind_reaction),

    // Cyan instead of the web's pink: in the quick-add grid it would sit next to two other reds/pinks.
    Vitals(TablerIcons.Heartbeat, Tone.Cyan, R.string.kind_vitals),
}
