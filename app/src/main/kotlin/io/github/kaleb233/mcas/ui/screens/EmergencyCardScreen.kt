package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.ProfileDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.ConnectionBanner
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.component.SectionLabel
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Radii
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.card.CardData
import io.github.kaleb233.mcas.ui.card.EmergencyCardViewModel
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.formatDate
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.standing.standingTexts
import io.github.kaleb233.mcas.ui.trials.trialTexts
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class CardActions(
    val back: () -> Unit = {},
    /** Opens the profile, where everything on the card is entered. */
    val edit: () -> Unit = {},
    /** Opens the phone app with the number (never calls by itself). */
    val dial: (String) -> Unit = {},
    val retry: () -> Unit = {},
)

/** Long words of the person's own texts break with a hyphen at a syllable, not in the middle of a letter group. */
private fun TextStyle.readable(): TextStyle = copy(hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph)

/**
 * The emergency card on screen (ADR 0015), online only: everything the person entered in the profile, the running
 * therapy phases and the excipients from the catalogue – never shortened, never a suggested diagnosis or dose.
 */
@Composable
fun EmergencyCardScreen(
    data: CardData,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    zone: ZoneId = ZoneId.systemDefault(),
    actions: CardActions = CardActions(),
) {
    val res = LocalResources.current
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val profile = data.profile
        McasTopBar(stringResource(R.string.card_title), onBack = actions.back, backLabel = stringResource(R.string.action_back)) {
            if (profile != null && !data.empty) IconButton(actions.edit) { Icon(TablerIcons.Pencil, stringResource(R.string.profile_edit)) }
        }
        when {
            !data.online && profile != null -> ConnectionBanner(stringResource(R.string.offline_banner), action = stringResource(R.string.action_retry), onAction = actions.retry)
            data.problem != null && profile != null ->
                ConnectionBanner(problemText(data.problem, res).title, action = stringResource(R.string.action_retry), onAction = actions.retry)
        }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            when {
                profile == null && (data.problem != null || !data.online) -> {
                    // Online only: without the server there is no card (nothing is kept on the phone).
                    Notice(stringResource(R.string.card_offline_title), Tone.Yellow, TablerIcons.WifiOff, text = stringResource(R.string.card_offline_text))
                    data.problem?.let { problem ->
                        Text(problemText(problem, res, offline = !data.online).title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlineButton(stringResource(R.string.action_retry), actions.retry, icon = TablerIcons.Refresh)
                }
                profile == null -> Text(stringResource(R.string.label_loading), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                data.empty -> {
                    Header(profile, actions)
                    Notice(stringResource(R.string.card_empty_title), Tone.Blue, TablerIcons.InfoCircle, text = stringResource(R.string.card_hint))
                    PrimaryButton(stringResource(R.string.profile_fill), actions.edit, Modifier.fillMaxWidth(), icon = TablerIcons.Pencil)
                }
                else -> Card(data, profile, zone, actions)
            }
        }
    }
}

@Composable
private fun Card(data: CardData, profile: ProfileDto, zone: ZoneId, actions: CardActions) {
    val locale = currentLocale
    val body = MaterialTheme.typography.bodyLarge.readable()
    val small = MaterialTheme.typography.bodySmall.readable()
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val catalog: CatalogDto? = data.catalog
    val meds = catalog?.medications.orEmpty().associateBy { it.id }
    Header(profile, actions)
    if (profile.diagnoses.isNotEmpty()) {
        Section(stringResource(R.string.card_diagnoses)) {
            for (diagnosis in profile.diagnoses) {
                val prefix = if (diagnosis.status == "SUSPECTED") "${stringResource(R.string.card_suspected)}: " else ""
                val since = diagnosis.since?.let { " (${stringResource(R.string.card_since)} $it)" }.orEmpty()
                Text(prefix + diagnosis.text + since, style = body)
            }
        }
    }
    profile.emergencyPlan?.let { plan ->
        Section(stringResource(R.string.card_plan)) {
            Text(plan, style = body)
            val by = listOfNotNull(
                profile.emergencyPlanAuthor?.let { stringResource(R.string.card_plan_by, it) },
                profile.emergencyPlanDate?.let { stringResource(R.string.card_as_of, formatDate(LocalDate.parse(it), locale)) },
            )
            if (by.isNotEmpty()) Text(by.joinToString(", "), style = small, color = dim)
        }
    }
    if (profile.emergencyMeds.isNotEmpty()) {
        Section(stringResource(R.string.card_emergency_meds)) {
            for (medication in profile.emergencyMeds) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(listOfNotNull(medication.name, medication.dose).joinToString(" – "), style = body, fontWeight = FontWeight.SemiBold)
                    medication.instructions?.let { Text(it, style = small, color = dim) }
                    medication.medicationDefId?.let { meds[it]?.excipients }?.let {
                        Text("${stringResource(R.string.card_excipients)}: $it", style = small, color = dim)
                    }
                }
            }
        }
    }
    val onTop = data.tried.filter { trial -> data.phases.none { it.medicationDefId == trial.medicationDefId } }
    if (data.phases.isNotEmpty() || onTop.isNotEmpty()) {
        val texts = standingTexts()
        val trials = trialTexts()
        Section(stringResource(R.string.card_regular_meds)) {
            for (phase in data.phases) {
                val med = meds[phase.medicationDefId]
                val line = listOfNotNull(
                    listOfNotNull(med?.name ?: "?", texts.dose(phase.dose, med?.unit)).joinToString(" "),
                    texts.often(phase),
                ).joinToString(", ")
                val trial = data.tried.firstOrNull { it.medicationDefId == phase.medicationDefId }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(line, style = body)
                    // Beside the plan: what is taken now.
                    if (trial != null) Text(trials.now(trial, med?.unit, data.today), style = body, fontWeight = FontWeight.SemiBold)
                    med?.excipients?.let { Text("${stringResource(R.string.card_excipients)}: $it", style = small, color = dim) }
                }
            }
            for (trial in onTop) {
                val med = meds[trial.medicationDefId]
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(med?.name ?: "?", style = body)
                    Text(trials.now(trial, med?.unit, data.today), style = body, fontWeight = FontWeight.SemiBold)
                    med?.excipients?.let { Text("${stringResource(R.string.card_excipients)}: $it", style = small, color = dim) }
                }
            }
        }
    }
    if (profile.intolerances.isNotEmpty()) {
        Section(stringResource(R.string.card_intolerances)) {
            for (intolerance in EmergencyCardViewModel.sortIntolerances(profile.intolerances)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    IntoleranceLine(intolerance.substance, intolerance.kind, intolerance.severe)
                    intolerance.reaction?.let { Text(it, style = small, color = dim) }
                }
            }
        }
    }
    profile.anesthesiaNotes?.let { Section(stringResource(R.string.card_anesthesia)) { Text(it, style = body) } }
    if (profile.contacts.isNotEmpty() || profile.doctors.isNotEmpty()) {
        McasCard {
            if (profile.contacts.isNotEmpty()) {
                SectionLabel(stringResource(R.string.card_contacts))
                for (contact in profile.contacts) PersonRow(contact.name, contact.relation, contact.phone, null, actions)
            }
            if (profile.doctors.isNotEmpty()) {
                SectionLabel(stringResource(R.string.card_doctors))
                for (doctor in profile.doctors) PersonRow(doctor.name, doctor.specialty, doctor.phone, doctor.address, actions)
            }
        }
    }
    profile.notes?.let { Section(stringResource(R.string.card_notes)) { Text(it, style = body) } }
    val asOf = profile.updatedAt?.let { formatDate(Instant.ofEpochMilli(it).atZone(zone).toLocalDate(), locale) } ?: "–"
    Text(
        "${stringResource(R.string.card_not_certificate)} · ${stringResource(R.string.card_as_of, asOf)}",
        style = MaterialTheme.typography.bodySmall,
        color = dim,
    )
    Text(stringResource(R.string.card_hint), style = MaterialTheme.typography.bodySmall, color = dim)
}

/** Red band with the emergency number, name, birth date and blood type; band items wrap rather than shrink. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(profile: ProfileDto, actions: CardActions) {
    val locale = currentLocale
    val red = McasTheme.tone(Tone.Red)
    Surface(shape = RoundedCornerShape(Radii.lg), color = McasTheme.extra.card, border = BorderStroke(2.dp, red.outline)) {
        Column {
            FlowRow(
                Modifier.fillMaxWidth().background(red.filled).padding(horizontal = Spacing.md, vertical = Spacing.sm),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Icon(TablerIcons.FirstAidKit, null, tint = red.onFilled, modifier = Modifier.size(20.dp))
                    Text(stringResource(R.string.card_title).uppercase(locale), style = MaterialTheme.typography.labelLarge, color = red.onFilled)
                }
                Row(
                    Modifier.clickable(role = Role.Button) { actions.dial("112") },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(TablerIcons.Phone, null, tint = red.onFilled, modifier = Modifier.size(18.dp))
                    Text("${stringResource(R.string.card_emergency_call)} 112", style = MaterialTheme.typography.titleSmall, color = red.onFilled)
                }
            }
            val parts = listOfNotNull(
                profile.birthDate?.let { "${stringResource(R.string.card_born)} ${formatDate(LocalDate.parse(it), locale)}" },
                profile.bloodType?.let { "${stringResource(R.string.card_blood_type)} ${it.replace('-', '−')}" },
            )
            if (profile.name != null || parts.isNotEmpty()) {
                Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(profile.name ?: "–", style = MaterialTheme.typography.titleLarge.readable())
                    if (parts.isNotEmpty()) Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    McasCard {
        SectionLabel(title)
        content()
    }
}

/** A long substance takes the line and the badges move below, never splitting the word. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IntoleranceLine(substance: String, kind: String, severe: Boolean) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(substance, style = MaterialTheme.typography.bodyLarge.readable(), fontWeight = if (severe) FontWeight.SemiBold else FontWeight.Normal)
        StatusBadge(stringResource(kindLabel(kind)), Tone.Gray)
        if (severe) StatusBadge(stringResource(R.string.card_severe), Tone.Red, icon = TablerIcons.AlertTriangle)
    }
}

private fun kindLabel(kind: String): Int = when (kind) {
    "DRUG" -> R.string.card_kind_drug
    "EXCIPIENT" -> R.string.card_kind_excipient
    "FOOD" -> R.string.card_kind_food
    else -> R.string.card_kind_other
}

@Composable
private fun PersonRow(name: String, role: String?, phone: String?, address: String?, actions: CardActions) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(listOfNotNull(name, role).joinToString(" · "), style = MaterialTheme.typography.bodyLarge.readable())
        phone?.let {
            Row(
                Modifier.clickable(role = Role.Button) { actions.dial(it) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(TablerIcons.Phone, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        address?.let { Text(it, style = MaterialTheme.typography.bodySmall.readable(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
