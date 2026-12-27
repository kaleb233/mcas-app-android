package io.github.kaleb233.mcas.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.McasTheme
import io.github.kaleb233.mcas.designsystem.theme.Radii
import io.github.kaleb233.mcas.designsystem.theme.Spacing
import io.github.kaleb233.mcas.designsystem.theme.Tone
import io.github.kaleb233.mcas.designsystem.theme.wholeWords

/** One destination of the bottom navigation. */
data class NavItem(val label: String, val icon: ImageVector)

/** Bottom navigation: card surface, light teal indicator, labels always visible. */
@Composable
fun McasNavigationBar(items: List<NavItem>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    NavigationBar(modifier = modifier, containerColor = McasTheme.extra.card, tonalElevation = 0.dp) {
        items.forEachIndexed { index, item ->
            NavigationBarItem(
                selected = index == selected,
                onClick = { onSelect(index) },
                icon = { Icon(item.icon, null, modifier = Modifier.size(24.dp)) },
                label = {
                    // Shrinks instead of cutting off: "Reaktionen" stays whole even with the largest fonts.
                    val style = MaterialTheme.typography.labelMedium
                    BasicText(
                        item.label,
                        style = style.copy(color = LocalContentColor.current),
                        maxLines = 1,
                        autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = style.fontSize),
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}

/** Screen header: optional back button, title (and subtitle), actions on the right. */
@Composable
fun McasTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    backLabel: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = if (onBack == null) Spacing.md else Spacing.xxs, end = Spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton(onBack) { Icon(TablerIcons.ChevronLeft, backLabel) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall.wholeWords(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
        actions()
    }
}

/**
 * The inside of a bottom sheet: handle, title with close button, scrolling content and the actions pinned at the
 * bottom. The app shows it in a ModalBottomSheet; previews draw it with [OverlayFrame]. [attention] stands for a message
 * at the top that has just come up, a failed save for example: the sheet goes back there, or nobody would see it.
 */
@Composable
fun SheetSurface(
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    closeLabel: String? = null,
    attention: Any? = null,
    actions: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    LaunchedEffect(attention) { if (attention != null) scroll.animateScrollTo(0) }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = Radii.xl, topEnd = Radii.xl),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column {
            Box(Modifier.fillMaxWidth().padding(top = Spacing.xs), contentAlignment = Alignment.Center) {
                Box(Modifier.width(32.dp).heightIn(min = 4.dp).background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50)))
            }
            Row(Modifier.fillMaxWidth().padding(start = Spacing.md, end = Spacing.xxs), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleLarge.wholeWords(), modifier = Modifier.weight(1f))
                IconButton(onClose) { Icon(TablerIcons.X, closeLabel) }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(scroll).padding(start = Spacing.md, end = Spacing.md, bottom = if (actions == null) Spacing.md else 0.dp),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
                content = content,
            )
            if (actions != null) {
                Box(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.sm)) { actions() }
            }
        }
    }
}

/**
 * Takes the taps that nothing inside takes, for the dimmed screen behind a sheet and for the sheet on it. Not `clickable`: that would make
 * one element of everything inside for a screen reader.
 */
@Composable
fun Modifier.takesTaps(onTap: () -> Unit = {}): Modifier {
    val tapped by rememberUpdatedState(onTap)
    return pointerInput(Unit) { detectTapGestures { tapped() } }
}

/** A dialog's card: title, text and buttons (radius 28 like sheets). */
@Composable
fun DialogCard(title: String, text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, buttons: @Composable () -> Unit) {
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(Radii.xl), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            if (icon != null) Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { buttons() }
        }
    }
}

/** Short confirmation at the bottom of the screen, with an optional action. */
@Composable
fun McasSnackbar(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(Radii.sm), color = MaterialTheme.colorScheme.inverseSurface) {
        Row(Modifier.padding(start = Spacing.md, end = Spacing.xxs).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.inverseOnSurface, modifier = Modifier.weight(1f))
            if (action != null) {
                androidx.compose.material3.TextButton(onAction) {
                    Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.inversePrimary)
                }
            }
        }
    }
}

/** A row in a list of settings or catalogues: tinted icon, title, value and chevron. */
@Composable
fun NavRow(
    title: String,
    icon: ImageVector,
    tone: Tone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    description: String? = null,
) {
    Surface(onClick = onClick, modifier = modifier.fillMaxWidth(), color = Color.Transparent, shape = RoundedCornerShape(Radii.md)) {
        Row(
            Modifier.padding(vertical = 2.dp).heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            ToneIcon(icon, tone)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge.wholeWords())
                if (description != null) {
                    Text(description, style = MaterialTheme.typography.bodySmall.wholeWords(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(TablerIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
    }
}

/** Quick-add tile of the journal: tinted icon above a short label, one per entry kind. */
@Composable
fun QuickAddTile(label: String, icon: ImageVector, tone: Tone, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(Radii.md),
        color = McasTheme.extra.card,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            Modifier.padding(vertical = Spacing.sm, horizontal = Spacing.xxs),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ToneIcon(icon, tone, size = 36.dp)
            // One line that shrinks a little with large fonts – breaking "Medikament" mid-word would be worse.
            val style = MaterialTheme.typography.labelMedium
            androidx.compose.foundation.text.BasicText(
                label,
                style = style.copy(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                maxLines = 1,
                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize),
            )
        }
    }
}

/**
 * Draws [content] over a dimmed [background], aligned like a sheet (bottom) or a dialog (centre). Used where a real
 * window cannot be shown: previews and screenshot tests.
 */
@Composable
fun OverlayFrame(
    background: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.BottomCenter,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.fillMaxSize()) {
        background()
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)))
        Box(
            Modifier.fillMaxSize().padding(
                top = if (alignment == Alignment.BottomCenter) 48.dp else Spacing.xl,
                start = if (alignment == Alignment.BottomCenter) 0.dp else Spacing.xl,
                end = if (alignment == Alignment.BottomCenter) 0.dp else Spacing.xl,
            ),
            contentAlignment = alignment,
            content = content,
        )
    }
}

/**
 * A large option of several, of which one is chosen (the app's mode, the value to keep): icon, title, text, optional
 * badge. A radio button also to screen readers – put the options into a `selectableGroup`. Disabled options stay
 * visible, with a badge saying why.
 */
@Composable
fun ChoiceCard(
    title: String,
    text: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    badge: String? = null,
) {
    val outline = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Surface(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().semantics { role = Role.RadioButton },
        shape = RoundedCornerShape(Radii.lg),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else McasTheme.extra.card,
        border = BorderStroke(if (selected) 2.dp else 1.dp, outline),
    ) {
        Row(
            Modifier.padding(Spacing.md).alpha(if (enabled) 1f else 0.6f),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            ToneIcon(icon, if (enabled) Tone.Teal else Tone.Gray, size = 40.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (badge != null) StatusBadge(badge, Tone.Gray, style = BadgeStyle.Outline)
            }
            androidx.compose.material3.RadioButton(selected = selected, onClick = null, enabled = enabled)
        }
    }
}
