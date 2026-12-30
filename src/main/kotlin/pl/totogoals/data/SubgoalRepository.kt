package pl.totogoals.data

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import pl.totogoals.domain.*
import java.sql.ResultSet
import java.time.LocalDate

@Repository
class SubgoalRepository(private val jdbc: JdbcClient) {

    fun subgoal(id: Long): Subgoal =
        jdbc.sql("select * from subgoal where id = :id").param("id", id)
            .query { rs, _ -> subgoal(rs) }.optional().orElseThrow { NotFound("Subgoal") }

    fun subgoalsOf(goalId: Long): List<Subgoal> =
        jdbc.sql("select * from subgoal where goal_id = :goal order by period_start desc, id").param("goal", goalId)
            .query { rs, _ -> subgoal(rs) }.list()

    /** Subgoals of active goals for one exact day, week or month. */
    fun inPeriod(period: Period, start: LocalDate): List<Subgoal> =
        jdbc.sql(
            """
            select s.* from subgoal s join goal g on g.id = s.goal_id
            where g.status = 'ACTIVE' and s.period = :period and s.period_start = :start
            order by s.goal_id, s.id
            """,
        ).param("period", period.name).param("start", start).query { rs, _ -> subgoal(rs) }.list()

    /** Unfinished single subgoals that started before today; some may still be running. */
    fun unfinishedSingles(today: LocalDate): List<Subgoal> =
        jdbc.sql(
            """
            select s.* from subgoal s join goal g on g.id = s.goal_id
            where g.status = 'ACTIVE' and s.recurrence_id is null
              and s.done_count < s.times and s.period_start < :today
            order by s.period_start, s.id
            """,
        ).param("today", today).query { rs, _ -> subgoal(rs) }.list()

    fun add(goalId: Long, title: String, period: Period, start: LocalDate, times: Int) {
        jdbc.sql(
            "insert into subgoal (goal_id, title, period, period_start, times) " +
                "values (:goal, :title, :period, :start, :times)",
        ).param("goal", goalId).param("title", title).param("period", period.name)
            .param("start", start).param("times", times).update()
    }

    fun setDoneCount(id: Long, count: Int) {
        jdbc.sql("update subgoal set done_count = :count where id = :id").param("count", count).param("id", id).update()
    }

    fun move(id: Long, to: LocalDate) {
        jdbc.sql(
            "update subgoal set moved_from = coalesce(moved_from, period_start), period_start = :to where id = :id",
        ).param("to", to).param("id", id).update()
    }

    fun delete(id: Long) {
        jdbc.sql("delete from subgoal where id = :id").param("id", id).update()
    }

    // Repeating subgoals

    fun recurrence(id: Long): Recurrence =
        jdbc.sql("select * from recurrence where id = :id").param("id", id)
            .query { rs, _ -> recurrence(rs) }.optional().orElseThrow { NotFound("Repeating subgoal") }

    fun recurrencesOf(goalId: Long): List<Recurrence> =
        jdbc.sql("select * from recurrence where goal_id = :goal order by id").param("goal", goalId)
            .query { rs, _ -> recurrence(rs) }.list()

    fun addRecurrence(goalId: Long, title: String, period: Period, times: Int, startsOn: LocalDate) {
        jdbc.sql(
            "insert into recurrence (goal_id, title, period, times, starts_on) " +
                "values (:goal, :title, :period, :times, :startsOn)",
        ).param("goal", goalId).param("title", title).param("period", period.name)
            .param("times", times).param("startsOn", startsOn).update()
    }

    fun endRecurrence(id: Long, on: LocalDate) {
        jdbc.sql("update recurrence set ends_on = :on where id = :id").param("on", on).param("id", id).update()
    }

    fun deleteRecurrence(id: Long) {
        jdbc.sql("delete from recurrence where id = :id").param("id", id).update()
    }

    fun lastOccurrence(recurrenceId: Long): LocalDate? =
        jdbc.sql("select period_start from subgoal where recurrence_id = :id order by period_start desc limit 1")
            .param("id", recurrenceId).query { rs, _ -> rs.date("period_start") }.optional().orElse(null)

    fun addOccurrence(recurrence: Recurrence, start: LocalDate) {
        jdbc.sql(
            """
            insert into subgoal (goal_id, recurrence_id, title, period, period_start, times)
            values (:goal, :recurrence, :title, :period, :start, :times)
            on conflict (recurrence_id, period_start) do nothing
            """,
        ).param("goal", recurrence.goalId).param("recurrence", recurrence.id).param("title", recurrence.title)
            .param("period", recurrence.period.name).param("start", start).param("times", recurrence.times).update()
    }

    private fun subgoal(rs: ResultSet) = Subgoal(
        id = rs.getLong("id"),
        goalId = rs.getLong("goal_id"),
        recurrenceId = rs.getLong("recurrence_id").takeUnless { rs.wasNull() },
        title = rs.getString("title"),
        period = Period.valueOf(rs.getString("period")),
        periodStart = rs.date("period_start"),
        movedFrom = rs.dateOrNull("moved_from"),
        times = rs.getInt("times"),
        doneCount = rs.getInt("done_count"),
    )

    private fun recurrence(rs: ResultSet) = Recurrence(
        id = rs.getLong("id"),
        goalId = rs.getLong("goal_id"),
        title = rs.getString("title"),
        period = Period.valueOf(rs.getString("period")),
        times = rs.getInt("times"),
        startsOn = rs.date("starts_on"),
        endsOn = rs.dateOrNull("ends_on"),
    )
}
