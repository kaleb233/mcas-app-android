package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.ChoiceCard
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.LabeledField
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.Notice
import io.github.kaleb233.mcas.designsystem.component.PrimaryButton
import io.github.kaleb233.mcas.designsystem.component.SegmentedPicker
import io.github.kaleb233.mcas.designsystem.component.SwitchRow
import io.github.kaleb233.mcas.designsystem.component.ToneIcon
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.problemText
import io.github.kaleb233.mcas.ui.setup.PairForm
import io.github.kaleb233.mcas.ui.setup.PairUiState
import io.github.kaleb233.mcas.designsystem.component.CardTitle
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.OutlineButton
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import androidx.compose.ui.platform.LocalResources

enum class AppMode { Client, Standalone, Sync }

/**
 * First start: what the app is (and is not), then the mode. Keeping the data on this phone, with or without a server,
 * needs the bundled SQLite to load.
 */
@Composable
fun SetupModeScreen(
    selected: AppMode,
    modifier: Modifier = Modifier,
    standaloneAvailable: Boolean = true,
    scroll: ScrollState = rememberScrollState(),
    onSelect: (AppMode) -> Unit = {},
    onContinue: () -> Unit = {},
) {
    Column(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(scroll).padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm), modifier = Modifier.padding(top = Spacing.lg)) {
            ToneIcon(TablerIcons.ActivityHeartbeat, Tone.Teal, size = 48.dp)
            Column {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.app_tagline), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Notice(stringResource(R.string.setup_disclaimer_title), Tone.Blue, TablerIcons.InfoCircle, text = stringResource(R.string.setup_disclaimer_text))
        Text(stringResource(R.string.setup_mode_title), style = MaterialTheme.typography.titleMedium)
        val unavailable = if (standaloneAvailable) null else stringResource(R.string.setup_mode_standalone_unavailable)
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            ChoiceCard(
                stringResource(R.string.setup_mode_client),
                stringResource(R.string.setup_mode_client_text),
                TablerIcons.Server,
                selected == AppMode.Client,
                { onSelect(AppMode.Client) },
            )
            ChoiceCard(
                stringResource(R.string.setup_mode_standalone),
                stringResource(R.string.setup_mode_standalone_text),
                TablerIcons.DeviceMobile,
                selected == AppMode.Standalone,
                { onSelect(AppMode.Standalone) },
                enabled = standaloneAvailable,
                badge = unavailable,
            )
            ChoiceCard(
                stringResource(R.string.setup_mode_sync),
                stringResource(R.string.setup_mode_sync_text),
                TablerIcons.Refresh,
                selected == AppMode.Sync,
                { onSelect(AppMode.Sync) },
                enabled = standaloneAvailable,
                badge = unavailable,
            )
        }
        Text(stringResource(R.string.setup_mode_switch_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PrimaryButton(stringResource(R.string.action_continue), onContinue, Modifier.fillMaxWidth())
    }
}

/** What the pairing screen can do. */
data class PairActions(
    val edit: ((PairForm) -> PairForm) -> Unit = {},
    val openCamera: () -> Unit = {},
    val check: () -> Unit = {},
    val pair: () -> Unit = {},
    val back: () -> Unit = {},
    val change: () -> Unit = {},
)

/**
 * Pairing with the server (ADR 0017): scan the web app's QR code with the camera app, which opens the `mcas://pair`
 * link here, or type address and code. HTTP and HTTPS are both allowed, and the certificate check can be switched
 * off for self-signed certificates – each with a warning. Step 2 shows the server before the code is spent.
 */
@Composable
fun PairScreen(
    state: PairUiState,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    actions: PairActions = PairActions(),
) {
    val form = state.form
    val res = LocalResources.current
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(stringResource(R.string.pair_title), onBack = actions.back, backLabel = stringResource(R.string.action_back))
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            state.problem?.let { problem ->
                val text = problemText(problem, res)
                Notice(text.title, Tone.Red, TablerIcons.AlertCircle, text = text.text)
            }
            if (state.storeFailed) {
                Notice(stringResource(R.string.pair_store_failed_title), Tone.Red, TablerIcons.AlertCircle, text = stringResource(R.string.pair_store_failed_text))
            }
            val info = state.confirm
            val address = state.confirmAddress
            if (info != null && address != null) {
                PairConfirm(state, info.version, address.baseUrl, actions)
                return@Column
            }
            if (form.fromLink) {
                Notice(stringResource(R.string.pair_from_link_title), Tone.Blue, TablerIcons.Qrcode, text = stringResource(R.string.pair_from_link_text))
            } else {
                PrimaryButton(stringResource(R.string.pair_open_camera), actions.openCamera, Modifier.fillMaxWidth(), icon = TablerIcons.Qrcode)
                Text(stringResource(R.string.pair_open_camera_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Box(Modifier.weight(1f).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                    Text(stringResource(R.string.pair_manual), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Box(Modifier.weight(1f).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                FieldLabel(stringResource(R.string.pair_protocol))
                SegmentedPicker(listOf(true to "HTTPS", false to "HTTP"), form.https, { https -> actions.edit { it.copy(https = https) } })
            }
            LabeledField(
                stringResource(R.string.pair_address), form.address, { text -> actions.edit { it.copy(address = text) } },
                leadingIcon = TablerIcons.Server, hint = stringResource(R.string.pair_address_hint), enabled = !state.busy,
                error = if (state.addressInvalid) stringResource(R.string.pair_address_invalid) else null,
            )
            LabeledField(
                stringResource(R.string.pair_code),
                form.code,
                { text -> actions.edit { it.copy(code = text) } },
                placeholder = "ABCD-EFGH",
                leadingIcon = TablerIcons.Keyboard,
                hint = stringResource(R.string.pair_code_hint),
                enabled = !state.busy,
                error = if (state.codeMissing) stringResource(R.string.pair_code_missing) else null,
            )
            LabeledField(
                stringResource(R.string.pair_device_name), form.deviceName, { text -> actions.edit { it.copy(deviceName = text) } },
                leadingIcon = TablerIcons.DeviceMobile, enabled = !state.busy,
            )
            if (form.https) {
                SwitchRow(
                    stringResource(R.string.pair_skip_check), form.skipCertificateCheck, { checked -> actions.edit { it.copy(skipCertificateCheck = checked) } },
                    description = stringResource(R.string.pair_skip_check_text), enabled = !state.busy,
                )
                if (form.skipCertificateCheck) {
                    Notice(
                        stringResource(R.string.pair_skip_check_warning_title),
                        Tone.Yellow,
                        TablerIcons.ShieldExclamation,
                        text = stringResource(R.string.pair_skip_check_warning),
                    )
                }
            } else {
                Notice(stringResource(R.string.pair_http_warning_title), Tone.Yellow, TablerIcons.LockOpen, text = stringResource(R.string.pair_http_warning))
            }
            PrimaryButton(
                stringResource(if (state.busy) R.string.pair_checking else R.string.pair_check),
                actions.check,
                Modifier.fillMaxWidth(),
                enabled = !state.busy,
            )
        }
    }
}

/** Step 2: which server answered, what the connection is like – then pair. */
@Composable
private fun PairConfirm(state: PairUiState, version: String, baseUrl: String, actions: PairActions) {
    val form = state.form
    McasCard {
        CardTitle(stringResource(R.string.pair_confirm_title))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ToneIcon(TablerIcons.Server, Tone.Teal)
            Column(Modifier.weight(1f)) {
                Text(baseUrl, style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.pair_confirm_version, version), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ToneIcon(TablerIcons.DeviceMobile, Tone.Gray)
            Text(form.deviceName, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        }
        when {
            !form.https -> Notice(stringResource(R.string.pair_http_warning_title), Tone.Yellow, TablerIcons.LockOpen, text = stringResource(R.string.pair_http_warning))
            form.skipCertificateCheck -> Notice(
                stringResource(R.string.pair_skip_check_warning_title), Tone.Yellow, TablerIcons.ShieldExclamation, text = stringResource(R.string.pair_skip_check_warning),
            )
            else -> StatusBadge(stringResource(R.string.settings_certificate_checked), Tone.Green, icon = TablerIcons.Lock)
        }
        Text(stringResource(R.string.pair_confirm_text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    // Nobody should learn later that ending the pairing in the web app leaves the data on the phone.
    if (state.sync) Notice(stringResource(R.string.pair_sync_title), Tone.Blue, TablerIcons.DatabaseImport, text = stringResource(R.string.pair_sync_text))
    if (state.joins) Notice(stringResource(R.string.pair_join_title), Tone.Blue, TablerIcons.InfoCircle, text = stringResource(R.string.pair_join_text))
    PrimaryButton(stringResource(if (state.busy) R.string.pair_pairing else R.string.pair_connect), actions.pair, Modifier.fillMaxWidth(), enabled = !state.busy)
    OutlineButton(stringResource(R.string.pair_change), actions.change, Modifier.fillMaxWidth())
}
