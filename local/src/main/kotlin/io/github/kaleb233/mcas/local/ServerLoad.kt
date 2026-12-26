package io.github.kaleb233.mcas.local

import com.mcas.core.api.Endpoints
import com.mcas.core.store.RowStore
import com.mcas.core.sync.PhoneSync
import com.mcas.core.sync.run
import io.github.kaleb233.mcas.client.Compatibility
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** How far a [ServerLoad] is, in rows; [total] is known after the first page. */
data class LoadProgress(val loaded: Int = 0, val total: Int? = null)

/**
 * Loads all of a server's data into a new database on this phone (ADR 0022). The app goes on with what it has until
 * the finished database is put in place ([LocalStore.adopt], [LocalStore.replace]), so a load that never finishes
 * changes nothing.
 */
class ServerLoad(
    private val store: LocalStore,
    private val api: McasApi,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private var database: LocalDatabase? = null

    private val _progress = MutableStateFlow(LoadProgress())
    val progress: StateFlow<LoadProgress> = _progress.asStateFlow()

    /**
     * The finished database, for [LocalStore.adopt] or [LocalStore.replace]. After a failure ([McasException],
     * [LocalStoreException]) another call goes on where the last one stopped. Never call it twice at once.
     */
    suspend fun load(): LocalDatabase = withContext(io) {
        Compatibility.problem(api.get(Endpoints.info), sync = true)?.let { throw McasException(it) }
        val db = database ?: store.newForSync().also {
            database = it
            _progress.value = LoadProgress()
        }
        // What follows from the entries the server has settled; the first sync looks once more.
        val phone = PhoneSync(db.forSync, RowStore(clock, db)) { }
        try {
            phone.run(
                changes = { position ->
                    api.syncChanges(position).also { page ->
                        val loaded = _progress.value.loaded + page.rows.size
                        _progress.value = LoadProgress(loaded, loaded + page.remaining)
                    }
                },
                push = { api.call(Endpoints.syncPush, it).value },
            )
        } catch (e: McasException) {
            // The server's data was replaced in between: what is here belongs to what it had before.
            if ((e.problem as? Problem.Server)?.dataReplaced == true) discard()
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw LocalStoreException(LocalErrors.problemOf(e), e)
        }
        db
    }

    /** Throws away what was loaded, unless it is in place already; another [load] starts from the beginning. */
    suspend fun cancel() = withContext(io) { discard() }

    private fun discard() {
        database?.let(store::discard)
        database = null
    }
}
