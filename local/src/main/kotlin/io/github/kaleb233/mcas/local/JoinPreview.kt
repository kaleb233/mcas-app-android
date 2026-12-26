package io.github.kaleb233.mcas.local

import com.mcas.core.api.Endpoints
import com.mcas.core.store.RowStore
import com.mcas.core.sync.PhoneSync
import io.github.kaleb233.mcas.client.Compatibility
import io.github.kaleb233.mcas.client.McasApi
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.get
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** The days one side has entries for. */
data class HeldDays(val count: Int, val first: LocalDate?, val last: LocalDate?) {
    companion object {
        internal fun of(dates: Collection<LocalDate>) = HeldDays(dates.size, dates.minOrNull(), dates.maxOrNull())
    }
}

/**
 * What comes together when a phone that kept its data to itself starts to sync (ADR 0022). The person sees it before
 * anything happens; nothing of it is stored.
 */
data class JoinPreview(
    val phone: HeldDays,
    val server: HeldDays,
    /** Days with entries on both sides. */
    val both: Int,
    /** The two were in step before and the server still has that data: the sync goes on from there. */
    val known: Boolean,
    /**
     * The server has the very entries of this phone, although the sync cannot go on from there: the phone has an older state again, or
     * is a new one with a backup of the one before. Nothing will be there twice.
     */
    val same: Boolean = false,
) {
    companion object {
        /** As far back as the server answers in one request. */
        private const val DAYS = 3_650L

        /** So many of the days that both have tell whether they are the same entries; the latest ones may be of one side only. */
        private const val SAMPLE = 5

        /**
         * Asks both sides: [phone] for the data in [database], [server] for its own. Fails with a [McasException] when the
         * server cannot be reached, does not know the phone any more or is too old to sync, or when the phone's data cannot be read.
         */
        suspend fun load(
            database: LocalDatabase,
            phone: McasApi,
            server: McasApi,
            today: LocalDate,
            clock: () -> Long = System::currentTimeMillis,
            io: CoroutineDispatcher = Dispatchers.IO,
        ): JoinPreview {
            Compatibility.problem(server.get(Endpoints.info), sync = true)?.let { throw McasException(it) }
            val known = isKnown(PhoneSync(database.forSync, RowStore(clock, database)) { }, server, io)
            return coroutineScope {
                val (here, there) = listOf(phone, server).map { api -> async { api.heldDays(today) } }.map { it.await() }
                val both = here.intersect(there)
                val same = !known && both.sortedDescending().take(SAMPLE).any { day -> phone.entries(day).intersect(server.entries(day)).isNotEmpty() }
                JoinPreview(HeldDays.of(here), HeldDays.of(there), both.size, known, same)
            }
        }

        /** What is entered on [day], by id: an entry has the same one wherever it is. */
        private suspend fun McasApi.entries(day: LocalDate): Set<String> = get(Endpoints.day, path = mapOf("date" to day.toString())).run {
            (drinks.map { it.id } + meals.map { it.id } + medications.map { it.id } + dayTags.map { it.id } + nightEntries.map { it.id } + symptoms.map { it.id } +
                episodes.map { it.id } + vitals.map { it.id }).toSet()
        }

        private suspend fun isKnown(phone: PhoneSync, server: McasApi, io: CoroutineDispatcher): Boolean {
            val position = withContext(io) {
                try {
                    phone.lastPosition()
                } catch (e: Exception) {
                    // Also when both were joined on another page meanwhile, and the database is closed.
                    throw McasException(LocalErrors.problemOf(e), e)
                }
            } ?: return false
            return try {
                // Only whether it has that data still; nothing of the answer is kept.
                server.syncChanges(position, limit = 1)
                true
            } catch (e: McasException) {
                if ((e.problem as? Problem.Server)?.dataReplaced == true) false else throw e
            }
        }

        private suspend fun McasApi.heldDays(today: LocalDate): Set<LocalDate> =
            // A phone west of its server may already have entries for the server's tomorrow, and the other way round.
            get(Endpoints.days, query = mapOf("from" to today.minusDays(DAYS).toString(), "to" to today.plusDays(1).toString()))
                .map { LocalDate.parse(it.date) }.toSet()
    }
}
