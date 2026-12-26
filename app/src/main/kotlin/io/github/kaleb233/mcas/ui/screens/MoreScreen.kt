package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.mcas.core.NightTime
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.client.LiveState
import io.github.kaleb233.mcas.data.ReminderSetting
import io.github.kaleb233.mcas.data.ThemeChoice
import io.github.kaleb233.mcas.data.reminder.ReminderTimes
import io.github.kaleb233.mcas.designsystem.component.ConfirmDeleteButton
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.NavRow
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.SectionLabel
import io.github.kaleb233.mcas.designsystem.component.SegmentedPicker
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.component.SubtleButton
import io.github.kaleb233.mcas.designsystem.component.SwitchRow
import io.github.kaleb233.mcas.designsystem.component.TonalButton
import io.github.kaleb233.mcas.designsystem.component.ToneIcon
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.catalog.CatalogType
import io.github.kaleb233.mcas.ui.entry.TimeField
import io.github.kaleb233.mcas.ui.more.MoreData
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.timeText
import java.time.ZoneId

/** Languages the app offers itself (Android 13 and later; before that the phone's language applies). */
enum class LanguageChoice(val tag: String?) { System(null), German("de"), English("en") }

data class MoreActions(
    val openCard: () -> Unit = {},
    val openProfile: () -> Unit = {},
    val openStanding: () -> Unit = {},
    val openTrials: () -> Unit = {},
    val openUsualMeals: () -> Unit = {},
    val openCatalog: (CatalogType) -> Unit = {},
    val setTheme: (ThemeChoice) -> Unit = {},
    /** Null when the phone cannot switch the app's language (before Android 13). */
    val setLanguage: ((LanguageChoice) -> Unit)? = null,
    val disconnect: (force: Boolean) -> Unit = {},
    val retryLive: () -> Unit = {},
    val openLicenses: () -> Unit = {},
    /** The data on this phone: backups, restoring, deleting. */
    val openData: () -> Unit = {},
    /** Client mode: keep the data on this phone, too. */
    val startSync: () -> Unit = {},
    /** Standalone mode: join the data with a server's. */
    val openJoin: () -> Unit = {},
    val openSync: () -> Unit = {},
    val openSettle: () -> Unit = {},
    val setReminder: (ReminderSetting) -> Unit = {},
    val openNotificationSettings: () -> Unit = {},
    /** Offers the tile of a reaction; null before Android 13, where the person has to put it there. */
    val addReactionTile: (() -> Unit)? = null,
    /** Offers the button for the home screen; null if that takes none. */
    val addReactionButton: (() -> Unit)? = null,
    val allowNotifications: () -> Unit = {},
)

/** Emergency card, catalogues, connection, appearance, this device and about. */
@Composable
fun MoreScreen(
    data: MoreData,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    appVersion: String = "",
    language: LanguageChoice = LanguageChoice.System,
    zone: ZoneId = ZoneId.systemDefault(),
    actions: MoreActions = MoreActions(),
) {
    val pairing = data.pairing
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(stringResource(R.string.nav_more))
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            if (data.standalone) {
                McasCard {
                    SectionLabel(stringResource(R.string.data_title))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        ToneIcon(TablerIcons.DeviceMobile, Tone.Teal)
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_mode_standalone), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(R.string.settings_mode_standalone_text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    BackupStatusBadge(data.backup)
                    LastBackup(data.backup, zone)
                    NavRow(stringResource(R.string.more_data), TablerIcons.Database, Tone.Teal, actions.openData)
                    NavRow(
                        stringResource(R.string.join_title), TablerIcons.Refresh, Tone.Teal, actions.openJoin,
                        description = stringResource(if (data.joins == null) R.string.join_row_text else R.string.join_row_waiting),
                    )
                }
            }
            data.sync?.let { sync ->
                McasCard {
                    SectionLabel(stringResource(R.string.sync_title))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        ToneIcon(TablerIcons.Refresh, Tone.Teal)
                        Text(stringResource(R.string.sync_mode), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    }
                    SyncBadge(sync)
                    LastSync(sync.state, zone)
                    if (sync.state.issues.isNotEmpty()) SettleRow(sync.state, actions.openSettle)
                    NavRow(stringResource(R.string.sync_title), TablerIcons.Refresh, Tone.Teal, actions.openSync)
                    NavRow(stringResource(R.string.more_data), TablerIcons.Database, Tone.Teal, actions.openData)
                }
            }
            if (pairing != null || data.standalone || data.sync != null) {
                McasCard {
                    NavRow(stringResource(R.string.card_title), TablerIcons.Id, Tone.Red, actions.openCard, description = stringResource(R.string.more_emergency_card_hint))
                    NavRow(
                        stringResource(R.string.profile_title), TablerIcons.User, Tone.Teal, actions.openProfile,
                        description = stringResource(if (data.standalone) R.string.profile_more_hint_standalone else R.string.profile_more_hint),
                    )
                    NavRow(stringResource(R.string.standing_title), TablerIcons.Pill, Tone.Grape, actions.openStanding, description = stringResource(R.string.more_standing_hint))
                    NavRow(stringResource(R.string.trials_title), TablerIcons.Flask2, Tone.Teal, actions.openTrials, description = stringResource(R.string.more_trials_hint))
                    NavRow(
                        stringResource(R.string.usual_meals_title), TablerIcons.ToolsKitchen2, Tone.Orange, actions.openUsualMeals,
                        value = data.catalog?.usualMeals?.size?.takeIf { it > 0 }?.toString(), description = stringResource(R.string.more_usual_hint),
                    )
                }
                McasCard {
                    SectionLabel(stringResource(R.string.more_catalogs))
                    for (type in CatalogType.catalogs) {
                        NavRow(stringResource(type.title), type.icon, type.tone, { actions.openCatalog(type) }, value = data.catalog?.let { "${type.count(it)}" })
                    }
                }
            }
            if (pairing != null) {
                McasCard {
                    SectionLabel(stringResource(R.string.settings_connection))
                    ServerDetails(pairing, data.status, mode = stringResource(R.string.settings_mode_client)) { LiveBadge(data.live, actions.retryLive) }
                    NavRow(
                        stringResource(R.string.sync_start_row), TablerIcons.DeviceMobile, Tone.Teal, actions.startSync,
                        description = stringResource(R.string.sync_start_row_text),
                    )
                }
            }
            if (pairing != null || data.standalone || data.sync != null) {
                QuickReactionCard(data.reactionBlocked, actions)
                ReminderCard(data.settings.reminder, data.reminderBlocked, actions)
            }
            McasCard {
                SectionLabel(stringResource(R.string.settings_appearance))
                FieldLabel(stringResource(R.string.settings_color_scheme))
                SegmentedPicker(
                    listOf(
                        ThemeChoice.System to stringResource(R.string.settings_scheme_system),
                        ThemeChoice.Light to stringResource(R.string.settings_scheme_light),
                        ThemeChoice.Dark to stringResource(R.string.settings_scheme_dark),
                    ),
                    data.settings.theme,
                    actions.setTheme,
                )
                actions.setLanguage?.let { setLanguage ->
                    FieldLabel(stringResource(R.string.settings_language))
                    SegmentedPicker(
                        listOf(
                            LanguageChoice.System to stringResource(R.string.settings_scheme_system),
                            LanguageChoice.German to "Deutsch",
                            LanguageChoice.English to "English",
                        ),
                        language,
                        setLanguage,
                    )
                }
            }
            if (pairing != null) {
                McasCard {
                    SectionLabel(stringResource(R.string.settings_device))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        ToneIcon(TablerIcons.DeviceMobile, Tone.Gray)
                        Text(pairing.deviceName, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    }
                    Text(stringResource(R.string.settings_disconnect_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ConfirmDeleteButton(
                        stringResource(if (data.disconnecting) R.string.settings_disconnecting else R.string.settings_disconnect),
                        stringResource(R.string.settings_disconnect_confirm),
                        { actions.disconnect(false) },
                        icon = TablerIcons.PlugConnectedX,
                    )
                    data.disconnectProblem?.let { problem ->
                        val text = problemText(problem, LocalResources.current)
                        Notice(stringResource(R.string.settings_disconnect_failed), Tone.Red, TablerIcons.AlertCircle, text = text.title)
                        OutlineButton(stringResource(R.string.settings_disconnect_local), { actions.disconnect(true) })
                    }
                }
            }
            McasCard {
                SectionLabel(stringResource(R.string.settings_about))
                Text(stringResource(R.string.settings_version, appVersion), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.setup_disclaimer_title), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                NavRow(stringResource(R.string.settings_licenses), TablerIcons.FileText, Tone.Gray, actions.openLicenses)
            }
        }
    }
}

/** The ways to a reaction with one tap: the tile, the button on the home screen, the app's icon. */
@Composable
private fun QuickReactionCard(blocked: Boolean, actions: MoreActions) {
    McasCard {
        SectionLabel(stringResource(R.string.quick_title))
        Text(stringResource(R.string.quick_text), style = MaterialTheme.typography.bodyMedium)
        Text(
            stringResource(if (actions.addReactionTile != null) R.string.quick_tile_text else R.string.quick_tile_manual) + " " + stringResource(R.string.quick_icon_text),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            actions.addReactionTile?.let { TonalButton(stringResource(R.string.quick_add_tile), it, icon = TablerIcons.Plus) }
            actions.addReactionButton?.let { TonalButton(stringResource(R.string.quick_add_button), it, icon = TablerIcons.Plus) }
        }
        if (blocked) {
            Notice(stringResource(R.string.reminder_blocked_title), Tone.Yellow, TablerIcons.AlertTriangle, text = stringResource(R.string.quick_blocked))
            OutlineButton(stringResource(R.string.quick_allow), actions.allowNotifications, icon = TablerIcons.Settings)
        }
    }
}

/** The daily question for the energy: whether and when it comes, and why it does not if the phone keeps it back. */
@Composable
private fun ReminderCard(reminder: ReminderSetting, blocked: Boolean, actions: MoreActions) {
    McasCard {
        SectionLabel(stringResource(R.string.reminder_title))
        SwitchRow(
            stringResource(R.string.reminder_switch), reminder.on, { actions.setReminder(reminder.copy(on = it)) },
            description = stringResource(R.string.reminder_text),
        )
        if (reminder.on) {
            if (blocked) {
                Notice(stringResource(R.string.reminder_blocked_title), Tone.Yellow, TablerIcons.AlertTriangle, text = stringResource(R.string.reminder_blocked_text))
                OutlineButton(stringResource(R.string.action_open_settings), actions.openNotificationSettings, icon = TablerIcons.Settings)
            }
            TimeField(stringResource(R.string.entry_time), reminder.time, enabled = true, onPick = { actions.setReminder(reminder.copy(time = it)) })
            val hints = listOfNotNull(
                stringResource(R.string.reminder_morning).takeIf { NightTime.isNextDay(reminder.time) },
                stringResource(R.string.reminder_again, timeText(ReminderTimes.AGAIN_AT)).takeIf { ReminderTimes.asksAgain(reminder.time) },
            )
            Text(hints.joinToString(" "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LiveBadge(live: LiveState, retry: () -> Unit) {
    when (live) {
        LiveState.Live -> StatusBadge(stringResource(R.string.settings_connected_live), Tone.Green, icon = TablerIcons.CircleCheck)
        LiveState.Connecting, LiveState.Off -> StatusBadge(stringResource(R.string.settings_connecting), Tone.Blue, icon = TablerIcons.Refresh)
        is LiveState.Waiting -> {
            StatusBadge(stringResource(R.string.settings_live_waiting), Tone.Yellow, icon = TablerIcons.WifiOff)
            Text(problemText(live.problem, LocalResources.current).title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SubtleButton(stringResource(R.string.action_retry), retry, icon = TablerIcons.Refresh)
        }
        is LiveState.Stopped -> StatusBadge(stringResource(R.string.pairing_invalid_title), Tone.Red, icon = TablerIcons.AlertCircle)
    }
}
