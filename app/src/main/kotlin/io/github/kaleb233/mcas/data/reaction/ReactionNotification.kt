package io.github.kaleb233.mcas.data.reaction

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.text.format.DateFormat
import io.github.kaleb233.mcas.OpenSymptoms
import io.github.kaleb233.mcas.OpenToday
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.data.reminder.inBackground
import io.github.kaleb233.mcas.openApp
import io.github.kaleb233.mcas.ui.formatTime
import io.github.kaleb233.mcas.ui.gradeLabel
import io.github.kaleb233.mcas.ui.reaction.QuickReactionActivity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * A reaction as a notification: it stays while the reaction goes on, and one tap says that it is over. Where the phone hides private
 * content on the lock screen, it only says that there is a daily entry.
 */
object ReactionNotification {
    const val CHANNEL = "reaction"

    /** Also renames an existing one after a change of the language. */
    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.quick_channel), NotificationManager.IMPORTANCE_DEFAULT)
        // It answers the person's own tap: worth a place on the lock screen, but no reason for a sound.
        channel.setSound(null, null)
        channel.enableVibration(false)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** While it goes on, for [timeoutMs] at the most: how severe it is, or the question. */
    fun build(context: Context, reaction: QuickReaction, zone: ZoneId, timeoutMs: Long): Notification {
        val grade = reaction.grade
        return frame(context, timeoutMs)
            .setContentTitle(context.getString(R.string.quick_since, time(context, reaction.start, zone)))
            .setContentText(context.getString(if (grade == null) R.string.quick_ask else gradeLabel(grade)))
            .setWhen(reaction.start)
            .setShowWhen(true)
            .setOngoing(true)
            .apply {
                if (grade == null) {
                    setContentIntent(window(context, reaction.id))
                } else {
                    setContentIntent(openApp(context, OpenToday()))
                    addAction(action(context, R.string.quick_over, over(context, reaction.id)))
                    addAction(action(context, R.string.quick_symptoms, openApp(context, OpenSymptoms(reaction.id, LocalDate.parse(reaction.day), reaction.doubtful))))
                }
            }
            .build()
    }

    /** What became of "over", for a moment. */
    fun over(context: Context, reaction: QuickReaction, kept: Kept, zone: ZoneId, timeoutMs: Long): Notification {
        val text = when (kept) {
            Kept.Saved, Kept.Gone -> R.string.quick_over_saved
            Kept.Waiting -> R.string.energy_waiting
            is Kept.Failed -> R.string.reminder_failed
        }
        val span = listOfNotNull(reaction.start, reaction.end).joinToString(" – ") { time(context, it, zone) }
        return frame(context, timeoutMs)
            .setContentTitle(context.getString(R.string.quick_was, span))
            .setContentText(context.getString(text))
            .setContentIntent(openApp(context, OpenToday()))
            .setAutoCancel(true)
            .build()
    }

    private fun frame(context: Context, timeoutMs: Long): Notification.Builder = plain(context)
        .setCategory(Notification.CATEGORY_STATUS)
        .setOnlyAlertOnce(true)
        .setTimeoutAfter(timeoutMs)
        .setVisibility(Notification.VISIBILITY_PRIVATE)
        .setPublicVersion(plain(context).setContentTitle(context.getString(R.string.reminder_private)).build())

    private fun plain(context: Context) = Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification).setColor(context.getColor(R.color.launcher_background))

    private fun action(context: Context, title: Int, intent: PendingIntent) = Notification.Action.Builder(null, context.getString(title), intent).build()

    private fun time(context: Context, at: Long, zone: ZoneId): String =
        formatTime(Instant.ofEpochMilli(at).atZone(zone).toLocalTime(), DateFormat.is24HourFormat(context), context.resources.configuration.locales[0])

    private fun over(context: Context, id: String): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, ReactionReceiver::class.java).setData(ReactionReceiver.address(id)), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun window(context: Context, id: String): PendingIntent = PendingIntent.getActivity(
        context, 0, QuickReactionActivity.about(context, id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

class AndroidReactionNotifier(
    private val context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) : ReactionNotifier {
    private val manager = context.getSystemService(NotificationManager::class.java)

    override val allowed: Boolean
        get() = manager.areNotificationsEnabled() && manager.getNotificationChannel(ReactionNotification.CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    override fun show(reaction: QuickReaction, until: Long) {
        notify(reaction.id, until) { ReactionNotification.build(context, reaction, zone(), it) }
        restarts(true)
    }

    override fun over(reaction: QuickReaction, kept: Kept, until: Long) {
        notify(reaction.id, until) { ReactionNotification.over(context, reaction, kept, zone(), it) }
        restarts(others(reaction.id))
    }

    private fun notify(id: String, until: Long, notification: (timeoutMs: Long) -> Notification) {
        ReactionNotification.createChannel(context)
        manager.notify(id, ID, notification((until - clock()).coerceAtLeast(1)))
    }

    override fun remove(id: String) {
        manager.cancel(id, ID)
        restarts(others(id))
    }

    /** Whether another reaction than [id] goes on, as far as Android shows it. */
    private fun others(id: String) = manager.activeNotifications.any { it.id == ID && it.tag != id && it.isOngoing }

    override fun removeAll() {
        manager.activeNotifications.filter { it.id == ID }.forEach { manager.cancel(it.tag, ID) }
        restarts(false)
    }

    /** Without a reaction going on, Android need not start the app when the phone starts. */
    private fun restarts(on: Boolean) {
        val receiver = ComponentName(context, ReactionRestartReceiver::class.java)
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        if (context.packageManager.getComponentEnabledSetting(receiver) != state) context.packageManager.setComponentEnabledSetting(receiver, state, PackageManager.DONT_KILL_APP)
    }

    internal companion object {
        /** The reminder has the first. */
        const val ID = 2
    }
}

/** The phone was started, or the app was updated: Android has forgotten the notification of a reaction that goes on. */
class ReactionRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in ACTIONS) inBackground(context) { it.reactions.showAgain() }
    }

    private companion object {
        val ACTIONS = setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)
    }
}

/** "Over" in the notification of a reaction. */
class ReactionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // The moment of the tap, not when the app has started.
        val at = System.currentTimeMillis()
        val id = intent.data?.takeIf { it.scheme == SCHEME }?.schemeSpecificPart ?: return
        inBackground(context) { it.reactions.overFromNotification(id, at) }
    }

    companion object {
        private const val SCHEME = "mcas-reaction"

        fun address(id: String): Uri = Uri.fromParts(SCHEME, id, null)
    }
}
