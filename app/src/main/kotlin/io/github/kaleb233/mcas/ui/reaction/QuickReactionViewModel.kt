package io.github.kaleb233.mcas.ui.reaction

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.Rules
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.reaction.QuickReaction
import io.github.kaleb233.mcas.data.reminder.ready
import io.github.kaleb233.mcas.local.LocalErrors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/** What the small window shows. */
data class QuickData(
    /** Null until the phone has kept it, a moment after the tap. */
    val reaction: QuickReaction? = null,
    /** When the person tapped to come here (epoch ms). */
    val tappedAt: Long = 0,
    /** The reaction was going on before that tap. */
    val wentOn: Boolean = false,
    /** The person has just said how severe it is, and there is something to tell them. */
    val told: Boolean = false,
    /** Nothing is set up, so there is no journal. */
    val noJournal: Boolean = false,
    /** The phone could not keep it: its storage is full or failing. */
    val problem: Problem? = null,
    val end: QuickEnd? = null,
) {
    /** The tap may be about another reaction, unless it is just the same one twice. */
    val canBeAnother: Boolean get() = wentOn && reaction != null && tappedAt - reaction.tappedAt >= AGAIN_MS

    private companion object {
        const val AGAIN_MS = 10 * 60_000L
    }
}

/** The window closes, and why; what was kept is said in a short message. */
sealed interface QuickEnd {
    data object Closed : QuickEnd

    data class Graded(val reaction: QuickReaction) : QuickEnd

    data class Over(val reaction: QuickReaction) : QuickEnd
}

/**
 * The window after a tap on the tile, the button on the home screen or the app's icon. The start is kept already; everything here
 * can be left out. What the person says is kept on the phone before anything else, so the window never waits for the server.
 */
class QuickReactionViewModel(private val graph: AppGraph, private val handle: SavedStateHandle) : ViewModel() {
    private val _state = MutableStateFlow(QuickData())
    val state: StateFlow<QuickData> = _state.asStateFlow()

    private var id: String?
        get() = handle[ID]
        set(value) = handle.set(ID, value)

    init {
        // Android stopped the app in between, or the phone was turned.
        if (id != null) _state.update { it.copy(tappedAt = handle[TAPPED_AT] ?: 0, wentOn = handle[WENT_ON] ?: false, told = handle[TOLD] ?: false) }
        viewModelScope.launch { graph.reactions.kept.collect { all -> show(all) } }
        viewModelScope.launch { if (graph.session.ready() == SessionState.NotSetUp) _state.update { it.copy(noJournal = true) } }
    }

    private suspend fun show(all: List<QuickReaction>) {
        val id = id ?: return
        val reaction = all.find { it.id == id }
        when {
            reaction != null -> _state.update { it.copy(reaction = reaction) }
            // Said to be over somewhere else, or deleted: nothing to ask any more.
            graph.reactions.find(id) == null -> end(QuickEnd.Closed)
        }
    }

    private fun end(end: QuickEnd) = _state.update { it.copy(end = it.end ?: end) }

    /** The person tapped [at] this time. */
    fun tapped(at: Long) = work {
        _state.update { it.copy(tappedAt = at) }
        val begun = graph.reactions.begin(at) ?: return@work _state.update { it.copy(noJournal = true) }
        show(begun, at, wentOn = begun.tappedAt != at)
    }

    /** After the phone could not keep it: the same tap once more. */
    fun retry() = tapped(_state.value.tappedAt)

    /** The notification asks about the reaction [id]. */
    fun open(id: String) = work {
        val reaction = graph.reactions.find(id) ?: return@work end(QuickEnd.Closed)
        show(reaction, reaction.tappedAt, wentOn = false)
    }

    private fun show(reaction: QuickReaction, at: Long, wentOn: Boolean) {
        id = reaction.id
        handle[TAPPED_AT] = at
        handle[WENT_ON] = wentOn
        handle[TOLD] = false
        _state.value = QuickData(reaction, at, wentOn)
    }

    /** The tap was about another reaction than the one going on. */
    fun another() = work {
        val at = _state.value.tappedAt
        show(graph.reactions.beginAnother(at), at, wentOn = false)
    }

    fun beganEarlier(minutes: Int) = work { id?.let { graph.reactions.beganEarlier(it, minutes) } }

    /** Closes the window as soon as the phone has kept it, unless there is something the person has to know. */
    fun grade(grade: Int) {
        val id = id ?: return
        work {
            val kept = graph.reactions.say(id, grade) ?: return@work end(QuickEnd.Closed)
            if (Rules.discussWithDoctor(grade, emptyList())) {
                handle[TOLD] = true
                _state.update { it.copy(told = true, problem = null) }
            } else {
                end(QuickEnd.Graded(kept))
            }
            graph.reactions.save(id)
        }
    }

    /** Back to the four grades, after a slip. */
    fun gradeAgain() {
        handle[TOLD] = false
        _state.update { it.copy(told = false, wentOn = true) }
    }

    fun over() {
        val id = id ?: return
        val at = graph.clock()
        work {
            val kept = graph.reactions.sayOver(id, at) ?: return@work end(QuickEnd.Closed)
            end(QuickEnd.Over(kept))
            graph.reactions.save(id)
        }
    }

    fun mistake() = work {
        id?.let { graph.reactions.discard(it) }
        end(QuickEnd.Closed)
    }

    /** Goes on when the window is closed. */
    private fun work(block: suspend () -> Unit) {
        graph.appScope.launch {
            try {
                block()
            } catch (e: IOException) {
                _state.update { it.copy(problem = LocalErrors.problemOf(e)) }
            }
        }
    }

    private companion object {
        const val ID = "id"
        const val TAPPED_AT = "tappedAt"
        const val WENT_ON = "wentOn"
        const val TOLD = "told"
    }
}
