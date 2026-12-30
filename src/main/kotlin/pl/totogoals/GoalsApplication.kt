package pl.totogoals

import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

@SpringBootApplication
class GoalsApplication

@Configuration
@EnableScheduling
class TimeConfig {
    @Bean
    fun clock(@Value("\${goals.timezone}") timezone: String): Clock = Clock.system(ZoneId.of(timezone))
}

fun Clock.today(): LocalDate = LocalDate.now(this)

fun main(args: Array<String>) {
    runApplication<GoalsApplication>(*args)
}
