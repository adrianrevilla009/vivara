package io.github.adrianrevilla009.vivara.booking.adapters.inbound

import io.github.adrianrevilla009.vivara.booking.application.BookClasses
import io.github.adrianrevilla009.vivara.booking.application.ClassList
import io.github.adrianrevilla009.vivara.booking.application.KeepPlaces
import io.github.adrianrevilla009.vivara.booking.application.PlanClasses
import io.github.adrianrevilla009.vivara.booking.application.Refusal
import io.github.adrianrevilla009.vivara.booking.application.RunClasses
import io.github.adrianrevilla009.vivara.booking.application.Site
import io.github.adrianrevilla009.vivara.booking.application.TimetableEntry
import io.github.adrianrevilla009.vivara.booking.domain.Booking
import io.github.adrianrevilla009.vivara.booking.domain.BookingId
import io.github.adrianrevilla009.vivara.booking.domain.BookingRules
import io.github.adrianrevilla009.vivara.booking.domain.BookingStatus
import io.github.adrianrevilla009.vivara.booking.domain.Capacity
import io.github.adrianrevilla009.vivara.booking.domain.CheckInCode
import io.github.adrianrevilla009.vivara.booking.domain.ClassType
import io.github.adrianrevilla009.vivara.booking.domain.ClassTypeId
import io.github.adrianrevilla009.vivara.booking.domain.Instructor
import io.github.adrianrevilla009.vivara.booking.domain.Label
import io.github.adrianrevilla009.vivara.booking.domain.Location
import io.github.adrianrevilla009.vivara.booking.domain.LocationId
import io.github.adrianrevilla009.vivara.booking.domain.Policy
import io.github.adrianrevilla009.vivara.booking.domain.Room
import io.github.adrianrevilla009.vivara.booking.domain.RoomId
import io.github.adrianrevilla009.vivara.booking.domain.SessionId
import io.github.adrianrevilla009.vivara.booking.domain.Slot
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClass
import io.github.adrianrevilla009.vivara.booking.domain.WeeklyClassId
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import java.net.URI
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@SpringBootTest(classes = [ControllersTest.App::class])
@AutoConfigureMockMvc
class ControllersTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val places: KeepPlaces,
        private val plan: PlanClasses,
        private val book: BookClasses,
        private val run: RunClasses,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @Import(PlaceController::class, PlanController::class, ClassController::class)
        class App {
            @Bean
            fun places() = mockk<KeepPlaces>()

            @Bean
            fun plan() = mockk<PlanClasses>()

            @Bean
            fun book() = mockk<BookClasses>()

            @Bean
            fun run() = mockk<RunClasses>()
        }

        private val id = UuidV7.generate()
        private val person = ActorId.new()
        private val location = Location(LocationId(id), label("Centro"), ZoneId.of("Europe/Madrid"))
        private val rules = BookingRules(Duration.ofDays(7), Duration.ofHours(12), 5)
        private val type = ClassType(ClassTypeId(id), label("Yoga, suave"), Duration.ofHours(1), seats(12), rules)
        private val room = Room(RoomId(id), location.id, label("Sala"), seats(20))
        private val slot = Slot(type, location, room, Instructor(person, label("Eva")))
        private val date = LocalDate.of(2026, 6, 10)
        private val session = slot.session(SessionId(id), date, LocalTime.of(18, 0))
        private val at = Instant.parse("2026-06-09T10:00:00Z")
        private val booking =
            Booking(BookingId(id), session.id, person, BookingStatus.BOOKED, CheckInCode("K7MP2XQT"), at, at)
        private val placement = """"typeId":"$id","roomId":"$id""""

        @BeforeEach
        fun reset() = clearAllMocks()

        private fun label(text: String) = checkNotNull(Label.of(text))

        private fun seats(count: Int) = checkNotNull(Capacity.of(count))

        private fun call(
            method: String,
            path: String,
            body: String? = null,
        ): MockHttpServletResponse {
            val call =
                request(HttpMethod.valueOf(method), URI.create(path))
                    .header("Authorization", "Bearer ${issuer.token("${TenantId.new()}", "$person")}")
                    .header("Idempotency-Key", "a-valid-key")
            body?.let { call.contentType(MediaType.APPLICATION_JSON).content(it) }
            return mvc.perform(call).andReturn().response
        }

        @Test
        fun `the timetable says what a person needs to decide`() {
            every { book.timetable(any(), any(), any()) } returns listOf(TimetableEntry(session, 12, 1, booking))

            val answer = call("GET", "/v1/classes?from=2026-06-08T00:00:00%2B02:00&to=2026-06-15T00:00:00%2B02:00")

            answer.contentAsString shouldBe
                """{"items":[{"id":"$id","name":"Yoga, suave","place":"Centro","timeZone":"Europe/Madrid",""" +
                """"instructor":"Eva","startsAt":"2026-06-10T16:00:00Z","endsAt":"2026-06-10T17:00:00Z",""" +
                """"opensAt":"2026-06-03T16:00:00Z","status":"SCHEDULED","capacity":12,"taken":12,"waiting":1,""" +
                """"waitlist":5,"credits":0,"booking":{"id":"$id","status":"BOOKED","code":"K7MP-2XQT",""" +
                """"freeUntil":"2026-06-09T10:00:00Z"}}]}"""
            verify { book.timetable(any(), Instant.parse("2026-06-07T22:00:00Z"), any()) }
        }

        @ParameterizedTest
        @CsvSource(
            "GET, /v1/classes?from=x&to=2026-06-15T00:00:00Z",
            "GET, /v1/classes?from=2026-06-08T00:00:00Z&to=2026-06-08T00:00:00Z",
            "GET, /v1/classes?from=2026-06-01T00:00:00Z&to=2026-07-03T00:00:00Z",
            "GET, /v1/classes/7",
            "DELETE, /v1/bookings/7",
            "PUT, /v1/locations/7/closed-days/2026-06-01",
        )
        fun `malformed parameters are 400 problems`(
            method: String,
            path: String,
        ) {
            call(method, path).status shouldBe 400
        }

        @Test
        fun `booking answers the id, or why not`() {
            every { book.book(any(), any(), session.id) } returns Outcome.success(booking.id)
            call("POST", "/v1/classes/$id/bookings").let {
                it.status shouldBe 201
                it.contentAsString shouldBe """{"id":"$id"}"""
            }

            mapOf(
                Refusal.FULL to "booking.full",
                Refusal.BARRED to "booking.barred",
                Refusal.NOT_OPEN_YET to "booking.not-open-yet",
                Refusal.DAY_CLOSED to "booking.day-closed",
                Refusal.ALREADY_THERE to "booking.already-checked-in",
                Refusal.KEY_REUSED to "platform.idempotency-key-reused",
            ).forEach { (refusal, code) ->
                every { book.book(any(), any(), session.id) } returns Outcome.failure(refusal)
                call("POST", "/v1/classes/$id/bookings").let {
                    it.status shouldBe 409
                    it.contentAsString shouldContain code
                }
            }
        }

        @Test
        fun `a person reads, cancels and exports their classes`() {
            every { book.mine(any()) } returns
                BookingStatus.entries.map { TimetableEntry(session, 1, 0, booking.copy(status = it)) }
            every { book.session(any(), session.id) } returns Outcome.failure(Refusal.NOT_FOUND)
            every { book.cancel(any(), booking.id) } returns Outcome.success(Unit)

            call("GET", "/v1/bookings").contentAsString shouldContain "K7MP-2XQT"
            call("GET", "/v1/classes/$id").status shouldBe 404
            call("DELETE", "/v1/bookings/$id").status shouldBe 204
            val file = call("GET", "/v1/bookings/calendar")
            file.contentType shouldContain "text/calendar"
            file.contentAsString shouldContain "DTSTART:20260610T160000Z\r\n"
            file.contentAsString shouldContain "SUMMARY:Yoga\\, suave\r\n"
            // Only the class somebody has a seat in.
            file.contentAsString.lines().count { it == "BEGIN:VEVENT" } shouldBe 1
        }

        @Test
        fun `long names are folded without splitting a character`() {
            val name = "ñandú ".repeat(13).trim()
            val long = session.copy(name = checkNotNull(Label.of(name)))

            val file = calendarOf(listOf(TimetableEntry(long, 1, 0, booking)), Instant.EPOCH)

            file.split("\r\n").all { it.toByteArray().size <= 75 } shouldBe true
            file.replace("\r\n ", "") shouldContain "SUMMARY:$name\r\n"
        }

        @Test
        fun `staff see the list without codes and act on it`() {
            every { run.list(any(), session.id) } returns Outcome.success(ClassList(session, listOf(booking)))
            every { run.add(any(), any(), session.id, person) } returns Outcome.success(booking.id)
            every { run.checkIn(any(), booking.code) } returns Outcome.success(booking)
            every { run.remove(any(), booking.id) } returns Outcome.success(Unit)
            every { run.attend(any(), booking.id) } returns Outcome.success(Unit)
            every { run.complete(any(), session.id) } returns Outcome.success(Unit)
            every { run.callOff(any(), session.id) } returns Outcome.failure(Refusal.NOT_ALLOWED)

            call("GET", "/v1/classes/$id/list").contentAsString shouldBe
                """{"items":[{"id":"$id","personId":"$person","status":"BOOKED","bookedAt":"2026-06-09T10:00:00Z"}]}"""
            call("POST", "/v1/classes/$id/list", """{"personId":"$person"}""").status shouldBe 201
            call("POST", "/v1/classes/$id/list", """{"personId":"me"}""").status shouldBe 422
            every { run.add(any(), any(), session.id, person) } returns Outcome.failure(Refusal.NOT_A_MEMBER)
            call("POST", "/v1/classes/$id/list", """{"personId":"$person"}""").contentAsString shouldContain "has left"
            call("POST", "/v1/check-ins", """{"code":"k7mp-2xqt"}""").contentAsString shouldContain "$person"
            call("POST", "/v1/check-ins", """{"code":"nope"}""").contentAsString shouldContain "/code"
            call("DELETE", "/v1/list-entries/$id").status shouldBe 204
            call("POST", "/v1/list-entries/$id/attendance").status shouldBe 204
            call("POST", "/v1/classes/$id/completion").status shouldBe 204
            call("POST", "/v1/classes/$id/cancellation").status shouldBe 403
        }

        @Test
        fun `the plan can be read`() {
            val weekly =
                WeeklyClass(WeeklyClassId(id), slot, DayOfWeek.WEDNESDAY, LocalTime.of(18, 0), date, null)
            every { places.sites(any()) } returns listOf(Site(location, listOf(room), listOf(date)))
            every { places.types(any()) } returns listOf(type)
            every { plan.weekly(any()) } returns Outcome.success(listOf(weekly))
            every { places.policy(any()) } returns Policy(10, 3)

            call("GET", "/v1/locations").contentAsString shouldBe
                """{"items":[{"id":"$id","name":"Centro","timeZone":"Europe/Madrid",""" +
                """"rooms":[{"id":"$id","name":"Sala","capacity":20}],"closedDays":["2026-06-10"]}]}"""
            call("GET", "/v1/class-types").contentAsString shouldContain
                """"minutes":60,"capacity":12,"opensHoursBefore":168,"cancelHoursBefore":12,"waitlist":5,"credits":0"""
            call("GET", "/v1/weekly-classes").contentAsString shouldContain
                """"day":"WEDNESDAY","time":"18:00","from":"2026-06-10","until":null"""
            call("GET", "/v1/policy").contentAsString shouldBe """{"mostUpcoming":10,"strikes":3}"""
        }

        @Test
        fun `the plan can be changed`() {
            every { places.addLocation(any(), any(), any(), any()) } returns Outcome.success(location.id)
            every { places.addRoom(any(), any(), any(), any(), any()) } returns Outcome.success(room.id)
            every { places.addType(any(), any(), any()) } returns Outcome.success(type.id)
            every { plan.addWeekly(any(), any(), any()) } returns Outcome.success(WeeklyClassId(id))
            every { plan.addSession(any(), any(), any()) } returns Outcome.failure(Refusal.NO_SUCH_ROOM)
            every { plan.close(any(), any(), any()) } returns Outcome.success(Unit)
            every { plan.reopen(any(), any(), any()) } returns Outcome.success(Unit)
            every { plan.endWeekly(any(), any()) } returns Outcome.success(Unit)
            every { places.setPolicy(any(), any()) } returns Outcome.success(Unit)

            call("POST", "/v1/locations", """{"name":"Centro","timeZone":"Europe/Madrid"}""").status shouldBe 201
            call("POST", "/v1/locations/$id/rooms", """{"name":"Sala","capacity":20}""").status shouldBe 201
            call("PUT", "/v1/locations/$id/closed-days/2026-06-10").status shouldBe 204
            call("DELETE", "/v1/locations/$id/closed-days/2026-06-10").status shouldBe 204
            call("POST", "/v1/class-types", TYPE).status shouldBe 201
            val weekly =
                """{$placement,"instructor":{"personId":"$person","name":"Eva"},""" +
                    """"day":"MONDAY","time":"18:00","""
            call("POST", "/v1/weekly-classes", weekly + """"from":"2026-06-01"}""").status shouldBe 201
            call("DELETE", "/v1/weekly-classes/$id").status shouldBe 204
            call("PUT", "/v1/policy", """{"mostUpcoming":5,"strikes":0}""").status shouldBe 204
            call("POST", "/v1/classes", """{$placement,"date":"2026-06-10","time":"18:00"}""").let {
                it.status shouldBe 422
                it.contentAsString shouldContain "/roomId"
            }
            call("POST", "/v1/weekly-classes", weekly + """"from":"2026-06-01","until":"2026-05-01"}""")
                .contentAsString shouldContain "/until"
        }

        @ParameterizedTest
        @CsvSource(
            delimiter = '|',
            value = [
                """/v1/class-types | "minutes":60          | "minutes":2            | /minutes""",
                """/v1/class-types | "capacity":12         | "capacity":0           | /capacity""",
                """/v1/class-types | "opensHoursBefore":168 | "opensHoursBefore":999 | /opensHoursBefore""",
                """/v1/class-types | "cancelHoursBefore":12 | "cancelHoursBefore":99 | /cancelHoursBefore""",
                """/v1/class-types | "waitlist":5          | "waitlist":-1          | /waitlist""",
                """/v1/class-types | "waitlist":5          | "waitlist":5,"credits":21 | /credits""",
                """/v1/class-types | "name":"Yoga"         | "name":" "             | /name""",
            ],
        )
        fun `a wrong value is a problem that points at its field`(
            path: String,
            right: String,
            wrong: String,
            pointer: String,
        ) {
            val answer = call("POST", path, TYPE.replace(right, wrong))

            answer.status shouldBe 422
            answer.contentAsString shouldContain """"pointer":"$pointer""""
        }

        companion object {
            private const val TYPE =
                """{"name":"Yoga","minutes":60,"capacity":12,"opensHoursBefore":168,""" +
                    """"cancelHoursBefore":12,"waitlist":5}"""
            private val issuer = TestTokenIssuer()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                issuer.register { name, value -> registry.add(name, value) }
        }
    }
