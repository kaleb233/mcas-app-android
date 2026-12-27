package io.github.kaleb233.mcas

import io.github.kaleb233.mcas.data.Session
import io.github.kaleb233.mcas.data.reaction.Kept
import io.github.kaleb233.mcas.data.reaction.QuickReaction
import io.github.kaleb233.mcas.data.reaction.QuickReactions
import io.github.kaleb233.mcas.data.reaction.ReactionNotifier
import io.github.kaleb233.mcas.data.reaction.ReactionStore
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException

class MemoryReactionStore(kept: List<QuickReaction> = emptyList()) : ReactionStore {
    override val state = MutableStateFlow(kept)

    /** Writing fails with it. */
    var failure: IOException? = null

    /** On a phone writing takes a moment, and something else happens meanwhile. */
    var pause: suspend () -> Unit = {}

    override suspend fun update(change: (List<QuickReaction>) -> List<QuickReaction>) {
        failure?.let { throw it }
        pause()
        state.value = change(state.value)
        pause()
    }
}

/** What the notifications say, one per reaction. */
class FakeReactionNotifier : ReactionNotifier {
    override var allowed = true
    val shown = linkedMapOf<String, QuickReaction>()
    val over = linkedMapOf<String, Kept>()
    var until: Long? = null

    override fun show(reaction: QuickReaction, until: Long) {
        shown[reaction.id] = reaction
        this.until = until
    }

    override fun over(reaction: QuickReaction, kept: Kept, until: Long) {
        shown -= reaction.id
        over[reaction.id] = kept
        this.until = until
    }

    override fun remove(id: String) {
        shown -= id
        over -= id
    }

    override fun removeAll() {
        shown.clear()
        over.clear()
    }
}

/** Everything the reactions with one tap need from Android, replaced. */
class ReactionFakes(
    val store: MemoryReactionStore = MemoryReactionStore(),
    val notifier: FakeReactionNotifier = FakeReactionNotifier(),
    val retry: FakeRetry = FakeRetry(),
) {
    fun reactions(session: Session, clock: () -> Long) = QuickReactions(session, store, retry, notifier, clock, { TestData.ZONE })
}
