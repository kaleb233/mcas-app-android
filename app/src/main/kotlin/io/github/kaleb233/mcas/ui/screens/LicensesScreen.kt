package io.github.kaleb233.mcas.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.designsystem.component.McasCard
import io.github.kaleb233.mcas.designsystem.component.McasTopBar
import io.github.kaleb233.mcas.designsystem.theme.Spacing

/** The app's own licence and those of what it ships with (the texts are in LICENSES/ of the source code). */
private val COMPONENTS = listOf(
    "MCAS Tracker (Android)" to "AGPL-3.0-only",
    "Figtree" to "SIL Open Font License 1.1",
    "Tabler Icons" to "MIT",
    "Kotlin, kotlinx.coroutines, kotlinx.serialization, Ktor" to "Apache License 2.0",
    "AndroidX, Jetpack Compose, Material 3" to "Apache License 2.0",
    "OkHttp, Okio" to "Apache License 2.0",
    // Bundled for standalone mode (androidx.sqlite's native library).
    "SQLite" to "Public Domain",
)

@Composable
fun LicensesScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        McasTopBar(stringResource(R.string.settings_licenses), onBack = onBack, backLabel = stringResource(R.string.action_back))
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text(stringResource(R.string.licenses_intro), style = MaterialTheme.typography.bodyMedium)
            McasCard {
                for ((name, licence) in COMPONENTS) {
                    Column {
                        Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(licence, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Text(stringResource(R.string.licenses_source), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
