package pl.totogoals.domain

import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Something the user typed that cannot be accepted. The message is shown to them. */
class InputError(message: String) : RuntimeException(message)

class NotFound(what: String) : RuntimeException("$what not found")

enum class ProgressType { NUMBER, SUBGOALS, PERCENT }

enum class ValueSource { MANUAL, WEIGHT_APP }

enum class GoalStatus { ACTIVE, DONE, DROPPED }

enum class CommentScope { DAY, WEEK }

enum class Period {
    DAY, WEEK, MONTH;

    fun startOf(date: LocalDate): LocalDate = when (this) {
        DAY -> date
        WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        MONTH -> date.withDayOfMonth(1)
    }

    fun next(start: LocalDate): LocalDate = when (this) {
        DAY -> start.plusDays(1)
        WEEK -> start.plusWeeks(1)
        MONTH -> start.plusMonths(1)
    }

    fun endOf(start: LocalDate): LocalDate = next(start).minusDays(1)

    /** Starts of every period touching the range, both ends included. */
    fun startsBetween(from: LocalDate, to: LocalDate): Sequence<LocalDate> =
        generateSequence(startOf(from)) { next(it) }.takeWhile { it <= to }
}

data class Category(val id: Long, val name: String, val color: String) {
    companion object {
        val COLORS = listOf("teal", "indigo", "orange", "rose", "violet", "slate")
    }
}

data class Goal(
    val id: Long,
    val title: String,
    val description: String,
    val category: Category,
    val year: Int,
    val startsOn: LocalDate,
    val dueDate: LocalDate?,
    val progressType: ProgressType,
    val unit: String,
    val startValue: BigDecimal?,
    val targetValue: BigDecimal?,
    val source: ValueSource,
    val status: GoalStatus,
) {
    val endsOn: LocalDate get() = dueDate ?: LocalDate.of(year, 12, 31)
    val active: Boolean get() = status == GoalStatus.ACTIVE
    val acceptsValue: Boolean get() = progressType != ProgressType.SUBGOALS && source == ValueSource.MANUAL
}

data class Measurement(val id: Long, val goalId: Long, val measuredOn: LocalDate, val value: BigDecimal)

data class Comment(val id: Long, val goalId: Long, val entryDate: LocalDate, val scope: CommentScope, val body: String)

data class Recurrence(
    val id: Long,
    val goalId: Long,
    val title: String,
    val period: Period,
    val times: Int,
    val startsOn: LocalDate,
    val endsOn: LocalDate?,
)

data class Subgoal(
    val id: Long,
    val goalId: Long,
    val recurrenceId: Long?,
    val title: String,
    val period: Period,
    val periodStart: LocalDate,
    val movedFrom: LocalDate?,
    val times: Int,
    val doneCount: Int,
) {
    val complete: Boolean get() = doneCount >= times
    val periodEnd: LocalDate get() = period.endOf(periodStart)
    fun missed(today: LocalDate): Boolean = !complete && periodEnd < today
}
