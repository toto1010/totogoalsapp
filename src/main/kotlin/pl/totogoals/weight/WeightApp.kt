package pl.totogoals.weight

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import pl.totogoals.data.GoalRepository
import pl.totogoals.domain.Goal
import pl.totogoals.domain.InputError
import pl.totogoals.domain.ValueSource
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.LocalDate

/** Average weight over the last finished 14-day block. */
data class BlockAverage(val lastDay: LocalDate, val value: BigDecimal)

/** Reads the weight app; never writes to it. */
@Component
class WeightAppClient(
    @Value("\${goals.weight-app.url}") url: String,
    private val json: JsonMapper,
) {
    private val baseUrl = url.trim().trimEnd('/')
    private val http = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(3))
        .build()

    val configured: Boolean get() = baseUrl.isNotEmpty()

    fun lastFinishedBlock(): BlockAverage {
        if (!configured) throw InputError("The weight app address is not set. Add WEIGHT_APP_URL and restart.")
        return try {
            val request = HttpRequest.newBuilder(URI.create("$baseUrl/api/dashboard"))
                .timeout(Duration.ofSeconds(5)).build()
            val response = http.send(request, HttpResponse.BodyHandlers.ofString())
            check(response.statusCode() == 200) { "HTTP ${response.statusCode()}" }
            val block = json.readTree(response.body()).path("previousBlock")
            check(block.path("average").isNumber) { "no average in previousBlock" }
            BlockAverage(
                lastDay = LocalDate.parse(block.path("end").asString()),
                value = block.path("average").decimalValue().setScale(2, RoundingMode.HALF_UP),
            )
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
            log.warn("Reading the weight app failed: {}", e.toString())
            throw InputError("The weight app did not answer. Check that it is running, then try again.")
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(WeightAppClient::class.java)
    }
}

@Component
class WeightSync(private val client: WeightAppClient, private val goals: GoalRepository) {

    @EventListener(ApplicationReadyEvent::class)
    @Scheduled(cron = "\${goals.weight-app.cron}", zone = "\${goals.timezone}")
    fun syncAll() {
        val weightGoals = goals.activeGoals().filter { it.source == ValueSource.WEIGHT_APP }
        if (weightGoals.isEmpty() || !client.configured) return
        val block = try {
            client.lastFinishedBlock()
        } catch (_: InputError) {
            return // already logged; the last saved value stays
        }
        weightGoals.forEach { save(it, block) }
    }

    fun sync(goal: Goal) = save(goal, client.lastFinishedBlock())

    /** A block ending after the goal does is ignored, so the final value is the last full block of the year. */
    fun save(goal: Goal, block: BlockAverage) {
        if (block.lastDay <= goal.endsOn) goals.saveMeasurement(goal.id, block.lastDay, block.value)
    }
}
