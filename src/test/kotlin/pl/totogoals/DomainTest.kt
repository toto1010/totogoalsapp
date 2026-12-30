package pl.totogoals

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import pl.totogoals.domain.*
import java.time.LocalDate

class DomainTest {
    private val health = Category(1, "Health", "teal")

    private fun goal(
        type: ProgressType = ProgressType.NUMBER,
        start: String? = "0",
        target: String? = "1000",
        due: LocalDate? = null,
    ) = Goal(
        1, "Goal", "", health, 2027, LocalDate.of(2027, 1, 1), due, type, "",
        start?.toBigDecimal(), target?.toBigDecimal(), ValueSource.MANUAL, GoalStatus.ACTIVE,
    )

    private fun pace(goal: Goal, value: String?, today: String) =
        ProgressCalculator.ofNumber(goal, value?.toBigDecimal(), LocalDate.parse(today)).pace

    @Test
    fun `weeks start on Monday, also across new year`() {
        assertEquals(LocalDate.of(2026, 12, 28), Period.WEEK.startOf(LocalDate.of(2027, 1, 3)))
        assertEquals(LocalDate.of(2027, 1, 3), Period.WEEK.endOf(LocalDate.of(2026, 12, 28)))
        assertEquals(LocalDate.of(2028, 2, 29), Period.MONTH.endOf(LocalDate.of(2028, 2, 1)))
    }

    @Test
    fun `progress runs up or down towards the target and stays between 0 and 1`() {
        fun fraction(start: String, target: String, current: String) =
            ProgressCalculator.numberFraction(start.toBigDecimal(), target.toBigDecimal(), current.toBigDecimal())
        assertEquals(0.25, fraction("0", "1000", "250"))
        assertEquals(0.5, fraction("80", "75", "77.5"))
        assertEquals(0.0, fraction("80", "75", "82"))
        assertEquals(1.0, fraction("80", "75", "74"))
    }

    @Test
    fun `pace compares progress with time passed`() {
        assertEquals(Pace.NOT_STARTED, pace(goal(), null, "2026-12-30"))
        assertEquals(Pace.ON_TRACK, pace(goal(), null, "2027-01-05"))
        assertEquals(Pace.BEHIND, pace(goal(), "100", "2027-07-01"))
        assertEquals(Pace.ON_TRACK, pace(goal(), "480", "2027-07-01"))
        assertEquals(Pace.AT_TARGET, pace(goal(), "1000", "2027-07-01"))
        assertEquals(Pace.ON_TRACK, pace(goal(), "999", "2027-12-31"))
        assertEquals(Pace.OVERDUE, pace(goal(), "999", "2028-01-01"))
        assertEquals(Pace.OVERDUE, pace(goal(due = LocalDate.of(2027, 6, 30)), "999", "2027-07-01"))
    }

    @Test
    fun `repeating subgoals count every repetition until the goal ends`() {
        val goal = goal(ProgressType.SUBGOALS, null, null, LocalDate.of(2027, 3, 31))
        val monthly = Recurrence(7, 1, "Review", Period.MONTH, 2, LocalDate.of(2027, 1, 1), null)
        fun subgoal(id: Long, recurrence: Long?, times: Int, done: Int) =
            Subgoal(id, 1, recurrence, "x", Period.MONTH, LocalDate.of(2027, 1, 1), null, times, done)

        // 3 months + 1 single one planned; half of January's repetition and the single one are done.
        val progress = ProgressCalculator.ofSubgoals(
            goal, listOf(subgoal(1, 7, 2, 1), subgoal(2, null, 1, 1)), listOf(monthly), LocalDate.of(2027, 1, 10),
        )
        assertEquals(1.5 / 4, progress.fraction)

        val stopped = monthly.copy(endsOn = LocalDate.of(2027, 2, 10))
        assertEquals(2, ProgressCalculator.plannedPeriods(stopped, goal))
        assertEquals(
            Pace.NOTHING_PLANNED,
            ProgressCalculator.ofSubgoals(goal, emptyList(), emptyList(), LocalDate.of(2027, 2, 1)).pace,
        )
    }
}
