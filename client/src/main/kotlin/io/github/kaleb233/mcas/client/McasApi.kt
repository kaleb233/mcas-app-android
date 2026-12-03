package io.github.kaleb233.mcas.client

import com.mcas.core.api.Crud
import com.mcas.core.api.Endpoint
import kotlinx.coroutines.flow.Flow

/**
 * The server's API as the app uses it: every call goes through an endpoint description of `core`, so paths,
 * parameters, bodies and their serializers are the server's own. In client mode a [RemoteApi] talks to the paired
 * server; in standalone mode `LocalApi` (module `:local`) answers the same calls from the phone's own database.
 */
interface McasApi {
    /**
     * Calls [endpoint] with [input] (Unit for none), [path] parameters and [query] parameters (null values are left
     * out). Writes from a device change rows in merge mode (ADR 0018), dated to [editedAt] (the phone's clock when
     * the person saved). Throws [McasException].
     */
    suspend fun <I, O> call(
        endpoint: Endpoint<I, O>,
        input: I,
        path: Map<String, String> = emptyMap(),
        query: Map<String, String?> = emptyMap(),
        editedAt: Long? = null,
    ): Answer<O>

    /** Live events while collected; ends with a [McasException] when the stream cannot open or breaks. */
    fun events(): Flow<LiveEvent>
}

/**
 * Fails for path or query parameters that [this] endpoint does not take or that it misses: a mistake in the app, not
 * in the data, so it is never sent anywhere.
 */
fun Endpoint<*, *>.checkParameters(path: Map<String, String>, query: Map<String, String?>) {
    require(path.keys == pathParams.toSet()) { "$this needs path parameters $pathParams, got ${path.keys}" }
    val unknown = query.keys - this.query.map { it.name }.toSet()
    require(unknown.isEmpty()) { "$this has no query parameters $unknown" }
    val missing = this.query.filter { it.required && query[it.name] == null }.map { it.name }
    require(missing.isEmpty()) { "$this needs query parameters $missing" }
}

/** A successful answer; [conflicts] names fields both sides had changed (the newer edit won). */
data class Answer<O>(val value: O, val conflicts: List<String> = emptyList())

/** Events of `GET /api/events` (`ping` only keeps the stream open and is not passed on). */
sealed interface LiveEvent {
    /** Connected; [rev] is the newest change at that moment. */
    data class Ready(val rev: Long) : LiveEvent

    /** Rows of [tables] were written by [sources] (`web`, `device:<id>`). */
    data class Change(val rev: Long, val tables: List<String>, val sources: List<String>) : LiveEvent

    /** A backup was restored: everything may be different. */
    data object Reset : LiveEvent
}

suspend fun <O> McasApi.get(endpoint: Endpoint<Unit, O>, path: Map<String, String> = emptyMap(), query: Map<String, String?> = emptyMap()): O =
    call(endpoint, Unit, path, query).value

suspend fun <I, D> McasApi.create(crud: Crud<I, D>, input: I): D = call(crud.create, input).value

suspend fun <I, D> McasApi.update(crud: Crud<I, D>, id: String, input: I, editedAt: Long): Answer<D> =
    call(crud.update, input, path = mapOf("id" to id), editedAt = editedAt)

/** Deletes are final; a delete that wins over a newer change reports it in [Answer.conflicts]. */
suspend fun McasApi.delete(crud: Crud<*, *>, id: String, baseRev: Long, editedAt: Long): Answer<Unit> =
    call(crud.delete, Unit, path = mapOf("id" to id), query = mapOf("baseRev" to baseRev.toString()), editedAt = editedAt)
