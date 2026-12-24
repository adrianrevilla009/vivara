package io.github.adrianrevilla009.vivara.videosessions.domain

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class AppointmentTest {
    private val start = Instant.parse("2027-01-11T10:00:00Z")
    private val booked =
        Appointment(
            AppointmentId(UuidV7.generate()),
            person("Eva"),
            person("Leo"),
            label("Nutrition"),
            ZoneId.of("Europe/Madrid"),
            start,
            start + Duration.ofMinutes(30),
            emptyList(),
        )

    private fun at(minutes: Long) = start + Duration.ofMinutes(minutes)

    private fun refusal(outcome: Outcome<AppointmentRefusal, *>) = (outcome as? Outcome.Failure)?.error

    @ParameterizedTest
    @CsvSource("-16,TOO_EARLY", "-15,", "29,", "30,TOO_LATE")
    fun `the room opens from a quarter of an hour before to the end`(
        minutes: Long,
        refusal: AppointmentRefusal?,
    ) {
        refusal(booked.open(at(minutes))) shouldBe refusal
    }

    @Test
    fun `every change counts once`() {
        val open = checkNotNull(booked.open(start).getOrNull())
        open.status shouldBe Status.OPEN
        open.revision shouldBe 2
        open.open(at(500)).getOrNull() shouldBe open

        val ended = checkNotNull(open.end().getOrNull())
        ended.revision shouldBe 3
        ended.end().getOrNull() shouldBe ended
        refusal(ended.open(start)) shouldBe AppointmentRefusal.WRONG_STATE
        refusal(ended.cancel(start)) shouldBe AppointmentRefusal.WRONG_STATE
    }

    @Test
    fun `an appointment is cancelled until its room is open or its time is over`() {
        val off = checkNotNull(booked.cancel(at(29)).getOrNull())
        off.status shouldBe Status.CANCELLED
        off.cancel(at(99)).getOrNull() shouldBe off
        refusal(booked.cancel(at(30))) shouldBe AppointmentRefusal.TOO_LATE
        refusal(off.open(start)) shouldBe AppointmentRefusal.WRONG_STATE
        refusal(off.end()) shouldBe AppointmentRefusal.WRONG_STATE
        refusal(booked.end()) shouldBe AppointmentRefusal.WRONG_STATE
    }

    @Test
    fun `nobody gets in before the room is open or after it is closed`() {
        refusal(booked.admits(at(-16))) shouldBe AppointmentRefusal.TOO_EARLY
        booked.admits(at(-15)).getOrNull() shouldBe false
        refusal(booked.admits(at(30))) shouldBe AppointmentRefusal.TOO_LATE

        val open = checkNotNull(booked.open(start).getOrNull())
        open.admits(at(89)).getOrNull() shouldBe true
        refusal(open.admits(at(90))) shouldBe AppointmentRefusal.TOO_LATE
        refusal(checkNotNull(open.end().getOrNull()).admits(start)) shouldBe AppointmentRefusal.WRONG_STATE
    }

    @Test
    fun `it concerns two different people`() {
        booked.concerns(person("Eva").id) shouldBe true
        booked.concerns(person("Leo").id) shouldBe true
        booked.concerns(person("Ana").id) shouldBe false
        shouldThrow<IllegalArgumentException> { booked.copy(client = person("Eva")) }
        shouldThrow<IllegalArgumentException> { booked.copy(endsAt = start) }
    }

    @Test
    fun `texts have limits and stay out of logs`() {
        FreeText.answer("a".repeat(1_000)).shouldNotBeNull()
        FreeText.answer("a".repeat(1_001)).shouldBeNull()
        FreeText.note("a".repeat(10_000)).shouldNotBeNull()
        FreeText.note("a\u0000").shouldBeNull()
        FreeText.note(" two\nlines ")?.value shouldBe "two\nlines"
        "${FreeText.note("secret")}" shouldBe "***"
        Label.of(" ").shouldBeNull()
        Label.of("a\nb").shouldBeNull()
        Question.of("?".repeat(201)).shouldBeNull()
        timeZoneOf("+02:00").shouldBeNull()
        timeZoneOf("Mars/Base").shouldBeNull()
        timeZoneOf("Europe/Madrid").shouldNotBeNull()
    }
}
