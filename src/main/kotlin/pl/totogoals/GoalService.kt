package pl.totogoals

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import pl.totogoals.data.GoalRepository
import pl.totogoals.data.SubgoalRepository
import pl.totogoals.domain.*
import pl.totogoals.weight.WeightAppClient
import pl.totogoals.weight.WeightSync
import java.math.BigDecimal
import java.time.Clock
import java.time.LocalDate

/** What the goal form submits. Mutable because Spring fills it in field by field. */
class GoalForm {
    var title: String = ""
    var description: String = ""
    var categoryId: Long? = null
    var year: Int? = null
    var startsOn: LocalDate? = null
    var dueDate: LocalDate? = null
    var progressType: ProgressType = ProgressType.NUMBER
    var unit: String = ""
    var startValue: BigDecimal? = null
    var targetValue: BigDecimal? = null
    var source: ValueSource = ValueSource.MANUAL
}

@Service
class GoalService(
    private val goals: GoalRepository,
    private val weightApp: WeightAppClient,
    private val weightSync: WeightSync,
    private val clock: Clock,
) {
    fun create(form: GoalForm): Long {
        val readsWeight = form.source == ValueSource.WEIGHT_APP && form.progressType == ProgressType.NUMBER
        val block = if (readsWeight && form.startValue == null) weightApp.lastFinishedBlock() else null
        if (block != null) form.startValue = block.value
        val goal = toGoal(0, form)
        val id = goals.insert(goal)
        if (block != null) weightSync.save(goal.copy(id = id), block)
        return id
    }

    fun update(id: Long, form: GoalForm) {
        goals.goal(id)
        goals.update(toGoal(id, form))
    }

    fun formOf(goal: Goal) = GoalForm().apply {
        title = goal.title
        description = goal.description
        categoryId = goal.category.id
        year = goal.year
        startsOn = goal.startsOn
        dueDate = goal.dueDate
        progressType = goal.progressType
        unit = goal.unit
        startValue = goal.startValue
        targetValue = goal.targetValue
        source = goal.source
    }

    @Transactional
    fun checkIn(goalId: Long, date: LocalDate?, scope: CommentScope, body: String, value: BigDecimal?) {
        val goal = goals.goal(goalId)
        val day = date ?: clock.today()
        if (day > clock.today()) throw InputError("A check-in can't be in the future.")
        if (body.isBlank() && value == null) throw InputError("Write a comment or enter a new value.")
        if (value != null) {
            if (!goal.acceptsValue) throw InputError("This goal's progress is worked out automatically.")
            requireSize(value)
            goals.saveMeasurement(goalId, day, value)
        }
        if (body.isNotBlank()) goals.addComment(goalId, day, scope, body.trim())
    }

    fun saveCategory(id: Long?, name: String, color: String) {
        val clean = name.trim()
        if (clean.isEmpty()) throw InputError("Give the category a name.")
        if (color !in Category.COLORS) throw InputError("Pick one of the listed colors.")
        if (goals.categories().any { it.id != id && it.name.equals(clean, ignoreCase = true) }) {
            throw InputError("There is already a category called $clean.")
        }
        if (id == null) goals.addCategory(clean, color) else goals.updateCategory(id, clean, color)
    }

    fun deleteCategory(id: Long) {
        if (goals.categoryInUse(id)) throw InputError("Some goals use this category. Move them to another one first.")
        goals.deleteCategory(id)
    }

    private fun toGoal(id: Long, form: GoalForm): Goal {
        val title = form.title.trim()
        if (title.isEmpty()) throw InputError("Give the goal a name.")
        val category = goals.categories().find { it.id == form.categoryId } ?: throw InputError("Pick a category.")
        val year = form.year?.takeIf { it in 2000..2100 } ?: throw InputError("Enter a year between 2000 and 2100.")
        val today = clock.today()
        val startsOn = form.startsOn ?: if (year == today.year) today else LocalDate.of(year, 1, 1)
        val due = form.dueDate
        if (startsOn.year != year || (due != null && due.year != year)) {
            throw InputError("The start and due dates must be in $year.")
        }
        if (due != null && due < startsOn) throw InputError("The due date is before the start date.")

        val counted = form.progressType != ProgressType.SUBGOALS
        val percent = form.progressType == ProgressType.PERCENT
        val start = if (percent) BigDecimal.ZERO else form.startValue ?: BigDecimal.ZERO
        val target = if (percent) BigDecimal(100) else form.targetValue
        if (counted) {
            if (target == null) throw InputError("Enter the target number.")
            if (start.compareTo(target) == 0) throw InputError("The start and target numbers are the same.")
            requireSize(start)
            requireSize(target)
        }
        return Goal(
            id = id,
            title = title,
            description = form.description.trim(),
            category = category,
            year = year,
            startsOn = startsOn,
            dueDate = due,
            progressType = form.progressType,
            unit = if (percent) "%" else if (counted) form.unit.trim() else "",
            startValue = start.takeIf { counted },
            targetValue = target.takeIf { counted },
            source = if (form.progressType == ProgressType.NUMBER) form.source else ValueSource.MANUAL,
            status = GoalStatus.ACTIVE,
        )
    }

    private fun requireSize(value: BigDecimal) {
        if (value.abs() >= BigDecimal("1000000000000")) throw InputError("That number is too large.")
    }
}

@Service
class SubgoalService(
    private val goals: GoalRepository,
    private val subgoals: SubgoalRepository,
    private val clock: Clock,
) {
    @Transactional
    fun add(goalId: Long, title: String, period: Period, date: LocalDate?, times: Int, repeats: Boolean) {
        val goal = goals.goal(goalId)
        val clean = title.trim()
        if (clean.isEmpty()) throw InputError("Give the subgoal a name.")
        if (times !in 1..100) throw InputError("Times must be between 1 and 100.")
        val from = date ?: maxOf(clock.today(), goal.startsOn)
        if (from > goal.endsOn) throw InputError("That date is after the goal ends.")
        if (repeats) {
            // Filled in from here to today on the next page view, so keep the look-back sane.
            if (from < goal.startsOn.minusYears(1)) throw InputError("That date is too far before the goal starts.")
            subgoals.addRecurrence(goalId, clean, period, times, from)
        } else {
            subgoals.add(goalId, clean, period, period.startOf(from), times)
        }
    }

    /** Creates the entries of repeating subgoals up to today, also for days when the app was not opened. */
    @Transactional
    fun fillRepeating(goalList: List<Goal>) {
        val today = clock.today()
        for (goal in goalList.filter { it.active }) {
            for (recurrence in subgoals.recurrencesOf(goal.id)) {
                val until = minOf(today, ProgressCalculator.lastDay(recurrence, goal))
                val from = subgoals.lastOccurrence(recurrence.id)?.let(recurrence.period::next) ?: recurrence.startsOn
                if (from > until) continue
                recurrence.period.startsBetween(from, until).forEach { subgoals.addOccurrence(recurrence, it) }
            }
        }
    }

    @Transactional
    fun changeDone(id: Long, delta: Int) {
        val subgoal = subgoals.subgoal(id)
        subgoals.setDoneCount(id, (subgoal.doneCount.toLong() + delta).coerceIn(0, subgoal.times.toLong()).toInt())
    }

    /** Moves a missed single subgoal to the current day, week or month. */
    @Transactional
    fun moveToNow(id: Long) {
        val subgoal = subgoals.subgoal(id)
        if (subgoal.recurrenceId != null) throw InputError("Repeating subgoals can't be moved.")
        val now = subgoal.period.startOf(clock.today())
        if (now > subgoal.periodStart) subgoals.move(id, now)
    }

    @Transactional
    fun delete(id: Long) {
        if (subgoals.subgoal(id).recurrenceId != null) throw InputError("Stop the repeating subgoal instead.")
        subgoals.delete(id)
    }

    fun stopRepeating(id: Long) {
        subgoals.recurrence(id)
        subgoals.endRecurrence(id, clock.today())
    }
}
