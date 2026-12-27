package io.github.kaleb233.mcas.ui.reaction

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import io.github.kaleb233.mcas.MainActivity
import io.github.kaleb233.mcas.OpenEntry
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.ui.EntryKind

/**
 * What a long press on the app's icon offers. The app sets it itself instead of naming it in a resource file: Android reads the package
 * there without the app's resources, so it would have to be written out for each build.
 */
object Shortcuts {
    /** Also after a change of the language. */
    @SuppressLint("ReportShortcutUsage") // Always the same three: there is nothing to learn from which one is used most.
    fun set(context: Context) {
        context.getSystemService(ShortcutManager::class.java)?.dynamicShortcuts = listOf(
            shortcut(context, "reaction", R.string.quick_button, R.drawable.shortcut_reaction, QuickReactionActivity.tapped(context).setAction(Intent.ACTION_VIEW)),
            shortcut(context, "drink", R.string.kind_drink, R.drawable.shortcut_drink, entry(context, EntryKind.Drink)),
            shortcut(context, "meal", R.string.kind_meal, R.drawable.shortcut_meal, entry(context, EntryKind.Meal)),
        ).mapIndexed { rank, shortcut -> shortcut.setRank(rank).build() }
    }

    private fun entry(context: Context, kind: EntryKind): Intent = OpenEntry(kind).putInto(Intent(context, MainActivity::class.java))

    private fun shortcut(context: Context, id: String, label: Int, icon: Int, intent: Intent): ShortcutInfo.Builder =
        ShortcutInfo.Builder(context, id).setShortLabel(context.getString(label)).setIcon(Icon.createWithResource(context, icon)).setIntent(intent)
}
