package io.github.kaleb233.mcas.local

import androidx.sqlite.SQLiteDriver
import com.mcas.core.Ids
import com.mcas.core.api.API_REVISION
import com.mcas.core.api.API_VERSION
import com.mcas.core.api.ApiException
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.InfoDto
import com.mcas.core.api.Method
import com.mcas.core.api.PairResultDto
import com.mcas.core.api.ScheduleSuggestionDto
import com.mcas.core.api.SyncPushInput
import com.mcas.core.api.UserDto
import com.mcas.core.api.badRequest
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
import com.mcas.core.store.Sql
import com.mcas.core.store.Tables
import com.mcas.core.store.Values
import com.mcas.core.sync.SyncService
import io.github.kaleb233.mcas.client.Answer
import io.github.kaleb233.mcas.client.Compatibility
import io.github.kaleb233.mcas.client.LiveEvent
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertIs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * A server in the same process: core's half of the sync and its operations on a database of their own in [dir]. The
 * calls of a phone go through [api], where a test can lose them; [web] reads and writes like the web app.
 */
class InProcessServer(dir: File, driver: SQLiteDriver, private val clock: () -> Long, private val zone: ZoneId) : AutoCloseable {
    private val files = LocalStore(dir, driver, clock)
    private val database = files.create()
    private val store = RowStore(clock)
    private val entries = EntryService(database, store)
    private val schedules = ScheduleService(database, store, entries, zone)
    private val operations = Operations(
        entries, DayService(database, store, zone) { false }, ProfileService(database, store, zone), VitalService(database, store, entries, zone),
        schedules, EveningService(database, store, entries, zone), TrialService(database, store, entries, schedules, zone), clock, zone,
    )
    private var epoch = 1
    private val sync = SyncService(database, store, entries, operations, zone) { "epoch-$epoch" }

    /**
     * What `GET /api/info` says; a test may let the server be older: before 3 it has no sync, before 4 no notes about
     * intakes, before 5 no evening answer, before 6 no trials.
     */
    var revision = API_REVISION

    val web: McasApi = object : McasApi {
        override suspend fun <I, O> call(endpoint: Endpoint<I, O>, input: I, path: Map<String, String>, query: Map<String, String?>, editedAt: Long?): Answer<O> =
            Answer(answer(WriteContext(), endpoint, input, path, query))

        override fun events(): Flow<LiveEvent> = MutableSharedFlow()
    }

    fun api(device: String = "device-1") = DeviceApi("device:$device")

    /** Looks into the server's database. */
    fun <T> read(block: (Sql) -> T): T = database.read(block)

    /** A copy of everything as it is now, for [restore]. */
    fun backup(): ByteArray {
        val copy = files.backupCopy(database)
        return copy.readBytes().also { files.discardCopy(copy) }
    }

    /** Puts a backup back: what was written since is gone, and the phones see other data than before. */
    fun restore(backup: ByteArray) {
        files.restore(database, assertIs<LocalStore.RestoreCheck.Ready>(files.prepareRestore(backup.inputStream())).prepared)
        epoch++
    }

    private var closed = false

    /** From now on the phones cannot reach it: what an app still asks while a test ends must not fail in another way. */
    override fun close() {
        closed = true
        database.close()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <I, O> answer(context: WriteContext, endpoint: Endpoint<I, O>, input: I, path: Map<String, String>, query: Map<String, String?>): O {
        val params = object : Params {
            override fun path(name: String): String = path.getValue(name)

            override fun query(name: String): String? = query[name]
        }
        return try {
            WriteContext.within(context) {
                when (endpoint) {
                    Endpoints.info -> info() as O
                    Endpoints.pair -> PairResultDto("device-1", "not-a-token", UserDto("user-1", "sample"), info()) as O
                    Endpoints.syncChanges, Endpoints.syncPush -> {
                        if (revision < 3) throw ApiException(404, ErrorCodes.NOT_FOUND)
                        for ((table, since) in mapOf("intake_exceptions" to 4, "usual_meals" to 5, "trials" to 6)) {
                            if (revision < since && table in query["tables"].orEmpty()) badRequest(ErrorCodes.VALIDATION, "unknown table $table")
                        }
                        if (endpoint == Endpoints.syncPush) {
                            sync.push(input as SyncPushInput) as O
                        } else {
                            sync.changes(query.getValue("since")!!.toLong(), query["mark"], query.getValue("tables")!!.split(','), pageSize) as O
                        }
                    }
                    Endpoints.unpair -> Unit as O
                    Endpoints.scheduleSuggestions -> suggestions as O
                    Endpoints.evening, Endpoints.enterUsualMeal, Endpoints.usualMeals.create, Endpoints.usualMeals.update, Endpoints.usualMeals.delete ->
                        if (revision < Compatibility.EVENING_REVISION) throw ApiException(404, ErrorCodes.NOT_FOUND) else operations.handle(endpoint, input, params)
                    in TRIALS -> if (revision < Compatibility.TRIALS_REVISION) throw ApiException(404, ErrorCodes.NOT_FOUND) else operations.handle(endpoint, input, params)
                    Endpoints.day -> (operations.handle(endpoint, input, params) as DayDetailDto)
                        .let { if (revision < Compatibility.EVENING_REVISION) it.copy(usualMeals = emptyList()) else it }
                        .let { if (revision < Compatibility.TRIALS_REVISION) it.copy(trials = emptyList()) else it } as O
                    else -> operations.handle(endpoint, input, params)
                }
            }
        } catch (e: ApiException) {
            throw McasException(Problem.Server(e.status, e.code, e.message, e.details), e)
        }
    }

    private fun info() = InfoDto("MCAS Tracker Server", "0.0.0", "8", zone.id, false, clock(), 26_214_400, apiVersion = API_VERSION, apiRevision = revision)

    /** A step of a food challenge with [foodId] that the person has just called severe: only the web app has those. */
    fun severeStep(foodId: String) = database.write { sql ->
        val step = buildJsonObject { put("dayOffset", 0); put("amount", "1 TL"); put("time", clock() - 3_600_000); put("outcome", "SEVERE") }
        val challenge = mapOf("id" to Ids.newId(), "foodItemId" to foodId, "startDate" to Instant.ofEpochMilli(clock()).atZone(zone).toLocalDate().toString(), "steps" to JsonArray(listOf(step)))
        store.put(sql, Tables.foodChallenges, Values.complete(Tables.foodChallenges, challenge, null, clock()), EntryService.SOURCE)
        entries.settle(sql)
    }

    /** What the server's analysis would suggest as regular medication. */
    var suggestions = emptyList<ScheduleSuggestionDto>()

    /** Rows per page of the sync. */
    var pageSize = SyncService.PAGE

    /** The server as one phone reaches it. [before] and [after] run around every call: one that throws loses it, or its answer. */
    inner class DeviceApi(private val source: String) : McasApi {
        val calls = mutableListOf<Endpoint<*, *>>()
        val live = MutableSharedFlow<LiveEvent>()
        var before: suspend (Endpoint<*, *>) -> Unit = {}
        var after: suspend (Endpoint<*, *>) -> Unit = {}

        /** While set, every call fails with this. */
        var down: Problem? = null

        override suspend fun <I, O> call(endpoint: Endpoint<I, O>, input: I, path: Map<String, String>, query: Map<String, String?>, editedAt: Long?): Answer<O> {
            calls += endpoint
            if (closed) throw McasException(Problem.Unreachable)
            down?.let { throw McasException(it) }
            before(endpoint)
            // As a paired phone asks for it: what is created or done is never merged, only what is changed.
            val answer = answer(WriteContext(source, merge = editedAt != null && endpoint.method in MERGED), endpoint, input, path, query)
            after(endpoint)
            return Answer(answer)
        }

        override fun events(): Flow<LiveEvent> = live

        fun callsTo(endpoint: Endpoint<*, *>): Int = calls.count { it === endpoint }
    }

    private companion object {
        val MERGED = setOf(Method.PUT, Method.PATCH, Method.DELETE)

        /** What a server from before trials does not know. */
        val TRIALS: Set<Endpoint<*, *>> = with(Endpoints) { setOf(trialList, trials.create, trials.update, trials.delete, trialCheck, trialReport, endTrial, setTrialDay, setTrialVerdict, applyTrialVerdict) }
    }
}
