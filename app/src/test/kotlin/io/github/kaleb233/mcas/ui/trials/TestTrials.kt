package io.github.kaleb233.mcas.ui.trials

import com.mcas.core.api.ChallengeSafetyDto
import com.mcas.core.api.SafetyReasonDto
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialGroupDto
import com.mcas.core.api.TrialResultDto

/** Invented trials for tests, as the server would send them. */
object TestTrials {
    fun trial(
        kind: TrialKind,
        thing: String,
        start: String,
        end: String,
        dose: Double? = null,
        times: List<String> = emptyList(),
        everyDays: Int = 1,
        amount: String? = null,
        time: String? = null,
        skipped: List<String> = emptyList(),
        verdict: String? = null,
        rev: Long = 1,
        endsAt: Long? = null,
        held: Boolean = false,
    ) = TrialDto(
        "$thing/$start", kind.code, thing.takeIf { kind == TrialKind.Food }, thing.takeIf { kind.ofMedication }, thing.takeIf { kind == TrialKind.Habit }, dose, times, everyDays, start, end, null, endsAt,
        amount, time, skipped, verdict, null, held, null, rev, 0, 0,
    )

    val SAFE = ChallengeSafetyDto(required = false, confirmed = false, reasons = emptyList())
    val SEVERE = ChallengeSafetyDto(true, false, listOf(SafetyReasonDto("TRIAL_REACTION", 0, "2026-11-19", 3, emptyList(), null, "e1", null, "oats/2026-11-18")), listOf("e1:3"))

    /** [current]: what the state is about, if it is not the first. */
    fun group(
        vararg trials: TrialDto,
        state: String = "OVER",
        current: TrialDto = trials.first(),
        day: Int? = null,
        days: Int? = null,
        resultOn: String? = null,
        comparable: Boolean = true,
        result: TrialResultDto = TrialResultDto(state),
        verdict: String? = null,
        safety: ChallengeSafetyDto = SAFE,
    ) = TrialGroupDto(trials.toList(), current.id, state, day, days, resultOn, comparable, result, verdict, safety)
}
