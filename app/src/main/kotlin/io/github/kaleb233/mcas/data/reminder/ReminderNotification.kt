package io.github.kaleb233.mcas.data.reminder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.icu.text.ListFormatter
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import com.mcas.core.Rules
import com.mcas.core.api.McasJson
import io.github.kaleb233.mcas.MainActivity
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.ui.energyLabel
import io.github.kaleb233.mcas.ui.energyNumber
import io.github.kaleb233.mcas.ui.energyText
import io.github.kaleb233.mcas.ui.formatDateShort
import java.time.LocalDate

/** What the notification says about its day. */
sealed interface DayNote {
    /** Whether the person should have the time to do something about it. */
    val stays: Boolean get() = false
}

/** About its energy, with the scale. */
sealed interface EnergyNote : DayNote {
    /** The value its scale marks. */
    val level: Int?

    /** Asks for the value. */
    data object Open : EnergyNote {
        override val level: Int? get() = null
        override val stays get() = true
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
        override val stays get() = true
    }
}

/** About the rest of the day (ADR 0024). */
sealed interface EveningNote : DayNote {
    /** Asks whether everything else was as usual, after what became of the [energy] (null: there was a value already); "yes" enters the [meals]. */
    data class Ask(val energy: EnergyNote?, val meals: List<KnownMeal>) : EveningNote {
        override val stays get() = true
    }

    data object Sending : EveningNote

    /** As usual, and the [meals] are in the journal. */
    data class Saved(val meals: List<KnownMeal>) : EveningNote

    /** Something else was said about the day before, which the person had not seen: that stays. */
    data object Taken : EveningNote

    data class Waiting(val meals: List<KnownMeal>) : EveningNote

    data object Failed : EveningNote {
        override val stays get() = true
    }
}

/** "Yes" to the question about [day], which named these [meals]. */
data class EveningYes(val day: LocalDate, val meals: List<KnownMeal>) {
    /** The day tells the taps apart for Android; the meals travel along. */
    fun putInto(intent: Intent): Intent =
        intent.setData(Uri.Builder().scheme(SCHEME).authority(day.toString()).build()).putExtra(MEALS, McasJson.encodeToString(meals))

    companion object {
        private const val SCHEME = "mcas-evening"
        private const val MEALS = "meals"

        fun of(intent: Intent): EveningYes? {
            val uri = intent.data?.takeIf { it.scheme == SCHEME } ?: return null
            return EveningYes(LocalDate.parse(uri.authority), intent.getStringExtra(MEALS)?.let { McasJson.decodeFromString<List<KnownMeal>>(it) }.orEmpty())
        }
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
 * The reminder as a notification: the energy scale to tap, then "yes" and "no" for the rest of the day, in Android's own
 * frame. Where the phone hides private content on the lock screen, it only says that there is a daily entry.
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
    fun build(context: Context, day: LocalDate, today: LocalDate, note: DayNote, timeoutMs: Long): Notification {
        val date = formatDateShort(day, context.resources.configuration.locales[0])
        val title = title(context, day, today, note)
        val text = text(context, note)
        fun frame() = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.launcher_background))
            .setCategory(Notification.CATEGORY_REMINDER)
        return frame()
            // Where the content below is the app's own, title and text are for devices that read notifications out or
            // show them their own way.
            .setContentTitle(title)
            .setContentText(text ?: date)
            .setSubText(date)
            .apply {
                when (note) {
                    is EnergyNote -> decorated(scale(context, R.layout.reminder_small, day, title, note), legend(context, scale(context, R.layout.reminder_large, day, title, note)))
                    is EveningNote.Ask -> decorated(
                        choice(context, R.layout.reminder_evening_small, day, listOfNotNull(notSaved(context, note.energy), question(context, day, today)).joinToString(". "), note),
                        choice(context, R.layout.reminder_evening_large, day, title, note).apply {
                            setTextViewText(R.id.reminder_enters, text.orEmpty())
                            setViewVisibility(R.id.reminder_enters, if (text == null) View.GONE else View.VISIBLE)
                        },
                    )
                    is EveningNote -> style = Notification.BigTextStyle().bigText(text ?: date)
                }
            }
            .setContentIntent(open(context))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(timeoutMs)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(frame().setContentTitle(context.getString(R.string.reminder_private)).build())
            .build()
    }

    private fun Notification.Builder.decorated(small: RemoteViews, large: RemoteViews) =
        setStyle(Notification.DecoratedCustomViewStyle()).setCustomContentView(small).setCustomBigContentView(large)

    private fun title(context: Context, day: LocalDate, today: LocalDate, note: DayNote): String = when (note) {
        EnergyNote.Open -> context.getString(if (day >= today) R.string.energy_today else R.string.energy_yesterday)
        is EnergyNote.Sending -> context.getString(R.string.reminder_sending, energyText(context.resources, note.level))
        is EnergyNote.Saved -> context.getString(R.string.reminder_saved, energyText(context.resources, note.level))
        is EnergyNote.Taken -> context.getString(R.string.reminder_taken, energyText(context.resources, note.level))
        is EnergyNote.Waiting -> context.getString(R.string.reminder_waiting, energyText(context.resources, note.level))
        EnergyNote.Failed -> context.getString(R.string.reminder_failed)
        // First what became of the energy, on a line of its own.
        is EveningNote.Ask -> listOfNotNull(note.energy?.let { title(context, day, today, it) }, question(context, day, today)).joinToString("\n")
        EveningNote.Sending -> context.getString(R.string.evening_sending)
        is EveningNote.Saved -> context.getString(R.string.evening_saved)
        EveningNote.Taken -> context.getString(R.string.evening_taken_title)
        is EveningNote.Waiting -> context.getString(R.string.evening_waiting)
        EveningNote.Failed -> context.getString(R.string.reminder_failed)
    }

    /** That the tapped value was not saved, or not yet, has to be said folded up, too; that it was goes without saying. */
    private fun notSaved(context: Context, energy: EnergyNote?): String? = when (energy) {
        is EnergyNote.Taken -> context.getString(R.string.reminder_taken, energyNumber(energy.level))
        is EnergyNote.Waiting -> context.getString(R.string.reminder_waiting, energyNumber(energy.level))
        else -> null
    }

    private fun question(context: Context, day: LocalDate, today: LocalDate): String =
        context.getString(if (day >= today) R.string.evening_question else R.string.evening_question_yesterday)

    /** What the title does not say: the usual meals it is about. */
    private fun text(context: Context, note: DayNote): String? = when (note) {
        is EveningNote.Ask -> note.meals.takeIf { it.isNotEmpty() }?.let { context.getString(R.string.evening_enters, names(it)) }
        is EveningNote.Saved -> entered(context, note.meals)
        is EveningNote.Waiting -> note.meals.takeIf { it.isNotEmpty() }?.let { names(it) }
        EveningNote.Taken -> context.getString(R.string.evening_taken)
        else -> null
    }

    private fun entered(context: Context, meals: List<KnownMeal>): String? =
        if (meals.isEmpty()) {
            null
        } else {
            val names = ListFormatter.getInstance(context.resources.configuration.locales[0]).format(meals.map { it.name })
            context.resources.getQuantityString(R.plurals.evening_entered, meals.size, names)
        }

    private fun names(meals: List<KnownMeal>): String = meals.joinToString(", ") { it.name }

    private fun scale(context: Context, layout: Int, day: LocalDate, title: String, note: EnergyNote) = RemoteViews(context.packageName, layout).apply {
        setTextViewText(R.id.reminder_title, title)
        for ((field, level) in fields.zip(LEVELS)) {
            setContentDescription(field, energyText(context.resources, level))
            if (level == note.level) setInt(field, "setBackgroundResource", R.drawable.energy_mark)
            setOnClickPendingIntent(field, broadcast(context, Intent(context, ReminderReceiver::class.java).setData(EnergyTap(day, level, note.level).toUri())))
        }
    }

    private fun legend(context: Context, views: RemoteViews) = views.apply {
        setTextViewText(R.id.reminder_low, context.getString(energyLabel(LEVELS.first())))
        setTextViewText(R.id.reminder_high, context.getString(energyLabel(LEVELS.last())))
    }

    /** "Yes" saves right here, "no" opens the app to say what was different. */
    private fun choice(context: Context, layout: Int, day: LocalDate, title: String, note: EveningNote.Ask) = RemoteViews(context.packageName, layout).apply {
        setTextViewText(R.id.reminder_title, title)
        setTextViewText(R.id.evening_yes_text, context.getString(R.string.evening_yes))
        setTextViewText(R.id.evening_no_text, context.getString(R.string.evening_no))
        setOnClickPendingIntent(R.id.evening_yes, broadcast(context, EveningYes(day, note.meals).putInto(Intent(context, ReminderReceiver::class.java))))
        setOnClickPendingIntent(R.id.evening_no, activity(context, OpenToday(different = day)))
    }

    private fun broadcast(context: Context, intent: Intent): PendingIntent =
        PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun open(context: Context): PendingIntent = activity(context, OpenToday())

    private fun activity(context: Context, open: OpenToday): PendingIntent = PendingIntent.getActivity(
        context, 0, open.putInto(Intent(context, MainActivity::class.java)), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/** The reminder was tapped: the app goes to Today, where it asks – with [different], to say what was different about that day. */
data class OpenToday(val different: LocalDate? = null) {
    /** The day in the address tells the two apart for Android. */
    fun putInto(intent: Intent): Intent = intent.setAction(ACTION).setData(different?.let { Uri.Builder().scheme(SCHEME).authority(it.toString()).build() })

    companion object {
        const val ACTION = "io.github.kaleb233.mcas.OPEN_TODAY"
        private const val SCHEME = "mcas-day"

        fun of(intent: Intent): OpenToday? {
            if (intent.action != ACTION) return null
            return OpenToday(intent.data?.takeIf { it.scheme == SCHEME }?.authority?.let(LocalDate::parse))
        }
    }
}
