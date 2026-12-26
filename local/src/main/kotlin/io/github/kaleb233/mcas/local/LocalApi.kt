package io.github.kaleb233.mcas.local

import com.mcas.core.api.ApiException
import com.mcas.core.api.Body
import com.mcas.core.api.Endpoint
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.McasJson
import com.mcas.core.api.Method
import com.mcas.core.api.badRequest
import com.mcas.core.service.Clash
import com.mcas.core.service.DayService
import com.mcas.core.service.EntryService
import com.mcas.core.service.EveningService
import com.mcas.core.service.Operations
import com.mcas.core.service.Params
import com.mcas.core.service.ProfileService
import com.mcas.core.service.ScheduleService
import com.mcas.core.service.TrialService
import com.mcas.core.service.VitalService
import com.mcas.core.service.WriteContext
import com.mcas.core.store.RowStore
import com.mcas.core.store.ValueException
import io.github.kaleb233.mcas.client.Answer
import io.github.kaleb233.mcas.client.LiveEvent
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.checkParameters
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import java.time.ZoneId

/**
 * [McasApi] on the phone's own database (ADR 0021): the same calls answered by core's [Operations], the code the
 * server answers them with. Writes are recorded as [WriteContext.LOCAL] and change rows in merge mode like a paired
 * device; errors are the server's ([Problem.Server] with core's error codes), a failing database is [Problem.Local].
 * Pairing, the device and live events are the server's own and not answered here.
 */
class LocalApi(
    private val db: LocalDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
    /** The phone's time zone, read at every call: days and default ranges follow it when the person travels. */
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** With sync: asks the person where a change of the server and an edit meet; otherwise the newer edit wins. */
    private val clash: Clash? = null,
) : McasApi {
    private val store = RowStore(clock, db)
    private val entries = EntryService(db, store)

    @Volatile
    private var cached: Pair<ZoneId, Operations>? = null

    private fun operations(): Operations {
        val zone = zone()
        cached?.let { (cachedZone, operations) -> if (cachedZone == zone) return operations }
        // Files belong to the server's documents; the phone has none.
        val days = DayService(db, store, zone, fileExists = { false })
        val schedules = ScheduleService(db, store, entries, zone)
        return Operations(
            entries, days, ProfileService(db, store, zone), VitalService(db, store, entries, zone), schedules,
            EveningService(db, store, entries, zone), TrialService(db, store, entries, schedules, zone), clock, zone,
        ).also { cached = zone to it }
    }

    /** Every endpoint answered on the phone. */
    val endpoints: Set<Endpoint<*, *>> get() = operations().endpoints

    override suspend fun <I, O> call(
        endpoint: Endpoint<I, O>,
        input: I,
        path: Map<String, String>,
        query: Map<String, String?>,
        editedAt: Long?,
    ): Answer<O> {
        endpoint.checkParameters(path, query)
        val operations = operations()
        require(endpoint in operations.endpoints) { "$endpoint is not answered on the phone" }
        // Like a paired device: changes and deletes merge field by field, dated to when the person saved.
        val merge = endpoint.method == Method.PUT || endpoint.method == Method.PATCH || endpoint.method == Method.DELETE
        val context = WriteContext(source = WriteContext.LOCAL, merge = merge, clientEditedAt = if (merge) editedAt else null, clash = clash)
        return withContext(io) {
            try {
                val value = WriteContext.within(context) { operations.handle(endpoint, received(endpoint, input), CallParams(path, query)) }
                Answer(value, context.conflicts.distinct())
            } catch (e: ApiException) {
                // Refused like on the server. Every failure rolls the write back, so even a 5xx left nothing behind.
                throw McasException(if (e.status < 500) Problem.Server(e.status, e.code, e.message, e.details) else LocalErrors.problemOf(e), e)
            } catch (e: ValueException) {
                throw McasException(Problem.Server(400, ErrorCodes.VALIDATION, e.message), e)
            } catch (e: Exception) {
                throw McasException(LocalErrors.problemOf(e), e)
            }
        }
    }

    /** The stream is the server's: with sync, the app listens to that one and loads what it announces. */
    override fun events(): Flow<LiveEvent> = flow { awaitCancellation() }

    /**
     * [input] as the server would receive it: encoded and decoded with the API's JSON, so values JSON cannot carry
     * are refused as there (400 bad_request) and defaults are applied the same way.
     */
    private fun <I> received(endpoint: Endpoint<I, *>, input: I): I {
        val body = endpoint.request as? Body.Json ?: return input
        return try {
            McasJson.decodeFromString(body.serializer, McasJson.encodeToString(body.serializer, input))
        } catch (e: SerializationException) {
            throw ApiException(400, ErrorCodes.BAD_REQUEST, e.message)
        } catch (e: IllegalArgumentException) {
            throw ApiException(400, ErrorCodes.BAD_REQUEST, e.message)
        }
    }

    private class CallParams(private val path: Map<String, String>, private val query: Map<String, String?>) : Params {
        override fun path(name: String): String = path[name] ?: badRequest(ErrorCodes.VALIDATION, "$name is required")

        override fun query(name: String): String? = query[name]
    }
}
