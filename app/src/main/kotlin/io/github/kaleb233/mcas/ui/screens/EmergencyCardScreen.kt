package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.SectionLabel
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Radii
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.EmergencyProfile
import io.github.kaleb233.mcas.ui.Person
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.formatDate

/**
 * The emergency card on screen (ADR 0015): only what the person entered in the profile – never a suggested diagnosis
 * or dose. Printing comes with the report in a later phase.
 */
@Composable
fun EmergencyCardScreen(profile: EmergencyProfile, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(), onBack: () -> Unit = {}) {
    val locale = currentLocale
    val red = McasTheme.tone(Tone.Red)
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(stringResource(R.string.card_title), onBack = onBack, backLabel = stringResource(R.string.action_back))
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Surface(
                shape = RoundedCornerShape(Radii.lg),
                color = McasTheme.extra.card,
                border = BorderStroke(2.dp, red.outline),
            ) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().background(red.filled).padding(horizontal = Spacing.md, vertical = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(TablerIcons.FirstAidKit, null, tint = red.onFilled, modifier = Modifier.size(20.dp))
                        // One line that shrinks: the emergency number on the right must always stay whole.
                        val titleStyle = MaterialTheme.typography.labelLarge
                        BasicText(
                            stringResource(R.string.card_title).uppercase(locale),
                            style = titleStyle.copy(color = red.onFilled),
                            maxLines = 1,
                            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = titleStyle.fontSize),
                            modifier = Modifier.weight(1f).padding(start = Spacing.xs, end = Spacing.xs),
                        )
                        Icon(TablerIcons.Phone, null, tint = red.onFilled, modifier = Modifier.size(18.dp))
                        Text(
                            "${stringResource(R.string.card_emergency_call)} 112",
                            style = MaterialTheme.typography.titleSmall,
                            color = red.onFilled,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                    Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(profile.name, style = MaterialTheme.typography.titleLarge)
                        val born = "${stringResource(R.string.card_born)} ${formatDate(profile.birthDate, locale)}"
                        val blood = profile.bloodType?.let { " · ${stringResource(R.string.card_blood_type)} $it" }.orEmpty()
                        Text(born + blood, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            McasCard {
                SectionLabel(stringResource(R.string.card_diagnoses))
                for (diagnosis in profile.diagnoses) {
                    val prefix = if (diagnosis.suspected) "${stringResource(R.string.card_suspected)} " else ""
                    val since = diagnosis.since?.let { " (${stringResource(R.string.card_since)} $it)" }.orEmpty()
                    Text(prefix + diagnosis.text + since, style = MaterialTheme.typography.bodyLarge)
                }
            }
            McasCard {
                SectionLabel(stringResource(R.string.card_emergency_meds))
                for (medication in profile.medications) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(listOfNotNull(medication.name, medication.dose).joinToString(" · "), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        medication.instructions?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            McasCard {
                SectionLabel(stringResource(R.string.card_intolerances))
                for (intolerance in profile.intolerances) {
                    // Flows: a long substance takes the line and the badges move below, never splitting the word.
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(intolerance.substance, style = MaterialTheme.typography.bodyLarge)
                        StatusBadge(stringResource(intolerance.kind.label), Tone.Gray)
                        if (intolerance.severe) StatusBadge(stringResource(R.string.card_severe), Tone.Red, icon = TablerIcons.AlertTriangle)
                    }
                }
            }
            McasCard {
                SectionLabel(stringResource(R.string.card_contacts))
                for (contact in profile.contacts) PersonRow(contact)
                SectionLabel(stringResource(R.string.card_doctors))
                for (doctor in profile.doctors) PersonRow(doctor)
            }
            Text(
                "${stringResource(R.string.card_not_certificate)} · ${stringResource(R.string.card_as_of, formatDate(profile.asOf, locale))}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(stringResource(R.string.card_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PersonRow(person: Person) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(listOfNotNull(person.name, person.role).joinToString(" · "), style = MaterialTheme.typography.bodyLarge)
        person.phone?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(TablerIcons.Phone, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
