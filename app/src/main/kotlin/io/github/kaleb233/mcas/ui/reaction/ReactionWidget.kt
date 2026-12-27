package io.github.kaleb233.mcas.ui.reaction

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import io.github.kaleb233.mcas.R

/** The button on the home screen that does the same as the tile ([ReactionTile]). */
class ReactionWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val button = RemoteViews(context.packageName, R.layout.reaction_widget)
        // From here, not from the layout: the launcher would take the phone's language instead of the app's.
        button.setTextViewText(R.id.reaction_text, context.getString(R.string.quick_button))
        button.setContentDescription(android.R.id.background, context.getString(R.string.quick_button))
        val window = QuickReactionActivity.tapped(context)
        button.setOnClickPendingIntent(android.R.id.background, PendingIntent.getActivity(context, 0, window, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        manager.updateAppWidget(ids, button)
    }

    companion object {
        /** Draws the buttons that are there again: the app may speak another language now. Not every device has home screen buttons at all. */
        fun refresh(context: Context) {
            val manager: AppWidgetManager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, ReactionWidget::class.java))
            if (ids.isNotEmpty()) ReactionWidget().onUpdate(context, manager, ids)
        }
    }
}
