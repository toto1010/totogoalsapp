package pl.totogoals.data

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import pl.totogoals.domain.*
import java.math.BigDecimal
import java.sql.ResultSet
import java.time.LocalDate

@Repository
class GoalRepository(private val jdbc: JdbcClient) {

    // Categories

    fun categories(): List<Category> =
        jdbc.sql("select * from category order by id").query { rs, _ -> category(rs, "id") }.list()

    fun addCategory(name: String, color: String) {
        jdbc.sql("insert into category (name, color) values (:name, :color)")
            .param("name", name).param("color", color).update()
    }

    fun updateCategory(id: Long, name: String, color: String) {
        jdbc.sql("update category set name = :name, color = :color where id = :id")
            .param("name", name).param("color", color).param("id", id).update()
    }

    fun deleteCategory(id: Long) {
        jdbc.sql("delete from category where id = :id").param("id", id).update()
    }

    fun categoryInUse(id: Long): Boolean =
        jdbc.sql("select exists(select 1 from goal where category_id = :id)").param("id", id)
            .query(Boolean::class.javaObjectType).single()

    // Goals

    fun goal(id: Long): Goal =
        jdbc.sql("$SELECT_GOAL where g.id = :id").param("id", id)
            .query { rs, _ -> goal(rs) }.optional().orElseThrow { NotFound("Goal") }

    fun goalsOf(year: Int): List<Goal> =
        jdbc.sql("$SELECT_GOAL where g.year = :year order by c.id, g.id").param("year", year)
            .query { rs, _ -> goal(rs) }.list()

    fun activeGoals(): List<Goal> =
        jdbc.sql("$SELECT_GOAL where g.status = 'ACTIVE' order by g.year, c.id, g.id")
            .query { rs, _ -> goal(rs) }.list()

    fun years(): List<Int> =
        jdbc.sql("select distinct year from goal order by year").query { rs, _ -> rs.getInt("year") }.list()

    fun insert(goal: Goal): Long =
        bind(
            jdbc.sql(
                """
                insert into goal (title, description, category_id, year, starts_on, due_date, progress_type,
                                  unit, start_value, target_value, source)
                values (:title, :description, :category, :year, :startsOn, :dueDate, :type,
                        :unit, :startValue, :targetValue, :source)
                returning id
                """,
            ),
            goal,
        ).query(Long::class.javaObjectType).single()

    fun update(goal: Goal) {
        bind(
            jdbc.sql(
                """
                update goal set title = :title, description = :description, category_id = :category, year = :year,
                    starts_on = :startsOn, due_date = :dueDate, progress_type = :type, unit = :unit,
                    start_value = :startValue, target_value = :targetValue, source = :source
                where id = :id
                """,
            ),
            goal,
        ).param("id", goal.id).update()
    }

    fun setStatus(id: Long, status: GoalStatus) {
        jdbc.sql("update goal set status = :status where id = :id")
            .param("status", status.name).param("id", id).update()
    }

    fun deleteGoal(id: Long) {
        jdbc.sql("delete from goal where id = :id").param("id", id).update()
    }

    private fun bind(statement: JdbcClient.StatementSpec, goal: Goal) = statement
        .param("title", goal.title)
        .param("description", goal.description)
        .param("category", goal.category.id)
        .param("year", goal.year)
        .param("startsOn", goal.startsOn)
        .param("dueDate", goal.dueDate)
        .param("type", goal.progressType.name)
        .param("unit", goal.unit)
        .param("startValue", goal.startValue)
        .param("targetValue", goal.targetValue)
        .param("source", goal.source.name)

    // Measurements and comments

    fun saveMeasurement(goalId: Long, date: LocalDate, value: BigDecimal) {
        jdbc.sql(
            """
            insert into measurement (goal_id, measured_on, value) values (:goal, :date, :value)
            on conflict (goal_id, measured_on) do update set value = excluded.value
            """,
        ).param("goal", goalId).param("date", date).param("value", value).update()
    }

    /** Newest first. */
    fun measurements(goalId: Long): List<Measurement> =
        jdbc.sql("select * from measurement where goal_id = :goal order by measured_on desc").param("goal", goalId)
            .query { rs, _ ->
                Measurement(rs.getLong("id"), rs.getLong("goal_id"), rs.date("measured_on"), rs.getBigDecimal("value"))
            }.list()

    fun deleteMeasurement(id: Long) {
        jdbc.sql("delete from measurement where id = :id").param("id", id).update()
    }

    fun addComment(goalId: Long, date: LocalDate, scope: CommentScope, body: String) {
        jdbc.sql("insert into comment (goal_id, entry_date, scope, body) values (:goal, :date, :scope, :body)")
            .param("goal", goalId).param("date", date).param("scope", scope.name).param("body", body).update()
    }

    fun comments(goalId: Long): List<Comment> =
        jdbc.sql("select * from comment where goal_id = :goal order by entry_date desc, id desc").param("goal", goalId)
            .query { rs, _ ->
                Comment(
                    rs.getLong("id"), rs.getLong("goal_id"), rs.date("entry_date"),
                    CommentScope.valueOf(rs.getString("scope")), rs.getString("body"),
                )
            }.list()

    fun deleteComment(id: Long) {
        jdbc.sql("delete from comment where id = :id").param("id", id).update()
    }

    private fun goal(rs: ResultSet) = Goal(
        id = rs.getLong("id"),
        title = rs.getString("title"),
        description = rs.getString("description"),
        category = category(rs, "category_id"),
        year = rs.getInt("year"),
        startsOn = rs.date("starts_on"),
        dueDate = rs.dateOrNull("due_date"),
        progressType = ProgressType.valueOf(rs.getString("progress_type")),
        unit = rs.getString("unit"),
        startValue = rs.getBigDecimal("start_value"),
        targetValue = rs.getBigDecimal("target_value"),
        source = ValueSource.valueOf(rs.getString("source")),
        status = GoalStatus.valueOf(rs.getString("status")),
    )

    private fun category(rs: ResultSet, idColumn: String) =
        Category(rs.getLong(idColumn), rs.getString("name"), rs.getString("color"))

    private companion object {
        const val SELECT_GOAL = "select g.*, c.name, c.color from goal g join category c on c.id = g.category_id"
    }
}

internal fun ResultSet.date(column: String): LocalDate = getObject(column, LocalDate::class.java)

internal fun ResultSet.dateOrNull(column: String): LocalDate? = getObject(column, LocalDate::class.java)
