package pl.totogoals.web

import org.springframework.stereotype.Component
import pl.totogoals.SubgoalService
import pl.totogoals.data.GoalRepository
import pl.totogoals.data.SubgoalRepository
import pl.totogoals.domain.*
import pl.totogoals.today
import java.math.BigDecimal
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val DAY_MONTH = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val WEEKDAY = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
private val MONTH_NAME = DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)

fun BigDecimal.pretty(): String = if (signum() == 0) "0" else stripTrailingZeros().toPlainString()

fun Period.describe(start: LocalDate): String = when (this) {
    Period.DAY -> start.format(DAY_MONTH)
    Period.WEEK -> "${start.format(DAY_MONTH)} – ${endOf(start).format(DAY_MONTH)}"
    Period.MONTH -> start.format(MONTH_NAME)
}

private fun percent(fraction: Double) = String.format(Locale.ROOT, "%.2f%%", fraction * 100)

/** Where a date falls on the January-to-December axis, 0..1. */
private fun yearFraction(date: LocalDate, year: Int): Double {
    val first = LocalDate.of(year, 1, 1)
    return (ChronoUnit.DAYS.between(first, date).toDouble() / first.lengthOfYear()).coerceIn(0.0, 1.0)
}

/** A goal with everything a page needs to show it. */
class GoalView(val goal: Goal, val progress: Progress, val latest: Measurement?, previous: Measurement?) {
    val percentDone = "${(progress.fraction * 100).toInt()}%"
    val paceClass = if (goal.active) progress.pace.name.lowercase().replace('_', '-') else "closed"
    val paceLabel = when (goal.status) {
        GoalStatus.ACTIVE -> progress.pace.label
        GoalStatus.DONE -> "Done"
        GoalStatus.DROPPED -> "Dropped"
    }

    private val unit = if (goal.unit.isEmpty() || goal.unit == "%") goal.unit else " ${goal.unit}"
    val current: String = when (goal.progressType) {
        ProgressType.SUBGOALS -> percentDone
        ProgressType.PERCENT -> (latest?.value ?: goal.startValue!!).pretty() + "%"
        ProgressType.NUMBER -> (latest?.value ?: goal.startValue!!).pretty()
    }
    val target: String = when (goal.progressType) {
        ProgressType.SUBGOALS -> "of planned subgoals"
        ProgressType.PERCENT -> "done"
        ProgressType.NUMBER -> "of ${goal.targetValue!!.pretty()}$unit".takeIf { goal.startValue!!.signum() == 0 }
            ?: "to reach ${goal.targetValue.pretty()}$unit"
    }

    /** Last change, so a goal that is behind but moving the right way can be told apart. */
    val trend: String? = if (latest != null && previous != null) {
        val change = latest.value - previous.value
        val sign = if (change.signum() > 0) "+" else "−"
        if (change.signum() == 0) "no change since ${previous.measuredOn.format(DAY_MONTH)}"
        else "$sign${change.abs().pretty()}$unit since ${previous.measuredOn.format(DAY_MONTH)}"
    } else {
        null
    }

    val dueText: String = "due ${goal.endsOn.format(DAY_MONTH)}"
    val updatedText: String? = latest?.let { "updated ${it.measuredOn.format(DAY_MONTH)}" }

    /** The track covers the goal's own time on the year axis; the fill shows progress inside it. */
    val trackStyle: String = yearFraction(goal.startsOn, goal.year).let { left ->
        "left:${percent(left)};width:${percent(yearFraction(goal.endsOn.plusDays(1), goal.year) - left)}"
    }
    val fillStyle: String = "width:${percent(progress.fraction)}"
    val expectedStyle: String = "left:${percent(progress.expected)}"
}

class SubgoalView(val subgoal: Subgoal, val goal: Goal, today: LocalDate) {
    val id = subgoal.id
    val title = subgoal.title
    val complete = subgoal.complete
    val counted = subgoal.times > 1
    val count = "${subgoal.doneCount} of ${subgoal.times}"
    val single = subgoal.recurrenceId == null
    val missed = subgoal.missed(today)
    val whenText = subgoal.period.describe(subgoal.periodStart)
    val movedText = subgoal.movedFrom?.let { "moved from ${subgoal.period.describe(it)}" }
    val periodWord = when (subgoal.period) {
        Period.DAY -> "today"
        Period.WEEK -> "this week"
        Period.MONTH -> "this month"
    }
}

class RecurrenceView(val recurrence: Recurrence, today: LocalDate) {
    val id = recurrence.id
    val title = recurrence.title
    val rhythm: String = (if (recurrence.times > 1) "${recurrence.times} times " else "") + when (recurrence.period) {
        Period.DAY -> if (recurrence.times > 1) "a day" else "every day"
        Period.WEEK -> if (recurrence.times > 1) "a week" else "every week"
        Period.MONTH -> if (recurrence.times > 1) "a month" else "every month"
    }
    val stopped = recurrence.endsOn != null
    val status: String? = when {
        recurrence.endsOn != null -> "stopped ${recurrence.endsOn.format(DAY_MONTH)}"
        recurrence.startsOn > today -> "starts ${recurrence.startsOn.format(DAY_MONTH)}"
        else -> null
    }
}

class PeriodSection(val title: String, val dates: String, val items: List<SubgoalView>)

class TodayView(val date: String, val sections: List<PeriodSection>, val missed: List<SubgoalView>, val goals: List<GoalView>)

class CategoryGroup(val category: Category, val goals: List<GoalView>)

class YearView(val year: Int, val groups: List<CategoryGroup>, val todayStyle: String?, val summary: String) {
    val previous = year - 1
    val next = year + 1
    val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
}

class CommentView(val comment: Comment) {
    val id = comment.id
    val body = comment.body
    val label = if (comment.scope == CommentScope.WEEK) {
        "Week ${Period.WEEK.describe(Period.WEEK.startOf(comment.entryDate))}"
    } else {
        null
    }
}

class JournalDay(val date: String, val measurement: Measurement?, val comments: List<CommentView>) {
    val value = measurement?.value?.pretty()
}

class GoalPage(
    val view: GoalView,
    val current: List<SubgoalView>,
    val upcoming: List<SubgoalView>,
    val past: List<SubgoalView>,
    val recurrences: List<RecurrenceView>,
    val journal: List<JournalDay>,
)

@Component
class ViewBuilder(
    private val goals: GoalRepository,
    private val subgoals: SubgoalRepository,
    private val subgoalService: SubgoalService,
    private val clock: Clock,
) {
    /** The current year, unless only next year has goals so far. */
    fun defaultYear(): Int {
        val now = clock.today().year
        val years = goals.years()
        return if (now !in years && now + 1 in years) now + 1 else now
    }

    fun today(): TodayView {
        val today = clock.today()
        val active = goals.activeGoals()
        subgoalService.fillRepeating(active)
        val byId = active.associateBy { it.id }
        fun views(list: List<Subgoal>) = list.mapNotNull { s -> byId[s.goalId]?.let { SubgoalView(s, it, today) } }
        val titles = mapOf(Period.DAY to "Today", Period.WEEK to "This week", Period.MONTH to "This month")
        return TodayView(
            date = today.format(WEEKDAY),
            sections = titles.map { (period, title) ->
                val start = period.startOf(today)
                PeriodSection(title, period.describe(start), views(subgoals.inPeriod(period, start)))
            },
            missed = views(subgoals.unfinishedSingles(today).filter { it.missed(today) }),
            goals = active.map(::view),
        )
    }

    fun year(year: Int): YearView {
        val today = clock.today()
        val all = goals.goalsOf(year)
        subgoalService.fillRepeating(all)
        val passed = yearFraction(today, year)
        return YearView(
            year = year,
            groups = all.map(::view).groupBy { it.goal.category }.map { (category, list) -> CategoryGroup(category, list) },
            todayStyle = if (today.year == year) "left:${percent(passed)}" else null,
            summary = when {
                today.year < year -> "Starts in ${ChronoUnit.DAYS.between(today, LocalDate.of(year, 1, 1))} days"
                today.year > year -> "This year is over"
                else -> "${(passed * 100).toInt()}% of the year has passed"
            },
        )
    }

    fun goal(id: Long): GoalPage {
        val today = clock.today()
        val goal = goals.goal(id)
        subgoalService.fillRepeating(listOf(goal))
        val items = subgoals.subgoalsOf(id).map { SubgoalView(it, goal, today) }
        val measurements = goals.measurements(id).associateBy { it.measuredOn }
        val comments = goals.comments(id).groupBy { it.entryDate }
        return GoalPage(
            view = view(goal),
            current = items.filter { it.subgoal.periodStart <= today && it.subgoal.periodEnd >= today },
            upcoming = items.filter { it.subgoal.periodStart > today }.reversed(),
            past = items.filter { it.subgoal.periodEnd < today },
            recurrences = subgoals.recurrencesOf(id).map { RecurrenceView(it, today) },
            journal = (measurements.keys + comments.keys).sortedDescending().map { date ->
                JournalDay(Period.DAY.describe(date) + " ${date.year}", measurements[date], comments[date].orEmpty().map(::CommentView))
            },
        )
    }

    private fun view(goal: Goal): GoalView {
        val today = clock.today()
        val values = goals.measurements(goal.id)
        val progress = if (goal.progressType == ProgressType.SUBGOALS) {
            ProgressCalculator.ofSubgoals(goal, subgoals.subgoalsOf(goal.id), subgoals.recurrencesOf(goal.id), today)
        } else {
            ProgressCalculator.ofNumber(goal, values.firstOrNull()?.value, today)
        }
        return GoalView(goal, progress, values.firstOrNull(), values.getOrNull(1))
    }
}
