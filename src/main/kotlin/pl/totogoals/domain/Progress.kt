package pl.totogoals.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class Pace(val label: String) {
    NOT_STARTED("Not started"),
    NOTHING_PLANNED("No subgoals yet"),
    ON_TRACK("On track"),
    BEHIND("Behind"),
    AT_TARGET("At target"),
    OVERDUE("Past due"),
}

/** [fraction] is how much is done, [expected] how much of the goal's time has passed; both 0..1. */
data class Progress(val fraction: Double, val expected: Double, val pace: Pace)

object ProgressCalculator {
    /** How far below an even pace a goal may fall before it counts as behind. */
    private const val TOLERANCE = 0.05

    fun ofNumber(goal: Goal, current: BigDecimal?, today: LocalDate): Progress =
        progress(goal, numberFraction(goal.startValue!!, goal.targetValue!!, current ?: goal.startValue), today)

    /** Works in both directions: 0 to 1000 subscribers, or 77 down to 75 kg. */
    fun numberFraction(start: BigDecimal, target: BigDecimal, current: BigDecimal): Double =
        (current - start).divide(target - start, 6, RoundingMode.HALF_UP).toDouble().coerceIn(0.0, 1.0)

    fun ofSubgoals(goal: Goal, subgoals: List<Subgoal>, recurrences: List<Recurrence>, today: LocalDate): Progress {
        val planned = subgoals.count { it.recurrenceId == null } + recurrences.sumOf { plannedPeriods(it, goal) }
        if (planned == 0) return Progress(0.0, expected(goal, today), Pace.NOTHING_PLANNED)
        val done = subgoals.sumOf { it.doneCount.toDouble() / it.times }
        return progress(goal, (done / planned).coerceIn(0.0, 1.0), today)
    }

    /** Every repetition until the goal ends, including those still to come. */
    fun plannedPeriods(recurrence: Recurrence, goal: Goal): Int =
        recurrence.period.startsBetween(recurrence.startsOn, lastDay(recurrence, goal)).count()

    fun lastDay(recurrence: Recurrence, goal: Goal): LocalDate =
        recurrence.endsOn?.let { minOf(it, goal.endsOn) } ?: goal.endsOn

    fun expected(goal: Goal, today: LocalDate): Double {
        val total = ChronoUnit.DAYS.between(goal.startsOn, goal.endsOn) + 1
        val passed = ChronoUnit.DAYS.between(goal.startsOn, today)
        return (passed.toDouble() / total).coerceIn(0.0, 1.0)
    }

    private fun progress(goal: Goal, fraction: Double, today: LocalDate): Progress {
        val expected = expected(goal, today)
        val pace = when {
            fraction >= 1.0 -> Pace.AT_TARGET
            today > goal.endsOn -> Pace.OVERDUE
            today < goal.startsOn && fraction == 0.0 -> Pace.NOT_STARTED
            fraction + TOLERANCE < expected -> Pace.BEHIND
            else -> Pace.ON_TRACK
        }
        return Progress(fraction, expected, pace)
    }
}
