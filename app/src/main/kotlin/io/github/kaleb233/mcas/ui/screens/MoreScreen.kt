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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.ConfirmDeleteButton
import io.github.kaleb233.mcas.designsystem.component.FieldLabel
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.component.NavRow
import io.github.kaleb233.mcas.designsystem.component.SectionLabel
import io.github.kaleb233.mcas.designsystem.component.SegmentedPicker
import io.github.kaleb233.mcas.designsystem.component.StatusBadge
import io.github.kaleb233.mcas.designsystem.component.ToneIcon
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.ui.MoreState

/** Emergency card, catalogues and settings (connection, appearance, this device, about). */
@Composable
fun MoreScreen(
    state: MoreState,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    onEmergencyCard: () -> Unit = {},
    onOpen: (String) -> Unit = {},
) {
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(stringResource(R.string.nav_more))
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            McasCard {
                NavRow(stringResource(R.string.card_title), TablerIcons.Id, Tone.Red, onEmergencyCard, description = stringResource(R.string.more_emergency_card_hint))
            }
            McasCard {
                SectionLabel(stringResource(R.string.more_catalogs))
                NavRow(stringResource(R.string.catalog_foods), TablerIcons.Apple, Tone.Orange, { onOpen("foods") }, value = "${state.catalogs.foods}")
                NavRow(stringResource(R.string.catalog_medications), TablerIcons.Pill, Tone.Grape, { onOpen("medications") }, value = "${state.catalogs.medications}")
                NavRow(stringResource(R.string.catalog_tags), TablerIcons.Tag, Tone.Teal, { onOpen("tags") }, value = "${state.catalogs.tags}")
                NavRow(stringResource(R.string.catalog_containers), TablerIcons.Cup, Tone.Blue, { onOpen("containers") }, value = "${state.catalogs.containers}")
                NavRow(stringResource(R.string.catalog_symptoms), TablerIcons.Stethoscope, Tone.Pink, { onOpen("symptoms") }, value = "${state.catalogs.symptoms}")
            }
            McasCard {
                SectionLabel(stringResource(R.string.settings_connection))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ToneIcon(TablerIcons.Server, Tone.Teal)
                    Column(Modifier.weight(1f)) {
                        Text(state.serverUrl, style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.settings_mode_client), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                StatusBadge(stringResource(R.string.settings_connected_live), Tone.Green, icon = TablerIcons.CircleCheck)
                if (state.certificateChecked) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(TablerIcons.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                        Text(stringResource(R.string.settings_certificate_checked), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            McasCard {
                SectionLabel(stringResource(R.string.settings_appearance))
                FieldLabel(stringResource(R.string.settings_color_scheme))
                SegmentedPicker(
                    listOf(
                        0 to stringResource(R.string.settings_scheme_system),
                        1 to stringResource(R.string.settings_scheme_light),
                        2 to stringResource(R.string.settings_scheme_dark),
                    ),
                    0,
                    {},
                )
                FieldLabel(stringResource(R.string.settings_language))
                SegmentedPicker(listOf(0 to stringResource(R.string.settings_scheme_system), 1 to "Deutsch", 2 to "English"), 0, {})
            }
            McasCard {
                SectionLabel(stringResource(R.string.settings_device))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ToneIcon(TablerIcons.DeviceMobile, Tone.Gray)
                    Text(state.deviceName, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                }
                Text(stringResource(R.string.settings_disconnect_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ConfirmDeleteButton(stringResource(R.string.settings_disconnect), stringResource(R.string.settings_disconnect_confirm), {}, icon = TablerIcons.PlugConnectedX)
            }
            McasCard {
                SectionLabel(stringResource(R.string.settings_about))
                Text(stringResource(R.string.settings_version, state.version), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.setup_disclaimer_title), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                NavRow(stringResource(R.string.settings_licenses), TablerIcons.FileText, Tone.Gray, { onOpen("licenses") })
            }
        }
    }
}
