package io.github.kaleb233.mcas

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.kaleb233.mcas.ui.EntryKind
import java.time.LocalDate

/** What the app was opened for from outside: a notification, the window of a reaction, or the app's icon. */
sealed interface Opening {
    /** What tells one apart from another for Android, which keeps one pending intent per action and address. */
    fun putInto(intent: Intent): Intent

    companion object {
        fun of(intent: Intent): Opening? = OpenToday.of(intent) ?: OpenSymptoms.of(intent) ?: OpenEntry.of(intent) ?: OpenCard.takeIf { intent.action == OpenCard.ACTION }
    }
}

/** The reminder was tapped: the app goes to Today, where it asks – with [different], to say what was different about that day. */
data class OpenToday(val different: LocalDate? = null) : Opening {
    override fun putInto(intent: Intent): Intent = intent.setAction(ACTION).setData(different?.let { address(SCHEME, it.toString()) })

    companion object {
        const val ACTION = "io.github.kaleb233.mcas.OPEN_TODAY"
        private const val SCHEME = "mcas-day"

        fun of(intent: Intent): OpenToday? {
            if (intent.action != ACTION) return null
            return OpenToday(intent.data?.takeIf { it.scheme == SCHEME }?.authority?.let(LocalDate::parse))
        }
    }
}

/** What came with the reaction [id], which began on [day]. */
data class OpenSymptoms(val id: String, val day: LocalDate) : Opening {
    override fun putInto(intent: Intent): Intent = intent.setAction(ACTION).setData(address(SCHEME, day.toString(), id))

    companion object {
        const val ACTION = "io.github.kaleb233.mcas.OPEN_SYMPTOMS"
        private const val SCHEME = "mcas-symptoms"

        fun of(intent: Intent): OpenSymptoms? {
            val uri = intent.data?.takeIf { intent.action == ACTION && it.scheme == SCHEME } ?: return null
            return OpenSymptoms(uri.lastPathSegment ?: return null, LocalDate.parse(uri.authority))
        }
    }
}

/** A new entry of [kind] for today, from the app's icon (res/xml/shortcuts.xml). */
data class OpenEntry(val kind: EntryKind) : Opening {
    override fun putInto(intent: Intent): Intent = intent.setAction(ACTION).setData(Uri.fromParts(SCHEME, kind.name, null))

    companion object {
        const val ACTION = "io.github.kaleb233.mcas.NEW_ENTRY"
        const val SCHEME = "mcas-entry"

        fun of(intent: Intent): OpenEntry? {
            val name = intent.data?.takeIf { intent.action == ACTION && it.scheme == SCHEME }?.schemeSpecificPart
            return EntryKind.entries.find { it.name == name }?.let(::OpenEntry)
        }
    }
}

/** The emergency card. */
data object OpenCard : Opening {
    const val ACTION = "io.github.kaleb233.mcas.OPEN_CARD"

    override fun putInto(intent: Intent): Intent = intent.setAction(ACTION).setData(null)
}

private fun address(scheme: String, authority: String, path: String? = null): Uri =
    Uri.Builder().scheme(scheme).authority(authority).apply { path?.let { appendPath(it) } }.build()

/** Opens the app for [opening]. */
fun openApp(context: Context, opening: Opening): PendingIntent = PendingIntent.getActivity(
    context, 0, opening.putInto(Intent(context, MainActivity::class.java)), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)
