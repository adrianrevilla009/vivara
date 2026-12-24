package io.github.adrianrevilla009.vivara.training.bootstrap

import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.training.adapters.inbound.ConsentListener
import io.github.adrianrevilla009.vivara.training.adapters.inbound.MembershipListener
import io.github.adrianrevilla009.vivara.training.application.Assignments
import io.github.adrianrevilla009.vivara.training.application.CommandLog
import io.github.adrianrevilla009.vivara.training.application.Consents
import io.github.adrianrevilla009.vivara.training.application.Exercises
import io.github.adrianrevilla009.vivara.training.application.Figures
import io.github.adrianrevilla009.vivara.training.application.FollowPeople
import io.github.adrianrevilla009.vivara.training.application.FoundWorkouts
import io.github.adrianrevilla009.vivara.training.application.GivePrograms
import io.github.adrianrevilla009.vivara.training.application.HealthFiles
import io.github.adrianrevilla009.vivara.training.application.ImportHealth
import io.github.adrianrevilla009.vivara.training.application.KeepBenchmarks
import io.github.adrianrevilla009.vivara.training.application.KeepExercises
import io.github.adrianrevilla009.vivara.training.application.KeepFigures
import io.github.adrianrevilla009.vivara.training.application.KeepPrograms
import io.github.adrianrevilla009.vivara.training.application.KeepWorkouts
import io.github.adrianrevilla009.vivara.training.application.Members
import io.github.adrianrevilla009.vivara.training.application.Programs
import io.github.adrianrevilla009.vivara.training.application.ReadWorkouts
import io.github.adrianrevilla009.vivara.training.application.Results
import io.github.adrianrevilla009.vivara.training.application.RunWods
import io.github.adrianrevilla009.vivara.training.application.ShowLeaderboards
import io.github.adrianrevilla009.vivara.training.application.Trail
import io.github.adrianrevilla009.vivara.training.application.TrainingEvents
import io.github.adrianrevilla009.vivara.training.application.Visibility
import io.github.adrianrevilla009.vivara.training.application.Wods
import io.github.adrianrevilla009.vivara.training.application.Work
import io.github.adrianrevilla009.vivara.training.application.Workouts
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

@SpringBootApplication(scanBasePackages = ["io.github.adrianrevilla009.vivara.training"])
class TrainingApplication

fun main(args: Array<String>) {
    @Suppress("SpreadOperator") // runs once, at start-up
    runApplication<TrainingApplication>(*args)
}

/** Use cases are plain classes; this is the only place that knows how they are built. */
@Configuration(proxyBeanMethods = false)
@Suppress("LongParameterList") // the ports of each use case
class UseCases {
    @Bean
    fun time(): TimeSource = TimeSource.system()

    @Bean
    fun readWorkouts(
        work: Work,
        workouts: Workouts,
        exercises: Exercises,
    ) = ReadWorkouts(work, workouts, exercises)

    @Bean
    fun keepWorkouts(
        work: Work,
        log: CommandLog,
        workouts: Workouts,
        exercises: Exercises,
        assignments: Assignments,
        consents: Consents,
        events: TrainingEvents,
        time: TimeSource,
    ) = KeepWorkouts(work, log, workouts, exercises, assignments, consents, events, time)

    @Bean
    fun keepExercises(
        work: Work,
        log: CommandLog,
        exercises: Exercises,
        time: TimeSource,
    ) = KeepExercises(work, log, exercises, time)

    @Bean
    fun keepPrograms(
        work: Work,
        log: CommandLog,
        programs: Programs,
        exercises: Exercises,
        time: TimeSource,
    ) = KeepPrograms(work, log, programs, exercises, time)

    @Bean
    fun givePrograms(
        work: Work,
        log: CommandLog,
        programs: Programs,
        assignments: Assignments,
        members: Members,
        trail: Trail,
        time: TimeSource,
    ) = GivePrograms(work, log, programs, assignments, members, trail, time)

    @Bean
    fun keepFigures(
        work: Work,
        figures: Figures,
        consents: Consents,
        time: TimeSource,
    ) = KeepFigures(work, figures, consents, time)

    @Bean
    fun importHealth(
        work: Work,
        files: HealthFiles,
        workouts: FoundWorkouts,
        figures: Figures,
        consents: Consents,
        events: TrainingEvents,
        time: TimeSource,
    ) = ImportHealth(work, files, workouts, figures, consents, events, time)

    @Bean
    fun followPeople(
        work: Work,
        consents: Consents,
        members: Members,
        assignments: Assignments,
        visibility: Visibility,
    ) = FollowPeople(work, consents, members, assignments, visibility)
}

@Configuration(proxyBeanMethods = false)
@Suppress("LongParameterList") // the ports of each use case
class ChallengeUseCases {
    @Bean
    fun runWods(
        work: Work,
        log: CommandLog,
        wods: Wods,
        results: Results,
        consents: Consents,
        time: TimeSource,
    ) = RunWods(work, log, wods, results, consents, time)

    @Bean
    fun keepBenchmarks(
        work: Work,
        log: CommandLog,
        results: Results,
        consents: Consents,
        time: TimeSource,
    ) = KeepBenchmarks(work, log, results, consents, time)

    @Bean
    fun showLeaderboards(
        work: Work,
        wods: Wods,
        results: Results,
        visibility: Visibility,
        consents: Consents,
    ) = ShowLeaderboards(work, wods, results, visibility, consents)
}

/** What this service writes and listens to, created at start-up when the broker does not have it. */
@Configuration(proxyBeanMethods = false)
class Topics {
    @Bean
    fun workoutTopic() = topic("vivara.training.workout.v1")

    @Bean
    fun people() = topic(ConsentListener.TOPIC, "retention.ms" to "-1") // as the identity service creates it

    @Bean
    fun peopleDeadLetters() = topic("${ConsentListener.TOPIC}-dlt")

    @Bean
    fun memberships() = topic(MembershipListener.TOPIC)

    @Bean
    fun membershipsDeadLetters() = topic("${MembershipListener.TOPIC}-dlt")

    private fun topic(
        name: String,
        vararg settings: Pair<String, String>,
    ): NewTopic =
        TopicBuilder
            .name(name)
            .partitions(PARTITIONS)
            .configs(settings.toMap())
            .build()

    private companion object {
        const val PARTITIONS = 3
    }
}
