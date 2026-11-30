package io.github.kaleb233.mcas.data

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

sealed interface RowResult<out O> {
    data class Saved<O>(val answer: Answer<O>) : RowResult<O>

    /** The row was deleted in the meantime (somewhere else); there is nothing left to save. */
    data object Gone : RowResult<Nothing>

    data class Unknown(val problem: Problem) : RowResult<Nothing>

    data class Failed(val problem: Problem) : RowResult<Nothing>
}

/**
 * Sends one row. The state is stored as [RowState.Unknown] with the exact JSON *before* the request leaves, so even a
 * process stopped mid-request resends the same data; a clear refusal turns it back to [RowState.Pending].
 */
suspend fun <I, O> sendRow(
    api: McasApi,
    row: RowSave,
    endpoint: Endpoint<I, O>,
    serializer: KSerializer<I>,
    fresh: () -> I,
    persist: (RowSave) -> Unit,
    path: Map<String, String> = emptyMap(),
    query: Map<String, String?> = emptyMap(),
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
        when {
            problem.outcomeUnknown -> RowResult.Unknown(problem)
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
