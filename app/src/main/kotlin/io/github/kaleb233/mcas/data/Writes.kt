package io.github.kaleb233.mcas.data

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.Ids
import com.mcas.core.api.Endpoint
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.McasJson
import io.github.kaleb233.mcas.client.Answer
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

enum class RowState {
    /** Not sent yet, or refused clearly (4xx): the data may still change. */
    Pending,

    /** Sent, but no answer arrived: the server may have saved it. Only the same data may be sent again. */
    Unknown,

    Done,
}

/**
 * One row of a save and what is known about it (ADR 0018 on the phone). A new row gets its client id and creation
 * time when the sheet opens, so every attempt names the same row; [sentJson] keeps exactly what was sent while the
 * outcome is unknown, and [editedAt] the moment the person saved – both survive the app being stopped by Android.
 */
@Serializable
data class RowSave(
    /** Which row of the sheet: `main`, or the symptom or tag it stands for. */
    val key: String,
    val id: String = Ids.newId(),
    val createdAt: Long,
    val state: RowState = RowState.Pending,
    val sentJson: String? = null,
    val editedAt: Long? = null,
)

/**
 * The rows a screen saves, kept in its [SavedStateHandle] under [key] (ADR 0018): they survive Android stopping the
 * app, so a request without an answer is sent again with exactly the same data.
 */
class RowBook(private val handle: SavedStateHandle, private val key: String = "rows") {
    var rows: Map<String, RowSave> =
        handle.get<String>(key)?.let { McasJson.decodeFromString(ListSerializer(RowSave.serializer()), it).associateBy(RowSave::key) }.orEmpty()
        private set

    /** A row was sent without an answer: only the same data may go out again. */
    val unknown: Boolean get() = rows.values.any { it.state == RowState.Unknown }

    /** Keys of rows already saved (in a save of several rows they cannot change any more). */
    val doneKeys: Set<String> get() = rows.values.filter { it.state == RowState.Done }.map(RowSave::key).toSet()

    fun persist(row: RowSave) {
        rows = rows + (row.key to row)
        handle[key] = McasJson.encodeToString(ListSerializer(RowSave.serializer()), rows.values.toList())
    }

    /**
     * The next attempt for [key] starts over with a new id. For requests that make a new row on the side (a pause until a
     * day): once one was refused, its id may be used up by an earlier attempt nobody got an answer to.
     */
    fun forget(key: String) {
        rows = rows - key
        handle[this.key] = McasJson.encodeToString(ListSerializer(RowSave.serializer()), rows.values.toList())
    }

    /**
     * The row for [key]: a known row keeps id and creation time; one that was refused clearly gets [now] as its new
     * edit time, one with an unknown outcome keeps everything (it is resent unchanged). [id] marks the change of an
     * existing row; with [again], a row that is done starts over (the next change of the same row).
     */
    fun row(key: String, createdAt: Long, now: Long, id: String? = null, again: Boolean = false): RowSave {
        val known = rows[key]?.takeUnless { again && it.state == RowState.Done }
            ?: return RowSave(key = key, id = id ?: Ids.newId(), createdAt = createdAt, editedAt = if (id != null) now else null)
        return if (known.state == RowState.Pending && known.editedAt != null) known.copy(editedAt = now) else known
    }
}

sealed interface RowResult<out O> {
    data class Saved<O>(val answer: Answer<O>) : RowResult<O>

    /** The row was deleted in the meantime (somewhere else); there is nothing left to save. */
    data object Gone : RowResult<Nothing>

    data class Unknown(val problem: Problem) : RowResult<Nothing>

    data class Failed(val problem: Problem) : RowResult<Nothing>
}

/**
 * Sends one row. The state is stored as [RowState.Unknown] with the exact JSON *before* the request leaves, so even a
 * process stopped mid-request resends the same data; a clear refusal turns it back to [RowState.Pending]. Once it is
 * unknown whether a row arrived, only the server can say so.
 *
 * [arrived] is for rows the server never merges: a repeated request is stale there once the first one has arrived. It
 * looks the row up and returns it if it says what was sent; null if somebody else has changed it. A new row that arrived and
 * was changed since is refused when it is sent again, as something else with the same id: it is there, whatever it says now.
 */
suspend fun <I, O> sendRow(
    api: McasApi,
    row: RowSave,
    endpoint: Endpoint<I, O>,
    serializer: KSerializer<I>,
    fresh: () -> I,
    persist: suspend (RowSave) -> Unit,
    path: Map<String, String> = emptyMap(),
    query: Map<String, String?> = emptyMap(),
    arrived: (suspend (I) -> O?)? = null,
): RowResult<O> {
    val json = row.sentJson ?: McasJson.encodeToString(serializer, fresh())
    val sending = row.copy(state = RowState.Unknown, sentJson = json)
    persist(sending)
    return try {
        val answer = api.call(endpoint, McasJson.decodeFromString(serializer, json), path, query, row.editedAt)
        persist(sending.copy(state = RowState.Done, sentJson = null))
        RowResult.Saved(answer)
    } catch (e: McasException) {
        val problem = e.problem
        val repeated = row.sentJson != null && problem is Problem.Server && (problem.code == ErrorCodes.STALE || problem.code == ErrorCodes.ID_CONFLICT)
        when {
            // Without an answer of the server this time, what became of an earlier attempt is as open as before.
            problem.outcomeUnknown || row.sentJson != null && problem !is Problem.Server -> RowResult.Unknown(problem)
            repeated && arrived != null -> try {
                val stored = arrived(McasJson.decodeFromString(serializer, json))
                persist(sending.copy(state = if (stored != null) RowState.Done else RowState.Pending, sentJson = null))
                if (stored != null) RowResult.Saved(Answer(stored)) else RowResult.Failed(problem)
            } catch (e: McasException) {
                // Still nobody knows.
                RowResult.Unknown(e.problem)
            }
            problem is Problem.Server && problem.code == ErrorCodes.DELETED -> {
                persist(sending.copy(state = RowState.Done, sentJson = null))
                RowResult.Gone
            }
            else -> {
                persist(sending.copy(state = RowState.Pending, sentJson = null))
                RowResult.Failed(problem)
            }
        }
    }
}
