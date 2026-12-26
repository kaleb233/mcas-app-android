package io.github.kaleb233.mcas.ui.trials

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.TrialDayDto
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialGroupDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.BadgeStyle
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.component.TonalButton
import io.github.kaleb233.mcas.designsystem.component.ToneIcon
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.designsystem.theme.wholeWords
import io.github.kaleb233.mcas.ui.components.Hint
import io.github.kaleb233.mcas.ui.timeText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Where the newest trial of the group stands; once it is over, what the person said about it. */
@Composable
fun TrialStateBadge(group: TrialGroupDto) {
    val verdict = group.verdict
    when (TrialState.of(group)) {
        TrialState.Running -> StatusBadge(stringResource(R.string.trial_state_running), Tone.Teal)
        TrialState.Planned -> StatusBadge(stringResource(R.string.trial_state_planned), Tone.Gray)
        TrialState.Held -> HeldBadge()
        TrialState.Waiting -> StatusBadge(stringResource(R.string.trial_state_waiting, group.day ?: 0, group.days ?: 0), Tone.Gray)
        TrialState.Over -> if (verdict == null) StatusBadge(stringResource(R.string.trial_state_unjudged), Tone.Gray, style = BadgeStyle.Outline) else VerdictBadge(verdict)
    }
}

@Composable
fun HeldBadge() = StatusBadge(stringResource(R.string.trial_state_held), Tone.Red)

@Composable
fun VerdictBadge(verdict: String) = StatusBadge(stringResource(verdictLabel(verdict)), verdictTone(verdict))

/**
 * What the person may say about a trial that is going on: that they did without on [date], or not after all, and that they
 * stop. [done]: the day counts as one of it.
 */
@Composable
fun TrialDayButtons(trial: TrialDto, date: LocalDate, today: LocalDate, done: Boolean, enabled: Boolean, setDay: (done: Boolean) -> Unit, end: () -> Unit) {
    val without = date.toString() in trial.skippedDates
    val buttons = listOfNotNull<@Composable (Modifier) -> Unit>(
        // A day that does not count for another reason is put right where that was entered.
        if (!without && !done) null else { modifier -> OutlineButton(stringResource(dayAction(trial.what, without, date == today)), { setDay(without) }, modifier, enabled = enabled) },
        if (trial.isOver(today)) null else { modifier -> OutlineButton(stringResource(R.string.trial_end), end, modifier, enabled = enabled) },
    )
    if (buttons.isEmpty()) return
    if (LocalDensity.current.fontScale >= 1.5f) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) { for (button in buttons) button(Modifier.fillMaxWidth()) }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) { for (button in buttons) button(Modifier.weight(1f)) }
    }
}

/** What is tried on the day of the screen. It counts by itself, only a day without it has to be said. */
@Composable
fun TrialDayCard(
    item: TrialDayDto,
    today: LocalDate,
    zone: ZoneId,
    catalog: CatalogDto?,
    /** For the hint to stop; null while it is not known, and [unknown] if it could not be loaded. */
    group: TrialGroupDto?,
    unknown: Boolean,
    enabled: Boolean,
    open: () -> Unit,
    setDay: (done: Boolean) -> Unit,
    end: () -> Unit,
) {
    val trial = item.trial
    val texts = trialTexts()
    // One that was planned ahead and does not begin: what to do about it is on its page.
    val held = trial.held
    // Ended at a moment of this day: there is nothing left to say about it.
    val ended = trial.endsAt?.takeIf { item.date == trial.endDate }
    McasCard(onClick = open, highlighted = !held) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ToneIcon(trial.what.icon, trial.what.tone, size = 40.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val title = when {
                    held -> stringResource(R.string.trial_day_held)
                    ended != null -> stringResource(R.string.trial_day_ended, timeText(Instant.ofEpochMilli(ended).atZone(zone).toLocalTime()))
                    else -> stringResource(R.string.trial_day_title, item.day, item.days)
                }
                Text(
                    title.uppercase(),
                    style = MaterialTheme.typography.labelSmall, color = McasTheme.tone(if (held) Tone.Red else Tone.Teal).text,
                )
                Text(texts.name(trial, catalog), style = MaterialTheme.typography.titleMedium.wholeWords())
                if (!held) DayMark(item, texts)
            }
            Icon(TablerIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
        group?.stage(trial)?.let { TrialSafety(group.safety, it, brief = true) }
        // What was known before may be out of date.
        if (unknown && !held && group?.unconfirmed != true) Notice(stringResource(R.string.trial_safety_unknown), Tone.Yellow, TablerIcons.AlertTriangle)
        if (!held && ended == null) TrialDayButtons(trial, LocalDate.parse(item.date), today, item.done, enabled, setDay, end)
    }
}

/** Done as planned, or not on this day. */
@Composable
private fun DayMark(item: TrialDayDto, texts: TrialTexts) {
    val words = listOfNotNull(texts.portion(item.trial).takeIf { item.done }, stringResource(dayLabel(item))).joinToString(" · ")
    if (item.done) {
        Hint(words)
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val color = McasTheme.tone(Tone.Orange).text
            Icon(TablerIcons.X, null, tint = color, modifier = Modifier.size(14.dp))
            Text(words, style = MaterialTheme.typography.bodySmall, color = color)
        }
    }
}

/** A trial can be compared, and the person has not said yet what they make of it. */
@Composable
fun TrialReadyCard(trial: TrialDto, group: TrialGroupDto, catalog: CatalogDto?, open: () -> Unit) {
    val title = stringResource(if (group.result.trials > 0) R.string.trial_ready else R.string.trial_done, trialTexts().name(trial, catalog))
    McasCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ToneIcon(trial.what.icon, trial.what.tone)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall.wholeWords())
            if (LocalDensity.current.fontScale < 1.5f) TonalButton(stringResource(R.string.trial_look), open)
        }
        if (LocalDensity.current.fontScale >= 1.5f) TonalButton(stringResource(R.string.trial_look), open, Modifier.fillMaxWidth())
    }
}
