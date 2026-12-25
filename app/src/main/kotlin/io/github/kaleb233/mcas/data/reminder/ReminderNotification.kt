package io.github.kaleb233.mcas.data.reminder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import com.mcas.core.Rules
import io.github.kaleb233.mcas.MainActivity
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.ui.energyLabel
import io.github.kaleb233.mcas.ui.energyText
import io.github.kaleb233.mcas.ui.formatDateShort
import java.time.LocalDate

/** What the notification says about its day. */
sealed interface EnergyNote {
    /** The value its scale marks. */
    val level: Int?

    /** Asks for the value. */
    data object Open : EnergyNote {
        override val level: Int? get() = null
    }

    /** Being saved, which takes a moment. */
    data class Sending(override val level: Int) : EnergyNote

    data class Saved(override val level: Int) : EnergyNote

    /** The day had this value already; the one the person tapped is not saved. */
    data class Taken(override val level: Int) : EnergyNote

    /** Saved as soon as the server can be reached. */
    data class Waiting(override val level: Int) : EnergyNote

    data object Failed : EnergyNote {
        override val level: Int? get() = null
    }
}

/** A tap on [level] in the notification about [day], which marked the value [seen] at that moment (null: none). */
data class EnergyTap(val day: LocalDate, val level: Int, val seen: Int?) {
    /** Tells the taps apart for Android, which keeps one pending intent per address. */
    fun toUri(): Uri = Uri.Builder().scheme(SCHEME).authority(day.toString()).appendPath("$level").apply { seen?.let { appendPath("$it") } }.build()

    companion object {
        private const val SCHEME = "mcas-energy"

        fun of(uri: Uri?): EnergyTap? {
            if (uri?.scheme != SCHEME) return null
            val levels = uri.pathSegments.map { it.toInt() }
            return EnergyTap(LocalDate.parse(uri.authority), levels[0], levels.getOrNull(1))
        }
    }
}

/**
 * The reminder as a notification: the energy scale to tap, in Android's own frame. Where the phone hides private
 * content on the lock screen, it only says that there is a daily entry.
 */
object ReminderNotification {
    const val CHANNEL = "energy"

    val LEVELS: List<Int> = Rules.ENERGY.map { it.toInt() }

    private val fields = listOf(R.id.energy_m3, R.id.energy_m2, R.id.energy_m1, R.id.energy_0, R.id.energy_p1, R.id.energy_p2, R.id.energy_p3)

    /** Also renames an existing one after a change of the language. */
    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_DEFAULT)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** About [day], seen on [today]; gone by itself after [timeoutMs]. */
    fun build(context: Context, day: LocalDate, today: LocalDate, note: EnergyNote, timeoutMs: Long): Notification {
        val title = title(context, day, today, note)
        val date = formatDateShort(day, context.resources.configuration.locales[0])
        fun frame() = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.launcher_background))
            .setCategory(Notification.CATEGORY_REMINDER)
        return frame()
            // Title and text are for devices that read notifications out or show them their own way.
            .setContentTitle(title)
            .setContentText(date)
            .setSubText(date)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomContentView(scale(context, R.layout.reminder_small, day, title, note))
            .setCustomBigContentView(
                scale(context, R.layout.reminder_large, day, title, note).apply {
                    setTextViewText(R.id.reminder_low, context.getString(energyLabel(LEVELS.first())))
                    setTextViewText(R.id.reminder_high, context.getString(energyLabel(LEVELS.last())))
                },
            )
            .setContentIntent(open(context))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(timeoutMs)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(frame().setContentTitle(context.getString(R.string.reminder_private)).build())
            .build()
    }

    private fun title(context: Context, day: LocalDate, today: LocalDate, note: EnergyNote): String = when (note) {
        EnergyNote.Open -> context.getString(if (day >= today) R.string.energy_today else R.string.energy_yesterday)
        is EnergyNote.Sending -> context.getString(R.string.reminder_sending, energyText(context.resources, note.level))
        is EnergyNote.Saved -> context.getString(R.string.reminder_saved, energyText(context.resources, note.level))
        is EnergyNote.Taken -> context.getString(R.string.reminder_taken, energyText(context.resources, note.level))
        is EnergyNote.Waiting -> context.getString(R.string.reminder_waiting, energyText(context.resources, note.level))
        EnergyNote.Failed -> context.getString(R.string.reminder_failed)
    }

    private fun scale(context: Context, layout: Int, day: LocalDate, title: String, note: EnergyNote) = RemoteViews(context.packageName, layout).apply {
        setTextViewText(R.id.reminder_title, title)
        for ((field, level) in fields.zip(LEVELS)) {
            setContentDescription(field, energyText(context.resources, level))
            if (level == note.level) setInt(field, "setBackgroundResource", R.drawable.energy_mark)
            setOnClickPendingIntent(field, tap(context, EnergyTap(day, level, note.level)))
        }
    }

    private fun tap(context: Context, tap: EnergyTap): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, ReminderReceiver::class.java).setData(tap.toUri()), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun open(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).setAction(MainActivity.OPEN_TODAY), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
