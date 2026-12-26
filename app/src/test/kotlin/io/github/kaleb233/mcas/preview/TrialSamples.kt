package io.github.kaleb233.mcas.preview

import com.mcas.core.Rules
import com.mcas.core.analysis.Sign
import com.mcas.core.api.CatalogDto
import com.mcas.core.api.ChallengeSafetyDto
import com.mcas.core.api.SafetyReasonDto
import com.mcas.core.api.TrialCheckDto
import com.mcas.core.api.TrialClearSignDto
import com.mcas.core.api.TrialDayDto
import com.mcas.core.api.TrialDayValuesDto
import com.mcas.core.api.TrialDto
import com.mcas.core.api.TrialGroupDto
import com.mcas.core.api.TrialNumbersDto
import com.mcas.core.api.TrialOtherDto
import com.mcas.core.api.TrialPartDto
import com.mcas.core.api.TrialReportDto
import com.mcas.core.api.TrialResultDto
import com.mcas.core.api.TrialSignDaysDto
import com.mcas.core.sync.SyncIssue
import com.mcas.core.sync.SyncQuestion
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.preview.Samples.Companion.TODAY
import io.github.kaleb233.mcas.ui.today.TodayData
import io.github.kaleb233.mcas.ui.trials.TrialData
import io.github.kaleb233.mcas.ui.trials.TrialDraft
import io.github.kaleb233.mcas.ui.trials.TrialEditState
import io.github.kaleb233.mcas.ui.trials.TrialIssue
import io.github.kaleb233.mcas.ui.trials.TrialKind
import io.github.kaleb233.mcas.ui.trials.TrialStartState
import io.github.kaleb233.mcas.ui.trials.TrialsData
import io.github.kaleb233.mcas.ui.trials.current
import io.github.kaleb233.mcas.ui.trials.isOver
import io.github.kaleb233.mcas.ui.trials.of
import io.github.kaleb233.mcas.ui.trials.toEditDraft
import java.time.LocalDate
import java.time.LocalDateTime

/** Early afternoon: what is usually eaten at eight in the morning begins tomorrow. */
private val NOW: LocalDateTime = TODAY.atTime(14, 50)

/** Invented trials (ADR 0025), as the server would send them. The numbers are counted from the days, as in `core`. */
val Samples.trials: TrialSamples get() = TrialSamples(this)

class TrialSamples(private val samples: Samples) {
    private fun pick(german: String, english: String) = samples.pick(german, english)

    private fun id(name: String) = samples.id(name)

    fun catalog(): CatalogDto = samples.catalog().let { catalog ->
        catalog.copy(
            foods = catalog.foods.map { if (it.id == id("tomato")) it.copy(tolerance = "UNKNOWN") else it } +
                listOf(samples.food("pear", pick("Birne", "Pear"), "FRUIT"), samples.food("millet", pick("Hirse", "Millet"), "GRAIN")),
        )
    }

    private fun trial(
        kind: TrialKind,
        thing: String,
        start: String,
        end: String,
        verdict: String? = null,
        amount: String? = null,
        time: String? = null,
        dose: Double? = null,
        times: List<String> = emptyList(),
        everyDays: Int = 1,
        skipped: List<String> = emptyList(),
        comment: String? = null,
        endsAt: Long? = null,
    ) = TrialDto(
        id("trial-$thing-$start"), kind.code, id(thing).takeIf { kind == TrialKind.Food }, id(thing).takeIf { kind.ofMedication }, thing.takeIf { kind == TrialKind.Habit }, dose, times, everyDays,
        start, end, null, endsAt, amount, time, skipped, verdict, null, false, comment, 1, samples.created, samples.created,
    )

    private fun food(thing: String, start: String, end: String, verdict: String? = null, amount: String? = pick("1 Portion", "1 portion"), time: String? = "12:30", skipped: List<String> = emptyList(), comment: String? = null) =
        trial(TrialKind.Food, thing, start, end, verdict, amount, time, skipped = skipped, comment = comment)

    private fun group(
        vararg trials: TrialDto,
        state: String = "OVER",
        day: Int? = null,
        days: Int? = null,
        resultOn: String? = null,
        result: TrialResultDto = TrialResultDto(state),
        safety: ChallengeSafetyDto = SAFE,
        /** What the state is about, if it is not the first. */
        current: TrialDto = trials.first(),
        comparable: Boolean = true,
    ) = TrialGroupDto(trials.toList(), current.id, state, day, days, resultOn, comparable, result, trials.firstOrNull { it.isOver(TODAY) && !it.held }?.verdict, safety)

    private fun result(outcome: String, vararg leading: Sign, clear: List<TrialClearSignDto> = emptyList(), trials: Int = 1) =
        TrialResultDto(outcome, Sign.entries.map(Sign::name), leading.map(Sign::name), clear, trials)

    val running: TrialGroupDto get() = group(food("oats", "2026-11-18", "2026-11-22", time = "08:00"), state = "RUNNING", day = 3, days = 5, resultOn = "2026-12-08")

    private val walk get() = pick("Spazieren am Abend", "Evening walk")

    private val pears
        get() = group(
            food("pear", "2026-10-12", "2026-10-16", skipped = listOf("2026-10-14")), food("pear", "2026-09-18", "2026-09-22", "TOLERATED"), food("pear", "2026-08-28", "2026-08-30", "UNCLEAR"),
            result = result("NO_CLEAR_DIFFERENCE", trials = 2),
        )

    private fun tomato(verdict: String? = null, safety: ChallengeSafetyDto = SAFE) = group(
        food("tomato", "2026-10-24", "2026-10-28", verdict), result = result("WORSE", Sign.ENERGY, Sign.THIRST, clear = listOf(TrialClearSignDto("ENERGY", true))), safety = safety,
    )

    private val dose get() = trial(TrialKind.Dose, "famotidine", "2026-11-01", "2026-11-14", dose = 40.0)

    /** What is being tried, what is planned, and what came of the rest. */
    fun list(empty: Boolean = false, problem: Problem? = null) = TrialsData(
        TODAY,
        if (problem != null) null else if (empty) emptyList() else listOf(
            running,
            group(trial(TrialKind.Omit, "cetirizine", "2026-12-12", "2026-12-14"), state = "PLANNED", days = 3, resultOn = "2026-12-30"),
            pears.let { it.copy(trials = it.trials.map { trial -> trial.copy(verdict = "TOLERATED") }, verdict = "TOLERATED") },
            tomato("NOT_TOLERATED"),
            group(trial(TrialKind.Habit, walk, "2026-09-05", "2026-09-11", "BETTER"), trial(TrialKind.Habit, walk, "2026-08-10", "2026-08-16", "BETTER"), result = result("BETTER", Sign.NIGHT, trials = 2)),
            group(food("millet", "2026-07-20", "2026-07-24", "UNCLEAR"), result = result("NO_CLEAR_DIFFERENCE")),
        ),
        catalog(), loading = false, problem = problem,
    )

    /** One that does not begin, one that waits for days to compare with, one nobody has judged yet, two with a severe reaction, and one of which only the energy is known. */
    fun listWaiting() = TrialsData(
        TODAY,
        listOf(
            held,
            group(dose, state = "WAITING", day = 5, days = 14, resultOn = "2026-11-30"),
            heldBeside,
            tomato(),
            group(food("millet", "2026-07-20", "2026-07-24", "UNCLEAR"), result = energyOnly("NO_CLEAR_DIFFERENCE")),
            group(food("oats", "2026-07-20", "2026-07-24", "NOT_TOLERATED"), result = result("GAPS"), safety = severe),
            group(food("pear", "2026-06-20", "2026-06-22", "TOLERATED"), food("pear", "2026-05-20", "2026-05-24"), result = result("TOO_FEW_DAYS"), safety = severe.copy(confirmed = true)),
        ),
        catalog(), loading = false,
    )

    private fun energyOnly(outcome: String) = TrialResultDto(outcome, listOf(Sign.ENERGY.name), emptyList(), emptyList(), 1)

    /** The next one is planned while the last one waits for days to compare with; there was a severe reaction in between, and nobody has confirmed anything. */
    private val heldBeside: TrialGroupDto
        get() = listOf(food("pear", "2026-11-24", "2026-11-26").copy(held = true), food("pear", "2026-11-10", "2026-11-14")).let { trials ->
            group(*trials.toTypedArray(), state = "WAITING", day = 4, days = 14, resultOn = "2026-12-01", current = trials[1], safety = severe)
        }

    /** Planned at the beginning of the month; since then there was a severe reaction with it. */
    private val held: TrialGroupDto
        get() = listOf(food("millet", "2026-11-20", "2026-11-22").copy(held = true), food("millet", "2026-07-20", "2026-07-24", "UNCLEAR")).let { trials ->
            group(*trials.toTypedArray(), state = "HELD", days = 3, result = result("NO_CLEAR_DIFFERENCE"), safety = severe)
        }

    // ---- The days --------------------------------------------------------------------------------

    /** Values of consecutive days, one sign each: `-` nothing said, digits as they are, `m`/`n`/`o` for minus 1 to 3. */
    private fun values(text: String): List<Int?> = text.filterNot { it == ' ' }.map { if (it == '-') null else if (it.isDigit()) it.digitToInt() else -(it - 'm' + 1) }

    /** The days from two weeks before [trial] on, as far as [energy] goes. */
    private fun part(
        trial: TrialDto,
        energy: String,
        thirst: String,
        night: String,
        complaints: String,
        others: List<TrialOtherDto> = emptyList(),
        critical: List<SafetyReasonDto> = emptyList(),
        alike: Int = 0,
    ): TrialPartDto {
        val (start, end) = LocalDate.parse(trial.startDate) to LocalDate.parse(trial.endDate)
        val series = listOf(energy, thirst, night, complaints).map(::values)
        val days = series[0].indices.map { i ->
            val date = start.plusDays(i - 14L)
            val part = when {
                date < start -> "BEFORE"
                date.toString() in trial.skippedDates -> "SKIPPED"
                date <= end -> "TRIAL"
                date == end.plusDays(1) -> "NEXT"
                date == end.plusDays(2) -> "LEFT_OUT"
                else -> "AFTER"
            }
            TrialDayValuesDto(date.toString(), part, series[0][i], series[1][i], series[2][i], series[3][i])
        }
        fun count(sign: Sign, parts: Set<String>): TrialSignDaysDto {
            val said = days.filter { it.part in parts }.mapNotNull { it.of(sign) }
            return TrialSignDaysDto(said.size, said.takeIf { it.isNotEmpty() }?.average(), said.count { it > 0 }, said.count { it < 0 })
        }
        return TrialPartDto(trial.id, days, Sign.entries.map { TrialNumbersDto(it.name, count(it, setOf("TRIAL", "NEXT")), count(it, setOf("BEFORE", "AFTER"))) }, critical, others, alike)
    }

    /** Fewer good days, more thirst: the trial of the approved design. */
    fun worse(verdict: String? = null, saving: Boolean = false) = tomato(verdict).let { group ->
        TrialData(
            TODAY,
            TrialReportDto(
                group,
                listOf(
                    part(
                        group.current,
                        "101m010 1001-01 mmnmn m 0 100m110 1-10101",
                        "0010000 0000-00 01111 0 0 0001000 0-00000",
                        "0100000 1000-m0 00101 1 0 0000010 0-0m000",
                        "0001000 0100-00 00111 0 0 0100100 0-00000",
                        others = listOf(TrialOtherDto("MEDICATION", "2026-11-05", id("famotidine"))),
                    ),
                ),
            ),
            catalog(), loading = false, saving = saving,
        )
    }

    /** The third of its kind: what all of them say together comes first, a day was left out, and one had too few answers. */
    fun repeated() = pears.let { group ->
        TrialData(
            TODAY,
            TrialReportDto(
                group,
                listOf(
                    part(
                        group.trials[0], "1010m01 1010010 10m01 0 1 0110010 1001010", "0000100 0000000 00000 0 0 0100000 0000000", "0000000 0100000 01000 0 0 0000000 0010000",
                        "0010000 0000000 00000 0 0 0000001 0000000", alike = 3,
                    ),
                    part(group.trials[1], "0110100 1m01001 01010 1 0 1010010 0110100", "0000000 0100000 00000 0 0 0000000 0000000", "0010000 0000000 00010 0 0 0000100 0000000", "0000000 0010000 00000 1 0 0000000 0000000"),
                    part(group.trials[2], "1-0--01 0--1-0- -1- - 0 -10--1- 0--1-0-", "0-0--00 0--0-0- -0- - 0 -00--0- 0--0-0-", "0-1--00 0--0-0- -0- - 0 -00--0- 0--0-0-", "0-0--00 0--0-0- -0- - 0 -00--0- 0--0-0-"),
                ),
            ),
            catalog(), loading = false,
        )
    }

    /** The third day; with a [critical] reaction on the second. */
    fun runningDetail(critical: Boolean = false) = running.let { group ->
        TrialData(
            TODAY,
            TrialReportDto(
                if (critical) group.copy(safety = severe) else group,
                listOf(part(group.current, "0101101 m010110 0m-", "0000000 1000000 01-", "0100000 0000010 00-", "0000000 1000000 01-", critical = if (critical) severe.reasons.take(1) else emptyList())),
            ),
            catalog(), loading = false,
        )
    }

    /** Another dose, and the days to compare with are not over. */
    fun waiting() = group(dose, state = "WAITING", day = 5, days = 14, resultOn = "2026-11-30").let { group ->
        TrialData(
            TODAY,
            TrialReportDto(
                group,
                listOf(part(dose, "010m100 1001-00 1101101 1011011 1 0 0100", "0000100 0000-00 0000000 0000000 0 0 0010", "0100000 1000-00 0m00000 0000m00 0 0 0000", "0000000 0010-00 0000000 0000000 0 0 0000")),
            ),
            catalog(), loading = false,
        )
    }

    /** Something in everyday life with better nights, without enough history to say more. */
    fun early() = group(trial(TrialKind.Habit, walk, "2026-10-20", "2026-10-26", comment = pick("eine halbe Stunde", "half an hour")), result = result("TOO_LITTLE_HISTORY")).let { group ->
        TrialData(
            TODAY,
            TrialReportDto(
                group,
                listOf(part(group.current, "0101101 0010110 1101011 1 0 0101001 0110100", "0000000 1000000 0000000 0 0 0010000 0000000", "0100100 0100010 00mm0m0 m 0 0100010 1000000", "0000000 1000000 0000000 0 0 0000100 0000000")),
            ),
            catalog(), loading = false,
        )
    }

    fun planned() = TrialData(TODAY, TrialReportDto(list().groups!![1], emptyList()), catalog(), loading = false)

    /** It does not begin; what came of the one before is there all the same. */
    fun heldDetail() = held.let { group ->
        TrialData(
            TODAY,
            TrialReportDto(
                group,
                listOf(part(group.trials[1], "1010m01 1010010 10m01 0 1 0110010 1001010", "0000100 0000000 00000 0 0 0100000 0000000", "0000000 0100000 01000 0 0 0000000 0010000", "0010000 0000000 00000 0 0 0000001 0000000")),
            ),
            catalog(), loading = false,
        )
    }

    /** The last one waits for its days, and the next one does not begin: its own card says why. */
    fun heldBesideDetail() = heldBeside.let { group ->
        TrialData(
            TODAY,
            TrialReportDto(group, listOf(part(group.current, "0101101 m010110 01m01 0 1 0101", "0000000 1000000 01000 0 0 0010", "0100000 0000010 00000 0 0 0000", "0000000 1000000 01000 0 0 0000"))),
            catalog(), loading = false,
        )
    }

    /** Compared by the energy alone, as there are too few evening answers. */
    fun energyOnlyDetail() = group(food("oats", "2026-10-24", "2026-10-28"), result = energyOnly("WORSE")).let { group ->
        TrialData(
            TODAY,
            TrialReportDto(
                group,
                listOf(part(group.current, "101m010 1001001 mmnmn m 0 100m110 1010101", "------- ------- ----- - - 000--00 0-00-00", "------- ------- ----- - - 000--00 0-00-00", "------- ------- ----- - - 000--00 0-00-00")),
            ),
            catalog(), loading = false,
        )
    }

    /** Too close to another one: there will be nothing to say about it. */
    fun notComparable() = group(food("oats", "2026-11-18", "2026-11-22", time = "08:00"), state = "RUNNING", day = 3, days = 5, comparable = false).let { group ->
        TrialData(TODAY, TrialReportDto(group, listOf(part(group.current, "0101101 m010110 0m-", "0000000 1000000 01-", "0100000 0000010 00-", "0000000 1000000 01-"))), catalog(), loading = false)
    }

    // ---- Today -----------------------------------------------------------------------------------

    /** The third day of a trial, [without] it; with [critical] something happened that says stop. Another trial waits for a verdict. */
    fun today(energy: Samples.Energy? = null, without: Boolean = false, critical: Boolean = false, ready: Boolean = false): TodayData {
        val data = samples.today(energy = energy)
        val group = if (critical) running.copy(safety = severe) else running
        val trial = group.current.let { if (without) it.copy(skippedDates = listOf(TODAY.toString())) else it }
        val day = TrialDayDto(trial, TODAY.toString(), 1, 3, 5, !without, timestamp = samples.at("08:00").takeUnless { without })
        return data.copy(day = data.day?.copy(trials = listOf(day)), catalog = catalog(), trials = listOfNotNull(group, tomato().takeIf { ready }))
    }

    /** The same day, but whether to stop could not be asked again: what was known before may be out of date. */
    fun todayUnknown() = today().copy(trialsUnknown = true)

    /** Another dose, ended this noon: what is due since is as usual. */
    fun todayEnded(): TodayData {
        val data = samples.today()
        val trial = trial(TrialKind.Dose, "cromoglicate", "2026-11-18", TODAY.toString(), dose = 300.0, endsAt = samples.at("12:05"))
        val group = group(trial, state = "WAITING", day = 0, days = 14, resultOn = "2026-12-06")
        return data.copy(day = data.day?.copy(trials = listOf(TrialDayDto(trial, TODAY.toString(), 1, 3, 3, true, timestamp = null))), catalog = samples.standing().catalog, trials = listOf(group))
    }

    /** The first day of one that does not begin. */
    fun todayHeld(): TodayData {
        val data = samples.today()
        return data.copy(day = data.day?.copy(trials = listOf(TrialDayDto(held.current, TODAY.toString(), 2, 1, 3, false, timestamp = null))), catalog = catalog(), trials = listOf(held))
    }

    // ---- Regular medication ----------------------------------------------------------------------

    private val tablet get() = trial(TrialKind.Dose, "cromoglicate", "2026-11-18", "2026-11-22", dose = 300.0)

    /** One of the regular ones has another dose for some days; or [new]: something is taken only for a trial. */
    fun standing(new: Boolean = false) =
        samples.standing().copy(tried = listOf(if (new) trial(TrialKind.Medication, "magnesium", "2026-11-18", "2026-11-22", dose = 300.0, times = listOf("08:00", "20:00")) else tablet))

    /** The medication whose dose is tried. */
    val medicationTried: String get() = id("cromoglicate")

    /** The emergency card while a regular medication is left out for some days. */
    fun card() = samples.card().copy(tried = listOf(trial(TrialKind.Omit, "cetirizine", "2026-11-18", "2026-11-22")))

    // ---- The sheets ------------------------------------------------------------------------------

    fun kinds() = TrialStartState(NOW, catalog = catalog(), phases = phases)

    private val phases get() = samples.standing().phases!!

    fun startFood() = kinds().copy(draft = TrialDraft.new(TrialKind.Food, NOW, pick("1 Portion", "1 portion")).copy(thingId = id("oats")), check = CHECKED)

    /** A new medication, with everything the form can ask for. */
    fun startMedication() = kinds().copy(
        draft = TrialDraft.new(TrialKind.Medication, NOW, "").copy(thingId = id("magnesium"), dose = "300", times = listOf("08:00", "20:00"), days = null, until = "2026-12-04"),
        catalog = samples.standing().catalog, check = CHECKED, added = setOf(id("magnesium")),
    )

    /** The same the next day: it begins later than the button said, and the plan could not be loaded again. */
    fun startLate() = startMedication().let { state -> state.copy(draft = state.draft!!.begun(NOW.plusDays(1)), now = NOW.plusDays(1), moved = true, loadProblem = Problem.Timeout(false), check = null) }

    /** Another dose that is the usual one, on days that belong to another trial. */
    fun startDose() = kinds().copy(
        draft = TrialDraft.new(TrialKind.Dose, NOW, "").copy(thingId = id("cromoglicate"), dose = "200"),
        check = CHECKED.copy(overlaps = running.current, challenge = true), issues = setOf(TrialIssue.SameDose, TrialIssue.Overlaps),
    )

    /** A food with a severe reaction, soon after another trial; the person wants to begin today although it is past eight. */
    fun startAfterReaction() = kinds().copy(
        draft = TrialDraft.new(TrialKind.Food, NOW, pick("1 Portion", "1 portion")).copy(thingId = id("tomato"), start = TODAY.toString(), dated = true),
        check = CHECKED.copy(safety = severe, freeDays = 4), issues = setOf(TrialIssue.ConfirmationMissing),
    )

    /** The same, written down when it was over. */
    fun startPast() = startAfterReaction().let { state -> state.copy(draft = state.draft!!.copy(start = "2026-10-02"), issues = emptySet()) }

    /** Something that is taken regularly is no new medication. */
    fun startRegular() = startMedication().let { state -> state.copy(draft = state.draft!!.copy(thingId = id("cromoglicate")), issues = setOf(TrialIssue.Unfitting)) }

    /** Leaving out a medication when none is taken regularly. */
    fun startWithout() = kinds().copy(draft = TrialDraft.new(TrialKind.Omit, NOW, ""), phases = emptyList())

    /** Something in everyday life; the answer to the request got lost. */
    fun startUnknown() = kinds().copy(draft = TrialDraft.new(TrialKind.Habit, NOW, "").copy(title = walk, days = 7), check = CHECKED, unknown = true, problem = Problem.Timeout(true))

    fun ending() = TrialEditState(NOW, running.current, running.current.toEditDraft(), catalog())

    fun endingDose() = TrialEditState(NOW, tablet, tablet.toEditDraft(), samples.standing().catalog)

    fun editing(deleting: Boolean = false) = running.current.let { trial ->
        TrialEditState(NOW, trial, trial.toEditDraft().copy(comment = pick("mit Wasser gekocht", "cooked in water")), catalog(), confirmingDelete = deleting)
    }

    /** Planned and held back, it is to begin today after all, although it is past eight and there was a severe reaction with it. */
    fun editingAsking() = food("tomato", "2026-11-22", "2026-11-24").let { trial ->
        TrialEditState(
            NOW, trial, trial.toEditDraft().copy(start = TODAY.toString(), end = "2026-11-22"), catalog(), problem = Problem.Server(409, "safety_confirmation_required"), asking = severe,
        )
    }

    /** Planned for later, it was to begin today; the sheet was left open over night. */
    fun editingLate() = food("rice", "2026-11-22", "2026-11-24").let { trial ->
        TrialEditState(NOW.plusDays(1), trial, trial.toEditDraft().copy(start = TODAY.toString(), end = "2026-11-22"), catalog(), moved = true)
    }

    fun editingDose(deleting: Boolean = false) = tablet.let { trial ->
        TrialEditState(NOW, trial, trial.toEditDraft().copy(times = listOf("08:00", "20:00")), samples.standing().catalog, confirmingDelete = deleting)
    }

    /** Two phones said something else about the same trial. */
    val issue: SyncIssue
        get() {
            val phone = mapOf(
                "kind" to Rules.Trials.FOOD, "foodItemId" to id("oats"), "medicationDefId" to null, "title" to null, "dose" to null, "times" to emptyList<String>(), "everyDays" to 1L, "startDate" to "2026-11-10", "endDate" to "2026-11-14",
                "amount" to pick("1 Portion", "1 portion"), "time" to "08:00", "skippedDates" to listOf("2026-11-12"), "verdict" to "TOLERATED", "comment" to null,
            )
            return samples.issue("trials", "trial", phone, phone + mapOf("endDate" to "2026-11-13", "verdict" to "UNCLEAR"), fields = setOf("startDate", "verdict"))
        }

    /** A trial changed here and deleted on the server: everything there is to say about it. */
    val issueDeleted: SyncIssue get() = samples.issue("trials", "trial", issue.phone.fields + mapOf("comment" to pick("mit Wasser", "with water")), question = SyncQuestion.DELETED_ON_SERVER, serverDeleted = true)

    /** A severe reaction on the second day of the trial that is going on, and one of the airways a while ago. */
    private val severe
        get() = ChallengeSafetyDto(
            required = true, confirmed = false,
            reasons = listOf(
                SafetyReasonDto("TRIAL_REACTION", samples.at("14:30"), "2026-11-19", 3, listOf("SKIN"), null, id("e1"), null, id("trial-oats-2026-11-18")),
                SafetyReasonDto("CRITICAL_SYMPTOM", samples.at("09:00"), "2026-08-14", 2, listOf("RESPIRATORY"), 40, null, null),
            ),
        )

    private companion object {
        val SAFE = ChallengeSafetyDto(required = false, confirmed = false, reasons = emptyList())
        val CHECKED = TrialCheckDto(SAFE, trials = 0, overlaps = null, freeDays = null, challenge = false)
    }
}
