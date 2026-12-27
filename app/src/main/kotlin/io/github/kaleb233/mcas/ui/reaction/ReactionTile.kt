package io.github.kaleb233.mcas.ui.reaction

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.kaleb233.mcas.McasApplication
import io.github.kaleb233.mcas.R
import kotlinx.coroutines.launch
import java.io.IOException

/** The tile in the quick settings: one tap keeps that a reaction has begun, and then the window asks for the rest. */
class ReactionTile : TileService() {
    override fun onStartListening() {
        val tile = qsTile ?: return
        tile.label = getString(R.string.quick_tile)
        tile.subtitle = getString(R.string.quick_tile_hint)
        // A button, not a switch: it is never on.
        tile.state = Tile.STATE_INACTIVE
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // Only where there is nothing else; lint does not see that.
    override fun onClick() {
        val at = System.currentTimeMillis()
        val graph = (application as McasApplication).graph
        // Before anything is shown: a locked older phone wants to be unlocked first, and the person may not get that far.
        graph.appScope.launch {
            try {
                graph.reactions.begin(at)
            } catch (e: IOException) {
                // The storage is full: the window tries again and says so.
            }
        }
        val window = QuickReactionActivity.tapped(this, at)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, TILE, window, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(window)
        }
    }

    private companion object {
        /** Tells its intent, which carries the time of the tap, from that of the button on the home screen. */
        const val TILE = 1
    }
}
