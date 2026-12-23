package io.github.adrianrevilla009.vivara.booking.application

import io.github.adrianrevilla009.vivara.booking.domain.ClassTypeId
import io.github.adrianrevilla009.vivara.booking.domain.Instructor
import io.github.adrianrevilla009.vivara.booking.domain.LocationId
import io.github.adrianrevilla009.vivara.booking.domain.Policy
import io.github.adrianrevilla009.vivara.booking.domain.RoomId
import io.github.adrianrevilla009.vivara.booking.domain.SessionStatus
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClassId
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

class PlanClassesTest {
    private val gym = Gym()
    private val room = gym.room()
    private val location =
        gym.keep
            .sites(gym.staff)
            .single()
            .location.id
    private val type = gym.type()

    private fun refused(reason: Refusal) = Outcome.failure(reason)

    private fun tuesdays(
        room: RoomId = this.room,
        instructor: Instructor? = null,
    ) = NewWeeklyClass(Placement(type, room, instructor), DayOfWeek.TUESDAY, Gym.SIX, Gym.TODAY, null)

    private fun plan(new: NewWeeklyClass) = gym.plan.addWeekly(gym.staff, gym.key(), new)

    private fun dates(status: SessionStatus = SessionStatus.SCHEDULED) =
        gym.sessions.values
            .filter { it.status == status }
            .map { it.date }

    private fun june(vararg days: Int) = days.map { LocalDate.of(2026, 6, it) }

    @Test
    fun `a weekly class exists four weeks ahead and goes on by itself`() {
        plan(tuesdays())
        dates() shouldContainExactly june(2, 9, 16, 23, 30)

        gym.time.advance(Duration.ofDays(7))
        repeat(2) { gym.plan.planAhead(gym.tenant) }

        dates() shouldContainExactly june(2, 9, 16, 23, 30) + LocalDate.of(2026, 7, 7)
        gym.plan.weekly(gym.staff).let { with(gym) { it.got() } } shouldHaveSize 1
    }

    @Test
    fun `a class of today that has begun is not planned`() {
        plan(tuesdays().copy(day = DayOfWeek.MONDAY, time = LocalTime.of(9, 0)))

        dates() shouldContainExactly june(8, 15, 22, 29)
    }

    @Test
    fun `one room and one instructor have one class at a time`() {
        val eva = Instructor(ActorId.new(), gym.label("Eva"))
        plan(tuesdays(instructor = eva))
        val other = with(gym) { keep.addRoom(staff, key(), location, label("Patio"), seats(5)).got() }

        plan(tuesdays()) shouldBe refused(Refusal.CLASH)
        plan(tuesdays(other, eva)) shouldBe refused(Refusal.CLASH)
        val at = NewSession(Placement(type, other, eva), Gym.TOMORROW, Gym.SIX.plusMinutes(59))
        gym.plan.addSession(gym.staff, gym.key(), at) shouldBe refused(Refusal.CLASH)
        with(gym) { plan.addSession(staff, key(), at.copy(time = Gym.SIX.plusHours(1))).got() }
        with(gym) { plan(tuesdays(other)).got() }
    }

    @Test
    fun `a closed day has no classes`() {
        plan(tuesdays())
        val ninth = LocalDate.of(2026, 6, 9)

        gym.plan.close(gym.staff, location, ninth) shouldBe Outcome.success(Unit)
        gym.plan.planAhead(gym.tenant)

        dates(SessionStatus.CANCELLED) shouldContainExactly listOf(ninth)
        gym.keep
            .sites(gym.staff)
            .single()
            .closed shouldContainExactly listOf(ninth)
        gym.plan.reopen(gym.staff, location, ninth)
        gym.keep
            .sites(gym.staff)
            .single()
            .closed shouldHaveSize 0
        gym.plan.close(gym.staff, LocationId(UuidV7.generate()), ninth) shouldBe refused(Refusal.NOT_FOUND)
    }

    @Test
    fun `closed days are left out, now and by later planning`() {
        val (ninth, july) = LocalDate.of(2026, 6, 9) to LocalDate.of(2026, 7, 7)
        listOf(ninth, july).forEach { gym.plan.close(gym.staff, location, it) }

        plan(tuesdays())
        gym.time.advance(Duration.ofDays(14))
        gym.plan.planAhead(gym.tenant)

        dates() shouldContainExactly june(2, 16, 23, 30) + LocalDate.of(2026, 7, 14)
        val single = NewSession(Placement(type, room, null), july, Gym.SIX)
        gym.plan.addSession(gym.staff, gym.key(), single) shouldBe refused(Refusal.DAY_CLOSED)
    }

    @Test
    fun `a weekly class keeps its local time when the clocks change`() {
        // Clocks go back on Sunday, 25 October 2026.
        plan(tuesdays().copy(from = LocalDate.of(2026, 10, 20), until = LocalDate.of(2026, 10, 27)))
        gym.time.advance(Duration.ofDays(130))
        gym.plan.planAhead(gym.tenant)

        gym.sessions.values.map { "${it.startsAt}" } shouldContainExactly
            listOf("2026-10-20T16:00:00Z", "2026-10-27T17:00:00Z")
    }

    @Test
    fun `a weekly class that would clash later is refused now`() {
        plan(tuesdays())

        plan(tuesdays().copy(from = LocalDate.of(2026, 9, 1))) shouldBe refused(Refusal.CLASH)
    }

    @Test
    fun `ending a weekly class calls off what was planned`() {
        val id = with(gym) { plan(tuesdays()).got() }
        val hers = gym.somebody()
        gym.book.book(hers, gym.key(), gym.sessions.keys.first())

        gym.plan.endWeekly(gym.staff, id) shouldBe Outcome.success(Unit)

        dates() shouldHaveSize 0
        gym.events shouldHaveSize 2
        gym.trail shouldContainExactly listOf("weekly-class.ended")
        gym.plan.endWeekly(gym.staff, WeeklyClassId(UuidV7.generate())) shouldBe refused(Refusal.NOT_FOUND)
    }

    @Test
    fun `what a plan names has to exist, and classes lie ahead`() {
        val at = NewSession(Placement(type, room, null), Gym.TODAY, LocalTime.NOON)

        fun add(new: NewSession) = gym.plan.addSession(gym.staff, gym.key(), new)

        add(at) shouldBe refused(Refusal.STARTED)
        add(at.copy(placement = Placement(ClassTypeId(UuidV7.generate()), room, null))) shouldBe
            refused(Refusal.NO_SUCH_TYPE)
        add(at.copy(placement = Placement(type, RoomId(UuidV7.generate()), null))) shouldBe
            refused(Refusal.NO_SUCH_ROOM)
        gym.keep.addRoom(gym.staff, gym.key(), LocationId(UuidV7.generate()), gym.label("x"), gym.seats(1)) shouldBe
            refused(Refusal.NOT_FOUND)
    }

    @Test
    fun `only those who plan change the plan`() {
        val ana = gym.somebody("$BOOKINGS_MANAGE")

        listOf(
            gym.keep.addLocation(ana, gym.key(), gym.label("x"), Gym.MADRID),
            gym.plan.addWeekly(ana, gym.key(), tuesdays()),
            gym.plan.weekly(ana),
            gym.keep.setPolicy(ana, Policy.DEFAULT),
            gym.plan.close(ana, location, Gym.TODAY),
        ).toSet() shouldBe setOf(refused(Refusal.NOT_ALLOWED))
        gym.keep.types(ana) shouldHaveSize 1
        gym.keep.policy(ana) shouldBe Policy.DEFAULT
    }

    @Test
    fun `a tenant has a limited number of places`() {
        fun add() = gym.keep.addLocation(gym.staff, gym.key(), gym.label("x"), Gym.MADRID)
        repeat(KeepPlaces.MOST_LOCATIONS - 1) { add() }

        add() shouldBe refused(Refusal.LIMIT_REACHED)
    }
}
