package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mcas.core.Rules
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.data.reaction.QuickReaction
import io.github.kaleb233.mcas.designsystem.component.ChipGroup
import io.github.kaleb233.mcas.designsystem.component.ChoiceChip
import io.github.kaleb233.mcas.designsystem.component.DoctorBadge
import io.github.kaleb233.mcas.designsystem.component.EmergencyButton
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.GradeButton
import io.github.kaleb233.mcas.designsystem.component.GradeTiles
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.component.SheetSurface
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.component.SubtleButton
import io.github.kaleb233.mcas.designsystem.component.TonalButton
import io.github.kaleb233.mcas.designsystem.component.takesTaps
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.DomainTones
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.gradeHint
import io.github.kaleb233.mcas.ui.gradeLabel
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.reaction.EMERGENCY
import io.github.kaleb233.mcas.ui.reaction.QuickData
import io.github.kaleb233.mcas.ui.timeText
import java.time.Instant
import java.time.ZoneId

/** What the window after the tap can do; [later] closes it and leaves the rest for another time. */
data class QuickActions(
    val beganEarlier: (minutes: Int) -> Unit = {},
    val grade: (Int) -> Unit = {},
    val gradeAgain: () -> Unit = {},
    val over: () -> Unit = {},
    val another: () -> Unit = {},
    val mistake: () -> Unit = {},
    val later: () -> Unit = {},
    val dial: (String) -> Unit = {},
    val openCard: () -> Unit = {},
    val openSymptoms: () -> Unit = {},
    val openApp: () -> Unit = {},
    /** The phone could not keep the tap: once more, with the same time. */
    val retry: () -> Unit = {},
)

/**
 * The window after a tap on the tile, the button on the home screen or the app's icon. The start is kept already; it asks how severe the
 * reaction is and says what has to be said about that. While the phone is [locked] it tells nobody more about a reaction from before than
 * that there is one.
 */
@Composable
fun QuickReactionScreen(
    data: QuickData,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
    zone: ZoneId = ZoneId.systemDefault(),
    now: Long = System.currentTimeMillis(),
    actions: QuickActions = QuickActions(),
) {
    Box(
        modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f))
            // Nothing is lost here: a tap beside the window means later.
            .takesTaps(actions.later).padding(top = 32.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val reaction = data.reaction
        val hidden = locked && data.old
        val title = when {
            data.noJournal -> stringResource(R.string.quick_no_journal)
            reaction == null -> stringResource(R.string.quick_since, clock(data.tappedAt, zone))
            hidden -> stringResource(R.string.quick_goes_on)
            else -> stringResource(R.string.quick_since, clock(reaction.start, zone))
        }
        // Nothing but the dimmed screen for the moment until the phone has kept it.
        if (reaction == null && !data.noJournal && data.problem == null) return@Box
        // All four grades have to be on the screen: where the font is large for it, their hints go and the buttons scroll along; in landscape
        // they stand side by side.
        val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
        val room = when {
            height >= ROOM * (1 + LocalDensity.current.fontScale) -> Room.Full
            height >= LOW -> Room.Tight
            else -> Room.Low
        }
        val roomy = room == Room.Full
        Box(Modifier.widthIn(max = 560.dp).semantics { paneTitle = title }.takesTaps()) {
            SheetSurface(
                title, actions.later, closeLabel = stringResource(R.string.quick_later), attention = data.problem ?: data.told.takeIf { it },
                actions = if (roomy) ({ Buttons(data, hidden, actions) }) else null,
            ) {
                data.problem?.let { problem ->
                    Notice(stringResource(R.string.quick_not_kept), Tone.Red, TablerIcons.AlertCircle, text = notKept(problem, reaction == null))
                }
                when {
                    data.noJournal -> Text(stringResource(R.string.quick_no_journal_text), style = MaterialTheme.typography.bodyMedium)
                    reaction == null -> Unit
                    data.told && reaction.grade != null -> Told(reaction.grade, locked, actions)
                    else -> Ask(reaction, data, hidden, room, zone, now, actions)
                }
                if (!roomy) Buttons(data, hidden, actions)
            }
        }
    }
}

/** Why the phone has not kept it, and what helps; the start is gone unless the person remembers it. */
@Composable
private fun notKept(problem: Problem, start: Boolean): String = listOfNotNull(
    problemText(problem, LocalResources.current).title + ".",
    if (start) stringResource(R.string.quick_not_kept_time) else null,
    stringResource(if (problem == Problem.Local(LocalReason.StorageFull)) R.string.quick_not_kept_space else R.string.quick_not_kept_again),
).joinToString(" ")

/** How severe it is, and before there is an entry also when it began. */
@Composable
private fun Ask(reaction: QuickReaction, data: QuickData, hidden: Boolean, room: Room, zone: ZoneId, now: Long, actions: QuickActions) {
    val grade = reaction.grade.takeUnless { hidden }
    if (grade == EMERGENCY) EmergencyButton(stringResource(R.string.quick_call), { actions.dial(EMERGENCY_CALL) })
    if (reaction.grade == null && !hidden) Earlier(reaction, zone, now, actions.beganEarlier)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(stringResource(if (grade == null && !hidden) R.string.quick_how else R.string.quick_how_now))
        if (room == Room.Low) {
            GradeTiles(gradeOptions(), actions.grade, selected = grade)
        } else for ((level, word, spoken) in gradeOptions()) {
            GradeButton(
                level, word, if (room == Room.Full) stringResource(if (level == EMERGENCY) R.string.grade_hint_4_short else gradeHint(level)) else null, spoken,
                onClick = { actions.grade(level) }, selected = level == grade,
            )
        }
    }
    if (grade != null && (reaction.critical || Rules.discussWithDoctor(grade, emptyList()))) DoctorBadge(stringResource(R.string.reaction_doctor))
    if (data.canBeAnother) OutlineButton(stringResource(R.string.quick_another, clock(data.tappedAt, zone)), actions.another, Modifier.fillMaxWidth(), icon = TablerIcons.Plus)
}

/** Right after the tap relative to now; later, when the notification brought the person back, as times. */
@Composable
private fun Earlier(reaction: QuickReaction, zone: ZoneId, now: Long, choose: (minutes: Int) -> Unit) {
    val fresh = now - reaction.tappedAt < FRESH_MS
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(stringResource(R.string.quick_earlier))
        ChipGroup {
            for (minutes in EARLIER_MIN) {
                val at = reaction.tappedAt - minutes * 60_000L
                val label = when {
                    !fresh -> clock(at, zone)
                    minutes == 0 -> stringResource(R.string.quick_now)
                    minutes == EARLIER_MIN[1] -> stringResource(R.string.quick_minutes_ago, minutes)
                    minutes % 60 == 0 -> stringResource(R.string.quick_hours, minutes / 60)
                    else -> stringResource(R.string.quick_minutes, minutes)
                }
                ChoiceChip(label, reaction.start == at, { choose(minutes) })
            }
        }
    }
}

/** What has to be said about a severe reaction, right after the person called it that (ADR 0008). */
@Composable
private fun Told(grade: Int, locked: Boolean, actions: QuickActions) {
    if (grade < EMERGENCY) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            StatusBadge(stringResource(gradeLabel(grade)), DomainTones.grade(grade), caps = false)
            DoctorBadge(stringResource(R.string.reaction_doctor))
        }
        LabNotice()
        TonalButton(stringResource(R.string.quick_symptoms), actions.openSymptoms, Modifier.fillMaxWidth(), icon = TablerIcons.Stethoscope)
        return
    }
    Notice(stringResource(R.string.reaction_emergency_title), Tone.Red, TablerIcons.AlertTriangle, text = stringResource(R.string.reaction_emergency_text))
    EmergencyButton(stringResource(R.string.quick_call), { actions.dial(EMERGENCY_CALL) })
    if (locked) Text(stringResource(R.string.quick_call_locked), style = MaterialTheme.typography.bodyMedium)
    OutlineButton(stringResource(R.string.card_title), actions.openCard, Modifier.fillMaxWidth(), icon = TablerIcons.Id)
}

/** Which samples help to find out what it was, as in the sheet of a reaction. */
@Composable
fun LabNotice() = Notice(
    stringResource(R.string.reaction_lab_title), Tone.Red, TablerIcons.FirstAidKit,
    lines = listOf(
        stringResource(R.string.reaction_lab_1), stringResource(R.string.reaction_lab_2),
        stringResource(R.string.reaction_lab_3), stringResource(R.string.reaction_lab_4),
    ),
)

/** What is left to do at the bottom of the window. */
@Composable
private fun Buttons(data: QuickData, hidden: Boolean, actions: QuickActions) {
    val reaction = data.reaction
    // Below each other where a large font needs the room.
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(Spacing.xs), itemVerticalAlignment = Alignment.CenterVertically) {
        when {
            data.noJournal -> {
                SubtleButton(stringResource(R.string.action_close), actions.later)
                PrimaryButton(stringResource(R.string.quick_open_app), actions.openApp)
            }
            reaction == null -> {
                SubtleButton(stringResource(R.string.action_close), actions.later)
                PrimaryButton(stringResource(R.string.action_retry), actions.retry, icon = TablerIcons.Refresh)
            }
            data.told -> {
                SubtleButton(stringResource(R.string.quick_change_grade), actions.gradeAgain)
                OutlineButton(stringResource(R.string.action_close), actions.later)
            }
            reaction.grade == null -> {
                // Whoever cannot see since when it goes on would mean the tap of this moment, and lose the start with it.
                if (hidden) Spacer(Modifier) else SubtleButton(stringResource(R.string.quick_mistake), actions.mistake)
                SubtleButton(stringResource(R.string.quick_later), actions.later)
            }
            else -> {
                SubtleButton(stringResource(R.string.action_close), actions.later)
                PrimaryButton(stringResource(R.string.quick_over), actions.over, icon = TablerIcons.Check)
            }
        }
    }
}

@Composable
private fun clock(at: Long, zone: ZoneId): String = timeText(Instant.ofEpochMilli(at).atZone(zone).toLocalTime())

/** The number for emergencies in Europe. */
const val EMERGENCY_CALL = "112"

private val EARLIER_MIN = listOf(0, 15, 30, 60)

/** What the window has room for: everything, the four grades below each other without their hints, or only side by side. */
private enum class Room { Full, Tight, Low }

/** Half the height that everything needs with the usual font; with a larger one the second half grows. */
private val ROOM = 320.dp

/** A phone in landscape or half a screen is lower than this, any other is not. */
private val LOW = 480.dp

/** As long as "now" is true enough. */
private const val FRESH_MS = 2 * 60_000L
