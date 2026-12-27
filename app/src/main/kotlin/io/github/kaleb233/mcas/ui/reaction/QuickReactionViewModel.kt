package io.github.kaleb233.mcas.ui.reaction

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.Rules
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.data.reaction.QuickReaction
import io.github.kaleb233.mcas.data.reaction.goingOn
import io.github.kaleb233.mcas.data.reaction.of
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
    /** What there is to see is from before somebody looked at the window: nothing for a locked phone. */
    val old: Boolean = false,
    /** The person has just said how severe it is, and there is something to tell them. */
    val told: Boolean = false,
    /** Nothing is set up, so there is no journal. */
    val noJournal: Boolean = false,
    /** The phone could not keep it: its storage is full or failing. */
    val problem: Problem? = null,
    val end: QuickEnd? = null,
) {
    /** The tap may be about another reaction, unless it is just the same one twice. */
    val canBeAnother: Boolean get() = wentOn && reaction != null && tappedAt - reaction.tappedAt >= QuickReaction.MOMENT_MS

    /** The person has just said that it is an emergency: nothing takes this away from them. */
    val emergency: Boolean get() = told && reaction?.grade == EMERGENCY
}

/** The grade that means an emergency. */
const val EMERGENCY = 4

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
        if (id != null) {
            _state.update { it.copy(tappedAt = handle[TAPPED_AT] ?: 0, wentOn = handle[WENT_ON] ?: false, old = handle[OLD] ?: false, told = handle[TOLD] ?: false) }
        }
        viewModelScope.launch { graph.reactions.kept.collect { all -> guarded { show(all) } } }
        viewModelScope.launch { if (graph.session.ready() == SessionState.NotSetUp) _state.update { it.copy(noJournal = true) } }
    }

    /** Follows the reaction. The tap may turn out to be about another one than it was taken for: the phone had not heard of an end, or of another beginning. */
    private suspend fun show(all: List<QuickReaction>) {
        val id = id ?: return
        val tap = _state.value.tappedAt
        val reaction = all.of(id, tap)
        when {
            // Unless the list is from before the tap was kept.
            reaction == null -> if (!_state.value.told && graph.reactions.find(id, tap) == null) end(QuickEnd.Closed)
            // The list that comes next has it.
            reaction.fresh && reaction.tappedAt == tap && !decided && (all - reaction).goingOn(tap) != null -> graph.reactions.reconsider(tap)
            reaction.id == id -> _state.update { it.copy(reaction = reaction) }
            else -> {
                this.id = reaction.id
                val wentOn = reaction.tappedAt != tap
                val old = wentOn || handle[LEFT] ?: false
                handle[WENT_ON] = wentOn
                handle[OLD] = old
                _state.update { it.copy(reaction = reaction, wentOn = wentOn, old = old, told = it.told && reaction.grade != null) }
            }
        }
    }

    /** It is not for the phone to say which reaction the tap is about: the person has said so, or is not looking. */
    private val decided: Boolean get() = handle[DECIDED] ?: false

    private fun end(end: QuickEnd) = _state.update { it.copy(end = it.end ?: end) }

    /** The person tapped [at] this time. */
    fun tapped(at: Long) = work {
        _state.update { it.copy(tappedAt = at) }
        val begun = graph.reactions.begin(at) ?: return@work _state.update { it.copy(noJournal = true) }
        val wentOn = begun.tappedAt != at
        show(begun, at, wentOn, old = wentOn, decided = false)
        // It may have been ended elsewhere since.
        if (wentOn) graph.reactions.refresh()
    }

    /** After the phone could not keep it: the same tap once more. */
    fun retry() = tapped(_state.value.tappedAt)

    /** The notification asks about the reaction [id]. */
    fun open(id: String) = work {
        val reaction = graph.reactions.find(id) ?: return@work end(QuickEnd.Closed)
        show(reaction, reaction.tappedAt, wentOn = false, old = true, decided = true)
    }

    private fun show(reaction: QuickReaction, at: Long, wentOn: Boolean, old: Boolean, decided: Boolean) {
        id = reaction.id
        handle[TAPPED_AT] = at
        handle[WENT_ON] = wentOn
        handle[OLD] = old
        handle[DECIDED] = decided
        handle[TOLD] = false
        // How long nobody has looked at the window counts from now on.
        handle[LEFT] = false
        handle.remove<Long>(LEFT_AT)
        _state.value = QuickData(reaction, at, wentOn, old)
    }

    /** The tap was about another reaction than the one going on. */
    fun another() = work {
        val at = _state.value.tappedAt
        // First of all: the list with the new one may be here before this goes on.
        handle[DECIDED] = true
        id?.let { show(graph.reactions.beginAnother(it, at), at, wentOn = false, old = false, decided = true) }
    }

    fun beganEarlier(minutes: Int) = about { id, tap -> graph.reactions.beganEarlier(id, minutes, tap) }

    /** Closes the window as soon as the phone has kept it, unless there is something the person has to know. */
    fun grade(grade: Int) {
        val at = graph.clock()
        about { id, tap ->
            val kept = graph.reactions.say(id, grade, at, tap) ?: return@about end(QuickEnd.Closed)
            if (Rules.discussWithDoctor(grade, emptyList())) {
                handle[TOLD] = true
                _state.update { it.copy(reaction = kept, told = true, problem = null) }
            } else {
                end(QuickEnd.Graded(kept))
            }
            graph.reactions.save(kept.id)
        }
    }

    /** Back to the four grades, after a slip. */
    fun gradeAgain() {
        handle[TOLD] = false
        _state.update { it.copy(told = false) }
    }

    fun over() {
        val at = graph.clock()
        about { id, tap ->
            val kept = graph.reactions.sayOver(id, at, tap) ?: return@about end(QuickEnd.Closed)
            end(QuickEnd.Over(kept))
            graph.reactions.save(kept.id)
        }
    }

    fun mistake() = about { id, tap ->
        graph.reactions.discard(id, tap)
        end(QuickEnd.Closed)
    }

    /** Nobody sees the window any more. */
    fun left() {
        handle[LEFT_AT] = graph.clock()
        handle[LEFT] = true
        handle[OLD] = true
        handle[DECIDED] = true
        _state.update { it.copy(old = true) }
    }

    /** Somebody sees it again. On a locked phone that is over with what was said before; only the way to help stays for a while. */
    fun seen(locked: Boolean) {
        val left = handle.remove<Long>(LEFT_AT) ?: return
        val state = _state.value
        if (!locked || !state.told || state.emergency && graph.clock() - left < EMERGENCY_MS) return
        gradeAgain()
        end(QuickEnd.Closed)
    }

    /** What the person says is about the reaction in the window, or about the one their tap turns out to have begun. */
    private fun about(block: suspend (id: String, tap: Long) -> Unit) = work { id?.let { block(it, _state.value.tappedAt) } }

    /** Goes on when the window is closed. */
    private fun work(block: suspend () -> Unit) {
        graph.appScope.launch { guarded(block) }
    }

    /** The phone's storage may be full or failing. */
    private suspend fun guarded(block: suspend () -> Unit) = try {
        block()
    } catch (e: IOException) {
        _state.update { it.copy(problem = LocalErrors.problemOf(e)) }
    }

    private companion object {
        const val ID = "id"
        const val TAPPED_AT = "tappedAt"
        const val WENT_ON = "wentOn"
        const val OLD = "old"
        const val TOLD = "told"
        const val DECIDED = "decided"
        const val LEFT = "left"
        const val LEFT_AT = "leftAt"

        /** How long the way to help stays on a phone that was locked meanwhile. */
        const val EMERGENCY_MS = 10 * 60_000L
    }
}
