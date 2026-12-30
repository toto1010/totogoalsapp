package pl.totogoals

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.testcontainers.postgresql.PostgreSQLContainer
import pl.totogoals.data.GoalRepository
import pl.totogoals.data.SubgoalRepository
import pl.totogoals.weight.WeightSync
import java.io.File
import java.net.InetSocketAddress
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** A clock the tests can set, so weeks and year ends can be checked. */
class TestClock : Clock() {
    var date: LocalDate = LocalDate.of(2027, 1, 1)
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId) = this
    override fun instant(): Instant = date.atTime(12, 0).toInstant(ZoneOffset.UTC)
}

@SpringBootTest
@AutoConfigureMockMvc
class AppTest {
    @TestConfiguration(proxyBeanMethods = false)
    class Setup {
        @Bean
        @ServiceConnection
        fun postgres() = PostgreSQLContainer("postgres:16-alpine")

        @Bean
        @Primary
        fun testClock() = TestClock()
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var clock: TestClock
    @Autowired lateinit var jdbc: JdbcClient
    @Autowired lateinit var goals: GoalRepository
    @Autowired lateinit var subgoals: SubgoalRepository
    @Autowired lateinit var weightSync: WeightSync

    @BeforeEach
    fun reset() {
        jdbc.sql("delete from goal").update()
        clock.date = LocalDate.of(2027, 1, 1)
        weightAnswer = block("2026-12-26", "80.123")
    }

    private fun page(path: String): String {
        val response = mvc.perform(get(path)).andReturn().response
        assertEquals(200, response.status, path)
        return response.contentAsString
    }

    /** Posts a form and returns the address it redirects to. */
    private fun submit(path: String, vararg fields: Pair<String, String>): String {
        val request = post(path)
        fields.forEach { (name, value) -> request.param(name, value) }
        val response = mvc.perform(request).andReturn().response
        assertEquals(302, response.status, "$path: ${response.contentAsString}")
        return response.redirectedUrl!!
    }

    private fun errorOf(path: String, vararg fields: Pair<String, String>): String? {
        val request = post(path)
        fields.forEach { (name, value) -> request.param(name, value) }
        return mvc.perform(request).andReturn().flashMap["error"] as String?
    }

    private fun addGoal(vararg fields: Pair<String, String>): Long {
        val defaults = mapOf(
            "title" to "YouTube subscribers", "categoryId" to goals.categories().first().id.toString(),
            "year" to "2027", "progressType" to "NUMBER", "targetValue" to "1000", "startValue" to "",
            "startsOn" to "", "dueDate" to "", "description" to "", "unit" to "subs", "source" to "MANUAL",
        )
        return submit("/goals", *(defaults + fields).toList().toTypedArray()).substringAfterLast('/').toLong()
    }

    private fun addWeightGoal() = addGoal(
        "title" to "Average weight", "source" to "WEIGHT_APP", "targetValue" to "75", "unit" to "kg",
    )

    @Test
    fun `a goal can be added, checked in and commented on`() {
        val id = addGoal()
        clock.date = LocalDate.of(2027, 7, 1)
        submit("/goals/$id/check-ins", "body" to "Slow <b>week</b>", "scope" to "WEEK", "value" to "120", "date" to "2027-06-30")
        submit("/goals/$id/check-ins", "body" to "", "value" to "130", "date" to "2027-07-01")
        submit("/goals/$id/check-ins", "body" to "", "value" to "135", "date" to "2027-07-01")

        assertEquals(listOf("135.00", "120.00"), goals.measurements(id).map { it.value.toString() })
        val html = page("/goals/$id")
        assertTrue(html.contains("Slow &lt;b&gt;week&lt;/b&gt;"))
        assertTrue(html.contains("Week of 28 Jun – 4 Jul"))
        assertTrue(html.contains("+15 subs since 30 Jun"))
        assertTrue(html.contains("Behind"))
    }

    @Test
    fun `check-ins without content, in the future or with a wrong number are refused`() {
        val id = addGoal()
        assertEquals("Write a comment or enter a new value.", errorOf("/goals/$id/check-ins", "body" to " "))
        assertEquals("A check-in can't be in the future.", errorOf("/goals/$id/check-ins", "body" to "x", "date" to "2027-01-02"))
        assertNotNull(errorOf("/goals/$id/check-ins", "value" to "abc"))
        assertTrue(goals.measurements(id).isEmpty() && goals.comments(id).isEmpty())
    }

    @Test
    fun `a wrong goal form is shown again with what was typed`() {
        val response = mvc.perform(
            post("/goals").param("title", "Marathon").param("year", "2027").param("progressType", "NUMBER")
                .param("categoryId", goals.categories().first().id.toString()),
        ).andReturn().response
        assertEquals(422, response.status)
        assertTrue(response.contentAsString.contains("Enter the target number."))
        assertTrue(response.contentAsString.contains("Marathon"))
    }

    @Test
    fun `repeating subgoals appear each week, also for weeks when the app was not opened`() {
        val id = addGoal("progressType" to "SUBGOALS")
        submit("/goals/$id/subgoals", "title" to "Publish a video", "period" to "WEEK", "times" to "2", "repeats" to "true", "date" to "2027-01-04")
        page("/")
        assertTrue(subgoals.subgoalsOf(id).isEmpty(), "does not start early")

        clock.date = LocalDate.of(2027, 1, 20)
        assertTrue(page("/").contains("0 of 2"))
        page("/")
        val weeks = subgoals.subgoalsOf(id)
        assertEquals(listOf("2027-01-18", "2027-01-11", "2027-01-04"), weeks.map { it.periodStart.toString() })

        repeat(3) { submit("/subgoals/${weeks[0].id}/done", "delta" to "1") }
        assertEquals(2, subgoals.subgoal(weeks[0].id).doneCount)

        submit("/recurrences/${weeks[0].recurrenceId}/stop")
        clock.date = LocalDate.of(2027, 2, 10)
        page("/")
        assertEquals(3, subgoals.subgoalsOf(id).size)
    }

    @Test
    fun `a missed subgoal can be moved to the current week`() {
        val id = addGoal()
        submit("/goals/$id/subgoals", "title" to "Record intro", "period" to "WEEK", "date" to "2027-01-05")
        clock.date = LocalDate.of(2027, 1, 13)
        assertTrue(page("/").contains("Move to this week"))

        val subgoal = subgoals.subgoalsOf(id).single()
        submit("/subgoals/${subgoal.id}/move")
        val moved = subgoals.subgoal(subgoal.id)
        assertEquals(LocalDate.of(2027, 1, 11), moved.periodStart)
        assertEquals(LocalDate.of(2027, 1, 4), moved.movedFrom)
        assertFalse(page("/").contains("Move to this week"))
    }

    @Test
    fun `the weight goal starts from and follows the last finished block, until the year ends`() {
        val id = addWeightGoal()
        assertEquals("80.12", goals.goal(id).startValue.toString())

        clock.date = LocalDate.of(2027, 12, 26)
        weightAnswer = block("2027-12-25", "74.96")
        weightSync.syncAll()
        clock.date = LocalDate.of(2028, 1, 10)
        weightAnswer = block("2028-01-08", "77.5")
        weightSync.syncAll()

        val latest = goals.measurements(id).first()
        assertEquals("2027-12-25" to "74.96", latest.measuredOn.toString() to latest.value.toString())
        assertEquals("This goal's progress is worked out automatically.", errorOf("/goals/$id/check-ins", "value" to "70"))
    }

    @Test
    fun `when the weight app is down the last value stays`() {
        val id = addWeightGoal()
        weightAnswer = null
        weightSync.syncAll()
        assertEquals("The weight app did not answer. Check that it is running, then try again.", errorOf("/goals/$id/read-weight"))
        assertEquals("80.12", goals.measurements(id).single().value.toString())
        weightAnswer = """{"previousBlock":{"average":null}}"""
        weightSync.syncAll()
        assertEquals(1, goals.measurements(id).size)
    }

    @Test
    fun `categories can be added but not deleted while in use`() {
        jdbc.sql("delete from category where name = 'Finance'").update()
        submit("/categories", "name" to "Finance", "color" to "violet")
        assertEquals("There is already a category called finance.", errorOf("/categories", "name" to "finance", "color" to "rose"))
        val finance = goals.categories().single { it.name == "Finance" }
        val goal = addGoal("categoryId" to finance.id.toString())
        assertNotNull(errorOf("/categories/${finance.id}/delete"))
        submit("/goals/$goal/delete")
        submit("/categories/${finance.id}/delete")
        assertTrue(goals.categories().none { it.name == "Finance" })
    }

    @Test
    fun `changes sent from another website are refused and redirects stay inside the app`() {
        val id = addGoal()
        fun status(origin: String) = mvc.perform(
            post("/goals/$id/status").param("status", "DONE").header("Host", "raspberrypi.local:8090").header("Origin", origin),
        ).andReturn().response.status
        assertEquals(403, status("http://evil.example"))
        assertEquals(302, status("http://raspberrypi.local:8090"))
        assertEquals("/", submit("/goals/$id/check-ins", "body" to "x", "back" to "//evil.example"))
    }

    @Test
    fun `missing goals show a page, and the scripts and styles are served`() {
        assertEquals(404, mvc.perform(get("/goals/999999")).andReturn().response.status)
        assertEquals(404, mvc.perform(get("/goals/abc")).andReturn().response.status)
        val html = page("/")
        Regex("(?:src|href)=\"(/(?:webjars/[^\"]+|app.css|icon.svg))\"").findAll(html).map { it.groupValues[1] }.toList()
            .also { assertEquals(3, it.size) }
            .forEach { assertEquals(200, mvc.perform(get(it)).andReturn().response.status, it) }
    }

    /** Also writes every page to build/pages, to look at the design without starting the app. */
    @Test
    fun `every page renders with realistic data`() {
        clock.date = LocalDate.of(2026, 12, 30)
        save("today-empty", "/")
        save("year-empty", "/year/2027")
        val youtube = addGoal("description" to "Teach what I learn at work.", "categoryId" to category("Growth"))
        val weight = addWeightGoal()
        addGoal("title" to "Read 12 books", "categoryId" to category("Growth"), "progressType" to "PERCENT", "dueDate" to "2027-09-30")
        val race = addGoal("title" to "Finish a half marathon", "categoryId" to category("Challenge"), "progressType" to "SUBGOALS", "dueDate" to "2027-06-13", "startsOn" to "2027-02-01")
        submit("/goals/$youtube/subgoals", "title" to "Publish a video", "period" to "WEEK", "repeats" to "true", "date" to "2027-01-04")
        submit("/goals/$youtube/subgoals", "title" to "Answer comments", "period" to "DAY", "repeats" to "true", "date" to "2027-05-10")
        submit("/goals/$race/subgoals", "title" to "Training run", "period" to "WEEK", "times" to "3", "repeats" to "true", "date" to "2027-02-01")
        submit("/goals/$race/subgoals", "title" to "Sign up for the race", "period" to "MONTH", "date" to "2027-05-01")
        submit("/goals/$race/subgoals", "title" to "Buy running shoes", "period" to "WEEK", "date" to "2027-05-03")

        clock.date = LocalDate.of(2027, 4, 28)
        submit("/goals/$youtube/check-ins", "body" to "First video over 1000 views.", "value" to "240")
        weightAnswer = block("2027-05-15", "78.4")
        clock.date = LocalDate.of(2027, 5, 19)
        weightSync.syncAll()
        submit("/goals/$youtube/check-ins", "body" to "Shorter intros keep people watching.\nTry this again next week.", "scope" to "WEEK", "value" to "310")
        page("/")
        subgoals.subgoalsOf(race).filter { it.times == 3 && it.periodStart < LocalDate.of(2027, 5, 1) }
            .forEach { s -> repeat(3) { submit("/subgoals/${s.id}/done", "delta" to "1") } }
        subgoals.subgoalsOf(youtube).first { it.title == "Answer comments" }.let { submit("/subgoals/${it.id}/done", "delta" to "1") }

        save("today", "/")
        save("year", "/year/2027")
        save("goal", "/goals/$youtube")
        save("goal-weight", "/goals/$weight")
        save("goal-subgoals", "/goals/$race")
        save("goal-edit", "/goals/$weight/edit")
        save("goal-new", "/goals/new?year=2027")
        save("categories", "/categories")
        save("year-other", "/year/2028")
    }

    private fun category(name: String) = goals.categories().single { it.name == name }.id.toString()

    private fun save(name: String, path: String) {
        val html = page(path)
        assertTrue(html.contains("</html>"), path)
        File("build/pages").apply { mkdirs() }.resolve("$name.html").writeText(html)
    }

    companion object {
        @Volatile private var weightAnswer: String? = null

        private fun block(end: String, average: String) =
            """{"previousBlock":{"start":"2026-01-01","end":"$end","average":$average,"daysWithData":14}}"""

        private val weightApp = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/api/dashboard") { exchange ->
                val body = weightAnswer?.toByteArray()
                exchange.sendResponseHeaders(if (body == null) 503 else 200, body?.size?.toLong() ?: -1)
                body?.let(exchange.responseBody::write)
                exchange.close()
            }
            start()
        }

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("goals.weight-app.url") { "http://127.0.0.1:${weightApp.address.port}/" }
        }
    }
}
