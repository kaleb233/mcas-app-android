package io.github.kaleb233.mcas.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Tone

@Composable
private fun ButtonContent(text: String, icon: ImageVector?) {
    if (icon != null) {
        Icon(icon, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
    }
    // Two lines rather than a cut-off label when the person uses a very large font (up to 200 %).
    Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 2)
}

/** Main action of a screen or sheet (filled teal). */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) {
    Button(onClick, modifier, enabled = enabled, shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)) {
        ButtonContent(text, icon)
    }
}

/**
 * The quick-add pill of the web app's journal (light teal with icon) – one per entry kind.
 * Also used for secondary actions that should stand out a little.
 */
@Composable
fun TonalButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, tone: Tone = Tone.Teal) {
    val colors = McasTheme.tone(tone)
    Button(
        onClick,
        modifier,
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(containerColor = colors.light, contentColor = colors.onLight),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        ButtonContent(text, icon)
    }
}

@Composable
fun OutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) {
    OutlinedButton(
        onClick,
        modifier,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        ButtonContent(text, icon)
    }
}

@Composable
fun SubtleButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, tone: Tone? = null, enabled: Boolean = true) {
    TextButton(
        onClick,
        modifier,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        colors = if (tone == null) ButtonDefaults.textButtonColors() else ButtonDefaults.textButtonColors(contentColor = McasTheme.tone(tone).text),
    ) {
        ButtonContent(text, icon)
    }
}

/**
 * Two-step delete like the web app: a subtle red button, then a filled "really delete?". A screen that keeps the first
 * step itself hears of it through [onAsk] and answers with [confirming]; taking that back starts over.
 */
@Composable
fun ConfirmDeleteButton(
    label: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    confirming: Boolean = false,
    onAsk: () -> Unit = {},
) {
    var armed by remember(confirming) { mutableStateOf(confirming) }
    val red = McasTheme.tone(Tone.Red)
    if (armed) {
        Button(
            onConfirm,
            modifier,
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(containerColor = red.filled, contentColor = red.onFilled),
        ) { ButtonContent(confirmLabel, icon) }
    } else {
        TextButton({ armed = true; onAsk() }, modifier, shape = MaterialTheme.shapes.medium, colors = ButtonDefaults.textButtonColors(contentColor = red.text)) {
            ButtonContent(label, icon)
        }
    }
}

/** A row of actions at the end of a sheet: secondary actions left, the main action right. */
@Composable
fun ActionRow(modifier: Modifier = Modifier, start: @Composable () -> Unit = {}, end: @Composable () -> Unit) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        start()
        Spacer(Modifier.weight(1f))
        end()
    }
}
