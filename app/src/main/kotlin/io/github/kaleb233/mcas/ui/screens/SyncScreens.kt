package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.EpisodeDto
import com.mcas.core.sync.SyncAnswer
import com.mcas.core.sync.SyncIssue
import com.mcas.core.sync.SyncQuestion
import com.mcas.core.sync.SyncSide
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.TrustMode
import io.github.kaleb233.mcas.data.ServerStatus
import io.github.kaleb233.mcas.data.StoredPairing
import io.github.kaleb233.mcas.designsystem.component.CardTitle
import io.github.kaleb233.mcas.designsystem.component.ChoiceCard
import io.github.kaleb233.mcas.designsystem.component.ConfirmDeleteButton
import io.github.kaleb233.mcas.designsystem.component.EmptyState
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.NavRow
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.component.SectionLabel
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.component.SubtleButton
import io.github.kaleb233.mcas.designsystem.component.ToneIcon
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.local.HeldDays
import io.github.kaleb233.mcas.local.SyncState
import io.github.kaleb233.mcas.ui.LocalClock24
import io.github.kaleb233.mcas.ui.currentLocale
import io.github.kaleb233.mcas.ui.formatDate
import io.github.kaleb233.mcas.ui.formatInt
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.sync.IssueTexts
import io.github.kaleb233.mcas.ui.sync.JoinPageState
import io.github.kaleb233.mcas.ui.sync.LoadPageState
import io.github.kaleb233.mcas.ui.sync.SettleItemState
import io.github.kaleb233.mcas.ui.sync.SettleState
import io.github.kaleb233.mcas.ui.sync.SyncInfo
import io.github.kaleb233.mcas.ui.sync.SyncNotice
import io.github.kaleb233.mcas.ui.sync.SyncPageState
import io.github.kaleb233.mcas.ui.sync.ValueLine
import java.time.ZoneId
import kotlin.math.abs

/** A page with a title, an optional way back and scrolling content. */
@Composable
private fun Page(title: String, back: (() -> Unit)?, modifier: Modifier, scroll: ScrollState, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(title, onBack = back, backLabel = stringResource(R.string.action_back))
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
            content = content,
        )
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Body(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

// ---- Loading ---------------------------------------------------------------------------------------

data class LoadActions(val retry: () -> Unit = {}, val cancel: () -> Unit = {})

/** The server's data on its way to this phone: how far it is, or why it stopped – and the way back. */
@Composable
fun LoadScreen(state: LoadPageState, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(), actions: LoadActions = LoadActions()) {
    val locale = currentLocale
    Page(stringResource(R.string.sync_load_title), back = null, modifier, scroll) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ToneIcon(TablerIcons.DatabaseImport, Tone.Teal, size = 40.dp)
            Text(stringResource(R.string.sync_load_text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
        if (state.replaces) Hint(stringResource(R.string.sync_load_keeps))
        val (loaded, total) = state.progress.loaded to state.progress.total
        McasCard {
            LinearProgressIndicator(progress = { if (total == null || total == 0) 0f else loaded.toFloat() / total }, modifier = Modifier.fillMaxWidth())
            Text(
                if (total == null) stringResource(R.string.sync_load_connecting) else stringResource(R.string.sync_load_progress, formatInt(loaded, locale), formatInt(total, locale)),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        state.problem?.let { problem ->
            val text = problemText(problem, LocalResources.current)
            val full = problem is Problem.Local && problem.reason == LocalReason.StorageFull
            Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = if (full) stringResource(R.string.sync_load_full_text) else text.text)
            PrimaryButton(stringResource(R.string.action_retry), actions.retry, Modifier.fillMaxWidth(), icon = TablerIcons.Refresh, enabled = !state.cancelling)
        }
        SubtleButton(stringResource(if (state.replaces) R.string.action_cancel else R.string.sync_load_online), actions.cancel)
    }
}

/** From client mode: what changes when the data is kept on this phone, too. */
@Composable
fun SyncStartScreen(
    modifier: Modifier = Modifier,
    available: Boolean = true,
    scroll: ScrollState = rememberScrollState(),
    onBack: () -> Unit = {},
    onStart: () -> Unit = {},
) {
    Page(stringResource(R.string.sync_start_title), onBack, modifier, scroll) {
        McasCard {
            for ((icon, text) in listOf(
                TablerIcons.WifiOff to R.string.sync_start_offline,
                TablerIcons.Refresh to R.string.sync_start_open,
                TablerIcons.InfoCircle to R.string.sync_start_ask,
                TablerIcons.Server to R.string.sync_start_server,
            )) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ToneIcon(icon, Tone.Teal)
                    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
            }
        }
        Notice(stringResource(R.string.sync_start_privacy_title), Tone.Yellow, TablerIcons.Lock, text = stringResource(R.string.sync_start_privacy_text))
        PrimaryButton(stringResource(R.string.sync_load_title), onStart, Modifier.fillMaxWidth(), icon = TablerIcons.DatabaseImport, enabled = available)
        if (!available) Hint(stringResource(R.string.setup_mode_standalone_unavailable))
    }
}

// ---- Joining this phone's own data with the server's -----------------------------------------------

data class JoinActions(
    val back: () -> Unit = {},
    val retry: () -> Unit = {},
    val start: () -> Unit = {},
    val pairAgain: () -> Unit = {},
    val drop: (force: Boolean) -> Unit = {},
)

/** Before this phone's own data is joined with the server's: what is on both sides, what becomes of it, and the start. */
@Composable
fun JoinScreen(state: JoinPageState, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(), actions: JoinActions = JoinActions()) {
    val res = LocalResources.current
    val locale = currentLocale
    val preview = state.preview
    val invalid = (state.problem as? Problem.Server)?.pairingInvalid == true
    Page(stringResource(R.string.join_title), actions.back, modifier, scroll) {
        McasCard {
            CardTitle(stringResource(R.string.join_sides))
            val asking = if (state.problem == null) stringResource(R.string.join_asking) else null
            JoinSide(TablerIcons.DeviceMobile, stringResource(R.string.settle_phone), preview?.phone, asking)
            JoinSide(TablerIcons.Server, stringResource(R.string.settle_server), preview?.server, asking, address = state.pairing?.baseUrl)
        }
        if (invalid) {
            Notice(stringResource(R.string.pairing_invalid_title), Tone.Red, TablerIcons.PlugConnectedX, text = stringResource(R.string.pairing_invalid_text))
            PrimaryButton(stringResource(R.string.pairing_invalid_action), actions.pairAgain, Modifier.fillMaxWidth(), icon = TablerIcons.Qrcode)
        } else {
            state.problem?.let { problem ->
                val text = problemText(problem, res)
                Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
                OutlineButton(stringResource(R.string.action_retry), actions.retry, Modifier.fillMaxWidth(), icon = TablerIcons.Refresh)
            }
        }
        if (preview != null && (preview.known || preview.same)) {
            Notice(
                stringResource(R.string.join_known_title), Tone.Blue, TablerIcons.InfoCircle,
                text = stringResource(if (preview.known) R.string.join_known_text else R.string.join_same_text),
            )
        } else if (preview != null && preview.both > 0) {
            Notice(
                pluralStringResource(R.plurals.join_both, preview.both, formatInt(preview.both, locale)), Tone.Yellow, TablerIcons.AlertTriangle,
                text = stringResource(R.string.join_both_text),
            )
        }
        McasCard {
            CardTitle(stringResource(R.string.join_how))
            for ((icon, text) in listOf(
                TablerIcons.Refresh to R.string.join_how_all,
                TablerIcons.Tag to R.string.join_how_names,
                TablerIcons.HelpCircle to R.string.join_how_ask,
                TablerIcons.History to R.string.join_how_kept,
                TablerIcons.Clock to R.string.sync_start_open,
                TablerIcons.Server to R.string.sync_start_server,
            )) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ToneIcon(icon, Tone.Teal)
                    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
            }
        }
        state.startProblem?.let { Notice(stringResource(R.string.join_failed), Tone.Red, TablerIcons.AlertCircle, text = startProblemText(it)) }
        if (!invalid) {
            PrimaryButton(
                stringResource(if (state.starting) R.string.join_starting else R.string.join_start), actions.start, Modifier.fillMaxWidth(),
                icon = TablerIcons.Refresh, enabled = preview != null && !state.starting && !state.ending,
            )
        }
        McasCard {
            CardTitle(stringResource(R.string.join_drop_title))
            Body(stringResource(R.string.join_drop_text))
            // Once it has started, there is nothing left to take back here.
            if (!state.starting) DisconnectButtons(state.ending, state.endProblem, actions.drop)
        }
    }
}

/** Why both could not be joined; nothing has changed then. */
@Composable
private fun startProblemText(problem: Problem.Local): String =
    if (problem.reason == LocalReason.StorageFull) stringResource(R.string.join_failed_full) else problemText(problem, LocalResources.current).text.orEmpty()

/** One side: on how many days it has entries, and from when to when. */
@Composable
private fun JoinSide(icon: ImageVector, name: String, days: HeldDays?, asking: String?, address: String? = null) {
    val locale = currentLocale
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm), modifier = Modifier.semantics(mergeDescendants = true) {}) {
        ToneIcon(icon, Tone.Teal)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            address?.let { Hint(it) }
            when {
                days == null -> asking?.let { Hint(it) }
                days.count == 0 -> Body(stringResource(R.string.join_nothing))
                else -> {
                    Body(pluralStringResource(R.plurals.join_days, days.count, formatInt(days.count, locale)))
                    val (first, last) = formatDate(days.first!!, locale) to formatDate(days.last!!, locale)
                    Hint(if (first == last) first else stringResource(R.string.join_range, first, last))
                }
            }
        }
    }
}

/** Disconnecting at the server, in two steps; if it does not answer, on this phone only. */
@Composable
private fun DisconnectButtons(ending: Boolean, problem: Problem?, disconnect: (force: Boolean) -> Unit) {
    if (problem != null) {
        Notice(stringResource(R.string.settings_disconnect_failed), Tone.Red, TablerIcons.AlertCircle, text = problemText(problem, LocalResources.current).title)
        OutlineButton(stringResource(R.string.settings_disconnect_local), { disconnect(true) })
    }
    if (!ending && problem == null) {
        ConfirmDeleteButton(
            stringResource(R.string.settings_disconnect), stringResource(R.string.settings_disconnect_confirm), { disconnect(false) }, icon = TablerIcons.PlugConnectedX,
        )
    }
    if (ending) Hint(stringResource(R.string.settings_disconnecting))
}

// ---- The page "Sync" -------------------------------------------------------------------------------

data class SyncActions(
    val back: () -> Unit = {},
    val syncNow: () -> Unit = {},
    val settle: () -> Unit = {},
    val pairAgain: () -> Unit = {},
    val join: () -> Unit = {},
    val takeServer: () -> Unit = {},
    val onlineOnly: () -> Unit = {},
    val leaveServer: (force: Boolean) -> Unit = {},
)

/** Where the sync stands, what the person has to decide, the server behind it, and how to end it. */
@Composable
fun SyncScreen(
    state: SyncPageState,
    now: Long,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    zone: ZoneId = ZoneId.systemDefault(),
    actions: SyncActions = SyncActions(),
) {
    val res = LocalResources.current
    val sync = state.info.state
    val notice = SyncNotice.of(state.info, now)
    Page(stringResource(R.string.sync_title), actions.back, modifier, scroll) {
        when (notice) {
            SyncNotice.Unpaired -> {
                Notice(stringResource(R.string.sync_unpaired_title), Tone.Red, TablerIcons.PlugConnectedX, text = stringResource(R.string.sync_unpaired_text))
                PrimaryButton(stringResource(R.string.pairing_invalid_action), actions.pairAgain, Modifier.fillMaxWidth(), icon = TablerIcons.Qrcode)
            }
            SyncNotice.Replaced -> ReplacedCard(state, actions)
            is SyncNotice.Incompatible -> problemText(notice.problem, res).let { Notice(it.title, Tone.Yellow, TablerIcons.AlertTriangle, text = it.text) }
            else -> Unit
        }
        McasCard {
            SyncBadge(state.info)
            LastSync(sync, zone)
            if (sync.toLoad > 0) Body(pluralStringResource(R.plurals.sync_to_load, sync.toLoad, formatInt(sync.toLoad, currentLocale)))
            if (sync.pending > 0) {
                Body(pluralStringResource(R.plurals.sync_pending, sync.pending, sync.pending))
                sync.pendingSince?.let { Hint(stringResource(R.string.sync_pending_since, dateTimeText(it, zone))) }
            }
            if (sync.running && sync.lastSuccess == null) Hint(stringResource(R.string.sync_first_text))
            // The decisions above say why it stopped; everything else is a connection that comes back by itself.
            if (sync.problem != null && notice !is SyncNotice.Replaced && notice !is SyncNotice.Unpaired && notice !is SyncNotice.Incompatible) {
                val text = problemText(sync.problem!!, res, offline = !state.online)
                Notice(text.title, Tone.Yellow, TablerIcons.WifiOff, text = text.text.takeIf { state.online })
            }
            // While it waits for a decision or for a pairing, another run changes nothing.
            if (notice != SyncNotice.Unpaired && notice != SyncNotice.Replaced) {
                PrimaryButton(
                    stringResource(if (sync.running) R.string.sync_running else R.string.sync_now), actions.syncNow, Modifier.fillMaxWidth(),
                    icon = TablerIcons.Refresh, enabled = !sync.running,
                )
            }
            if (sync.issues.isNotEmpty()) SettleRow(sync, actions.settle)
        }
        state.info.pairing?.let { pairing ->
            McasCard {
                SectionLabel(stringResource(R.string.settings_connection))
                ServerDetails(pairing, state.status)
            }
        }
        EndCard(state, actions)
    }
}

/** The server has other data than the phone last saw: join both, or take the server's. */
@Composable
private fun ReplacedCard(state: SyncPageState, actions: SyncActions) {
    Notice(stringResource(R.string.sync_replaced_title), Tone.Yellow, TablerIcons.AlertTriangle, text = stringResource(R.string.sync_replaced_text))
    McasCard {
        PrimaryButton(stringResource(R.string.sync_join), actions.join, Modifier.fillMaxWidth(), icon = TablerIcons.Refresh, enabled = !state.info.state.running)
        Hint(stringResource(R.string.sync_join_text))
        state.joinProblem?.let { Notice(problemText(it, LocalResources.current).title, Tone.Red, TablerIcons.AlertCircle) }
        OutlineButton(stringResource(R.string.sync_take_server), actions.takeServer, Modifier.fillMaxWidth(), icon = TablerIcons.DatabaseImport)
        Hint(stringResource(R.string.sync_take_server_text))
        val missing = state.info.state.unsent
        if (missing > 0) Hint(pluralStringResource(R.plurals.sync_take_server_missing, missing, missing))
    }
}

/** What only this phone has: changes that wait to be sent, and open questions. */
private val SyncState.unsent: Int get() = pending + issues.size

/** The two ways to end the sync, each with what becomes of the data. */
@Composable
private fun EndCard(state: SyncPageState, actions: SyncActions) {
    val res = LocalResources.current
    McasCard {
        CardTitle(stringResource(R.string.sync_end_title))
        // Without a pairing there is no server to work online with.
        if (!state.info.unpaired) {
            Text(stringResource(R.string.sync_online_only), style = MaterialTheme.typography.titleSmall)
            Body(stringResource(R.string.sync_online_only_text))
            val lost = state.info.state.unsent
            if (lost > 0) Notice(pluralStringResource(R.plurals.sync_loss, lost, lost), Tone.Yellow, TablerIcons.AlertTriangle)
            state.deleteProblem?.let { Notice(stringResource(R.string.leave_failed), Tone.Red, TablerIcons.AlertCircle, text = problemText(it, res).title) }
            if (!state.ending) {
                ConfirmDeleteButton(
                    stringResource(R.string.sync_online_only_action), stringResource(R.string.sync_online_only_confirm), actions.onlineOnly, icon = TablerIcons.Trash,
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        Text(stringResource(R.string.sync_leave_server), style = MaterialTheme.typography.titleSmall)
        Body(stringResource(R.string.sync_leave_server_text))
        DisconnectButtons(state.ending, state.leaveProblem, actions.leaveServer)
    }
}

/** The state of the sync in two words, for "More" and the sync page. */
@Composable
fun SyncBadge(info: SyncInfo) {
    val sync = info.state
    when (SyncNotice.of(info, 0)) {
        SyncNotice.Unpaired -> StatusBadge(stringResource(R.string.sync_unpaired_title), Tone.Red, icon = TablerIcons.PlugConnectedX)
        SyncNotice.Replaced, is SyncNotice.Incompatible -> StatusBadge(stringResource(R.string.sync_badge_stopped), Tone.Yellow, icon = TablerIcons.AlertTriangle)
        else -> when {
            sync.running -> StatusBadge(stringResource(R.string.sync_running), Tone.Blue, icon = TablerIcons.Refresh)
            sync.issues.isNotEmpty() -> StatusBadge(stringResource(R.string.sync_badge_questions), Tone.Yellow, icon = TablerIcons.AlertTriangle)
            sync.pending > 0 -> StatusBadge(stringResource(R.string.sync_badge_waiting), Tone.Yellow, icon = TablerIcons.Clock)
            sync.problem != null -> StatusBadge(stringResource(R.string.offline_banner), Tone.Yellow, icon = TablerIcons.WifiOff)
            sync.lastSuccess == null -> StatusBadge(stringResource(R.string.sync_never), Tone.Gray, icon = TablerIcons.Clock)
            else -> StatusBadge(stringResource(R.string.sync_badge_ok), Tone.Green, icon = TablerIcons.CircleCheck)
        }
    }
}

@Composable
fun LastSync(sync: SyncState, zone: ZoneId) {
    Body(sync.lastSuccess?.let { stringResource(R.string.sync_last, dateTimeText(it, zone)) } ?: stringResource(R.string.sync_never))
}

/** The way to the open questions, with their number. */
@Composable
fun SettleRow(sync: SyncState, onClick: () -> Unit) {
    NavRow(
        pluralStringResource(R.plurals.sync_questions, sync.issues.size, sync.issues.size), TablerIcons.AlertTriangle, Tone.Yellow, onClick,
        description = stringResource(R.string.sync_questions_text),
    )
}

// ---- The questions ---------------------------------------------------------------------------------

@Composable
private fun issueTexts(catalog: CatalogDto?, zone: ZoneId, episodes: List<EpisodeDto> = emptyList()): IssueTexts {
    val res = LocalResources.current
    val locale = currentLocale
    val is24 = LocalClock24.current
    return remember(res, catalog, zone, locale, is24, episodes) { IssueTexts(res, catalog, zone, locale, is24, episodes) }
}

data class SettleActions(
    val back: () -> Unit = {},
    val open: (SyncIssue) -> Unit = {},
    val choose: (SyncSide?) -> Unit = {},
    val confirm: () -> Unit = {},
)

/** How many questions the list shows at once; answered ones make room for the next. */
private const val SHOWN = 50

/** Every open question; each opens its page, or one side counts for all of them. */
@Composable
fun SettleScreen(
    state: SettleState,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    zone: ZoneId = ZoneId.systemDefault(),
    actions: SettleActions = SettleActions(),
) {
    val texts = issueTexts(state.catalog, zone)
    Page(stringResource(R.string.settle_title), actions.back, modifier, scroll) {
        state.problem?.let { Notice(problemText(it, LocalResources.current).title, Tone.Red, TablerIcons.AlertCircle) }
        val issues = state.issues
        if (issues == null) {
            Body(stringResource(R.string.label_loading))
            return@Page
        }
        if (issues.isEmpty()) {
            McasCard { EmptyState(TablerIcons.CircleCheck, stringResource(R.string.settle_empty)) }
            return@Page
        }
        Body(stringResource(R.string.settle_text))
        if (state.changed) ChangedNotice()
        McasCard {
            for ((index, issue) in issues.take(SHOWN).withIndex()) {
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val head = texts.head(issue)
                NavRow(
                    listOfNotNull(head.kind, head.title).joinToString(" · "), head.icon, head.tone, { actions.open(issue) },
                    description = listOfNotNull(head.time, texts.summary(issue)).joinToString("\n"),
                )
            }
            val more = issues.size - SHOWN
            if (more > 0) Hint(pluralStringResource(R.plurals.settle_more, more, more))
        }
        if (state.decidable > 1) AllCard(state, refused = issues.size > state.decidable, actions)
    }
}

/** The person was about to decide about something that is no longer the same. */
@Composable
private fun ChangedNotice() =
    Notice(stringResource(R.string.settle_outdated), Tone.Yellow, TablerIcons.InfoCircle, Modifier.semantics { liveRegion = LiveRegionMode.Polite })

/** One side for every question, confirmed before it happens. */
@Composable
private fun AllCard(state: SettleState, refused: Boolean, actions: SettleActions) {
    val count = state.decidable
    McasCard {
        CardTitle(stringResource(R.string.settle_all))
        when (state.confirming) {
            null -> {
                OutlineButton(stringResource(R.string.settle_all_phone), { actions.choose(SyncSide.PHONE) }, Modifier.fillMaxWidth(), icon = TablerIcons.DeviceMobile)
                OutlineButton(stringResource(R.string.settle_all_server), { actions.choose(SyncSide.SERVER) }, Modifier.fillMaxWidth(), icon = TablerIcons.Server)
            }
            else -> {
                val phone = state.confirming == SyncSide.PHONE
                Notice(
                    pluralStringResource(if (phone) R.plurals.settle_all_phone_text else R.plurals.settle_all_server_text, count, count),
                    Tone.Yellow,
                    if (phone) TablerIcons.DeviceMobile else TablerIcons.Server,
                    text = if (refused) stringResource(R.string.settle_all_refused) else null,
                )
                PrimaryButton(stringResource(if (phone) R.string.settle_all_phone else R.string.settle_all_server), actions.confirm, Modifier.fillMaxWidth(), enabled = !state.busy)
                SubtleButton(stringResource(R.string.action_cancel), { actions.choose(null) })
            }
        }
    }
}

data class SettleItemActions(
    val back: () -> Unit = {},
    val choose: (String, SyncSide) -> Unit = { _, _ -> },
    val apply: () -> Unit = {},
    val answer: (SyncAnswer) -> Unit = {},
    /** Opens the entry's own sheet or page. */
    val edit: (SyncIssue) -> Unit = {},
)

/** One question: what happened, what both sides have, and the decision. Nothing is chosen in advance. */
@Composable
fun SettleItemScreen(
    state: SettleItemState,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    zone: ZoneId = ZoneId.systemDefault(),
    actions: SettleItemActions = SettleItemActions(),
) {
    val texts = issueTexts(state.catalog, zone, state.episodes)
    Page(stringResource(R.string.settle_title), actions.back, modifier, scroll) {
        val issue = state.issue
        if (issue == null) {
            Body(stringResource(if (state.done) R.string.settle_gone else R.string.label_loading))
            return@Page
        }
        val head = texts.head(issue)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ToneIcon(head.icon, head.tone, size = 40.dp)
            Column(Modifier.weight(1f)) {
                Text(listOfNotNull(head.kind, head.title).joinToString(" · "), style = MaterialTheme.typography.titleMedium)
                head.time?.let { Hint(it) }
            }
        }
        Body(texts.explanation(issue))
        if (state.changed) ChangedNotice()
        state.problem?.let { Notice(problemText(it, LocalResources.current).title, Tone.Red, TablerIcons.AlertCircle) }
        if (issue.question == null) FieldChoices(issue, state, texts, actions) else RowQuestion(issue, state, texts, actions)
    }
}

/** For each group of fields the phone's and the server's value, one of them to choose. */
@Composable
private fun FieldChoices(issue: SyncIssue, state: SettleItemState, texts: IssueTexts, actions: SettleItemActions) {
    val server = issue.server ?: return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Hint(stringResource(R.string.settle_phone) + " – " + texts.changed(issue.phoneUpdatedAt, null))
        issue.serverUpdatedAt?.let { Hint(stringResource(R.string.settle_server) + " – " + texts.changed(it, issue.serverUpdatedBy, own = state.own)) }
    }
    for (group in issue.table.groups.keys.filter { it in issue.fields }) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            FieldLabel(texts.label(issue.table, group))
            ChoiceCard(
                texts.value(issue.table, group, issue.phone.fields), stringResource(R.string.settle_phone), TablerIcons.DeviceMobile,
                state.choices[group] == SyncSide.PHONE, { actions.choose(group, SyncSide.PHONE) }, enabled = !state.busy,
            )
            ChoiceCard(
                texts.value(issue.table, group, server.fields), stringResource(R.string.settle_server), TablerIcons.Server,
                state.choices[group] == SyncSide.SERVER, { actions.choose(group, SyncSide.SERVER) }, enabled = !state.busy,
            )
        }
    }
    PrimaryButton(stringResource(R.string.settle_apply), actions.apply, Modifier.fillMaxWidth(), icon = TablerIcons.Check, enabled = state.complete && !state.busy)
}

/** Deleted on one side, still in use, or refused: both sides as they are, then what becomes of the entry. */
@Composable
private fun RowQuestion(issue: SyncIssue, state: SettleItemState, texts: IssueTexts, actions: SettleItemActions) {
    if (issue.question == SyncQuestion.REJECTED) {
        Notice(stringResource(R.string.settle_rejected), Tone.Red, TablerIcons.AlertCircle, text = texts.reason(issue))
    }
    val phone = issue.phone.takeUnless { it.deleted }?.let { texts.lines(issue.table, it) }
    val server = issue.server?.takeUnless { it.deleted }?.let { texts.lines(issue.table, it) }
    SideCard(stringResource(R.string.settle_phone), TablerIcons.DeviceMobile, texts.changed(issue.phoneUpdatedAt, null, deleted = phone == null), phone)
    if (issue.server != null && issue.question != SyncQuestion.REJECTED) {
        val changed = issue.serverUpdatedAt?.let { texts.changed(it, issue.serverUpdatedBy, deleted = server == null, state.own) }
        SideCard(stringResource(R.string.settle_server), TablerIcons.Server, changed, server)
    }
    val enabled = !state.busy
    when (issue.question) {
        SyncQuestion.DELETED_ON_SERVER, SyncQuestion.DELETED_ON_PHONE -> {
            PrimaryButton(stringResource(R.string.settle_keep), { actions.answer(SyncAnswer.Keep) }, Modifier.fillMaxWidth(), icon = TablerIcons.Check, enabled = enabled)
            // The second tap belongs to what was there at the first one.
            key(phone, server) {
                ConfirmDeleteButton(stringResource(R.string.action_delete), stringResource(R.string.action_really_delete), { actions.answer(SyncAnswer.Delete) }, icon = TablerIcons.Trash)
            }
        }
        SyncQuestion.IN_USE -> {
            PrimaryButton(stringResource(R.string.catalog_archive), { actions.answer(SyncAnswer.Archive) }, Modifier.fillMaxWidth(), icon = TablerIcons.Archive, enabled = enabled)
            OutlineButton(stringResource(R.string.settle_keep), { actions.answer(SyncAnswer.Keep) }, Modifier.fillMaxWidth(), icon = TablerIcons.Check)
        }
        SyncQuestion.REJECTED -> {
            PrimaryButton(stringResource(R.string.settle_edit), { actions.edit(issue) }, Modifier.fillMaxWidth(), icon = TablerIcons.Pencil, enabled = enabled)
            OutlineButton(stringResource(R.string.action_send_again), { actions.answer(SyncAnswer.SendAgain) }, Modifier.fillMaxWidth(), icon = TablerIcons.Refresh)
        }
        null -> Unit
    }
}

/** What one side has of the entry; of a deleted one ([lines] is null) only when that was. */
@Composable
private fun SideCard(title: String, icon: ImageVector, changed: String?, lines: List<ValueLine>?) {
    McasCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ToneIcon(icon, if (lines == null) Tone.Gray else Tone.Teal)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                changed?.let { Hint(it) }
            }
        }
        for (line in lines.orEmpty()) {
            Column {
                Hint(line.label)
                Body(line.value)
            }
        }
    }
}

// ---- Shared with "More" ----------------------------------------------------------------------------

/** The paired server: address, how the connection is protected, version, and a clock that is off. */
@Composable
fun ServerDetails(pairing: StoredPairing, status: ServerStatus?, mode: String? = null, badge: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        ToneIcon(TablerIcons.Server, Tone.Teal)
        Column(Modifier.weight(1f)) {
            Text(pairing.baseUrl, style = MaterialTheme.typography.bodyLarge)
            if (mode != null) Hint(mode)
        }
    }
    badge()
    when {
        pairing.baseUrl.startsWith("http://") ->
            Notice(stringResource(R.string.pair_http_warning_title), Tone.Yellow, TablerIcons.LockOpen, text = stringResource(R.string.pair_http_warning))
        pairing.trust == TrustMode.AcceptAny ->
            Notice(stringResource(R.string.pair_skip_check_warning_title), Tone.Yellow, TablerIcons.ShieldExclamation, text = stringResource(R.string.pair_skip_check_warning))
        else -> CertificateChecked()
    }
    Hint(stringResource(R.string.settings_server, status?.info?.version ?: pairing.serverVersion, status?.info?.timeZone ?: pairing.serverZone))
    if (status != null && status.clockOff) {
        Notice(
            stringResource(R.string.hint_clock_title), Tone.Yellow, TablerIcons.Clock,
            text = stringResource(R.string.settings_clock_skew, abs(status.clockSkewMs) / 60_000),
        )
    }
}

@Composable
private fun CertificateChecked() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(TablerIcons.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        Hint(stringResource(R.string.settings_certificate_checked))
    }
}
