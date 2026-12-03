package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.client.LiveState
import io.github.kaleb233.mcas.client.TrustMode
import io.github.kaleb233.mcas.data.ThemeChoice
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
import io.github.kaleb233.mcas.designsystem.component.ToneIcon
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.catalog.CatalogType
import io.github.kaleb233.mcas.ui.more.MoreData
import io.github.kaleb233.mcas.ui.problemText
import java.time.ZoneId
import kotlin.math.abs

/** Languages the app offers itself (Android 13 and later; before that the phone's language applies). */
enum class LanguageChoice(val tag: String?) { System(null), German("de"), English("en") }

data class MoreActions(
    val openCard: () -> Unit = {},
    val openProfile: () -> Unit = {},
    val openCatalog: (CatalogType) -> Unit = {},
    val setTheme: (ThemeChoice) -> Unit = {},
    /** Null when the phone cannot switch the app's language (before Android 13). */
    val setLanguage: ((LanguageChoice) -> Unit)? = null,
    val disconnect: (force: Boolean) -> Unit = {},
    val retryLive: () -> Unit = {},
    val openLicenses: () -> Unit = {},
    /** Standalone mode: backups, restoring, deleting the data. */
    val openData: () -> Unit = {},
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
                }
            }
            if (pairing != null || data.standalone) {
                McasCard {
                    NavRow(stringResource(R.string.card_title), TablerIcons.Id, Tone.Red, actions.openCard, description = stringResource(R.string.more_emergency_card_hint))
                    NavRow(
                        stringResource(R.string.profile_title), TablerIcons.User, Tone.Teal, actions.openProfile,
                        description = stringResource(if (data.standalone) R.string.profile_more_hint_standalone else R.string.profile_more_hint),
                    )
                }
                McasCard {
                    SectionLabel(stringResource(R.string.more_catalogs))
                    for (type in CatalogType.entries) {
                        NavRow(stringResource(type.title), type.icon, type.tone, { actions.openCatalog(type) }, value = data.catalog?.let { "${type.count(it)}" })
                    }
                }
            }
            if (pairing != null) {
                McasCard {
                    SectionLabel(stringResource(R.string.settings_connection))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        ToneIcon(TablerIcons.Server, Tone.Teal)
                        Column(Modifier.weight(1f)) {
                            Text(pairing.baseUrl, style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(R.string.settings_mode_client), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    LiveBadge(data.live, actions.retryLive)
                    val http = pairing.baseUrl.startsWith("http://")
                    when {
                        http -> Notice(stringResource(R.string.pair_http_warning_title), Tone.Yellow, TablerIcons.LockOpen, text = stringResource(R.string.pair_http_warning))
                        pairing.trust == TrustMode.AcceptAny -> Notice(
                            stringResource(R.string.pair_skip_check_warning_title), Tone.Yellow, TablerIcons.ShieldExclamation,
                            text = stringResource(R.string.pair_skip_check_warning),
                        )
                        else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(TablerIcons.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                            Text(stringResource(R.string.settings_certificate_checked), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val status = data.status
                    Text(
                        stringResource(R.string.settings_server, status?.info?.version ?: pairing.serverVersion, status?.info?.timeZone ?: pairing.serverZone),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (status != null && status.clockOff) {
                        Notice(
                            stringResource(R.string.hint_clock_title), Tone.Yellow, TablerIcons.Clock,
                            text = stringResource(R.string.settings_clock_skew, abs(status.clockSkewMs) / 60_000),
                        )
                    }
                }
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
                    var confirming by remember { mutableStateOf(false) }
                    ConfirmDeleteButton(
                        stringResource(if (data.disconnecting) R.string.settings_disconnecting else R.string.settings_disconnect),
                        stringResource(R.string.settings_disconnect_confirm),
                        { if (confirming) actions.disconnect(false) else confirming = true },
                        icon = TablerIcons.PlugConnectedX,
                        confirming = confirming,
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
