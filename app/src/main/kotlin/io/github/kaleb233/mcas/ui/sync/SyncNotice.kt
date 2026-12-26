package io.github.kaleb233.mcas.ui.sync

import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.data.StoredPairing
import io.github.kaleb233.mcas.local.SyncState

/** The sync as "More" and its own page show it; [pairing] is null when it is lost. */
data class SyncInfo(val pairing: StoredPairing?, val state: SyncState) {
    /** The server does not know this phone (any more); it has to be paired again. */
    val unpaired: Boolean get() = pairing == null || (state.problem as? Problem.Server)?.pairingInvalid == true
}

/** What the person has to do for the sync, the most important first; Today shows nothing else about it. */
sealed interface SyncNotice {
    /** The pairing is lost or was ended in the web app. */
    data object Unpaired : SyncNotice

    /** The server's data was replaced: which one counts? */
    data object Replaced : SyncNotice

    /** Server or app is too old. */
    data class Incompatible(val problem: Problem) : SyncNotice

    data class Questions(val count: Int) : SyncNotice

    /** Changes have been on this phone only since [since], for more than three days in which the server could have had them. */
    data class Waiting(val since: Long, val problem: Problem?) : SyncNotice

    companion object {
        const val WAIT_MS = 3 * 24 * 60 * 60 * 1000L

        fun of(info: SyncInfo, now: Long): SyncNotice? {
            val sync = info.state
            val problem = sync.problem
            // Entries of a phone that kept them to itself before are older, but did not wait.
            val waiting = sync.pendingSince?.let { maxOf(it, info.pairing?.since ?: 0) }
            return when {
                info.unpaired -> Unpaired
                problem is Problem.Server && problem.dataReplaced -> Replaced
                problem is Problem.Incompatible || problem == Problem.NeedsSetup -> Incompatible(problem)
                sync.issues.isNotEmpty() -> Questions(sync.issues.size)
                waiting != null && now - waiting > WAIT_MS -> Waiting(waiting, problem)
                else -> null
            }
        }
    }
}
