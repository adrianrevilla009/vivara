package io.github.adrianrevilla009.vivara.videosessions.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.github.adrianrevilla009.vivara.videosessions.application.BookAppointments
import io.github.adrianrevilla009.vivara.videosessions.application.Entry
import io.github.adrianrevilla009.vivara.videosessions.application.HoldSessions
import io.github.adrianrevilla009.vivara.videosessions.application.KeepNotes
import io.github.adrianrevilla009.vivara.videosessions.application.KeepOffers
import io.github.adrianrevilla009.vivara.videosessions.application.Refusal
import io.github.adrianrevilla009.vivara.videosessions.application.Summary
import io.github.adrianrevilla009.vivara.videosessions.application.Ticket
import io.github.adrianrevilla009.vivara.videosessions.domain.Appointment
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.FreeText
import io.github.adrianrevilla009.vivara.videosessions.domain.Hours
import io.github.adrianrevilla009.vivara.videosessions.domain.Label
import io.github.adrianrevilla009.vivara.videosessions.domain.Offer
import io.github.adrianrevilla009.vivara.videosessions.domain.Person
import io.github.adrianrevilla009.vivara.videosessions.domain.Question
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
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
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

@SpringBootTest(classes = [ControllersTest.App::class])
@AutoConfigureMockMvc
class ControllersTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val offers: KeepOffers,
        private val book: BookAppointments,
        private val hold: HoldSessions,
        private val notes: KeepNotes,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @Import(OfferController::class, AppointmentController::class, NoteController::class)
        class App {
            @Bean
            fun offers() = mockk<KeepOffers>()

            @Bean
            fun book() = mockk<BookAppointments>()

            @Bean
            fun hold() = mockk<HoldSessions>()

            @Bean
            fun notes() = mockk<KeepNotes>()
        }

        private val id = AppointmentId(UuidV7.generate())
        private val me = ActorId.new()
        private val eva = Person(ActorId.new(), label("Eva"))
        private val leo = Person(me, label("Leo"))
        private val question = checkNotNull(Question.of("Allergies?"))
        private val at = Instant.parse("2027-01-11T09:00:00Z")
        private val offer =
            Offer(
                eva,
                label("Nutrition"),
                Duration.ofMinutes(30),
                Duration.ofMinutes(5),
                ZoneId.of("Europe/Madrid"),
                listOf(Hours(DayOfWeek.MONDAY, LocalTime.of(10, 0), LocalTime.of(14, 0))),
                listOf(question),
            )
        private val appointment: Appointment = offer.appointment(id, leo, at)

        @BeforeEach
        fun reset() = clearAllMocks()

        private fun label(text: String) = checkNotNull(Label.of(text))

        private fun call(
            method: String,
            path: String,
            body: String? = null,
        ): MockHttpServletResponse {
            val call =
                request(HttpMethod.valueOf(method), path)
                    .header(
                        "Authorization",
                        "Bearer ${issuer.token("${TenantId.new()}", "$me", mapOf("name" to "Leo"))}",
                    ).header("Idempotency-Key", "a-valid-key")
            body?.let { call.contentType(MediaType.APPLICATION_JSON).content(it) }
            return mvc.perform(call).andReturn().response
        }

        @Test
        fun `clients see who offers what and when`() {
            every { offers.professionals(any()) } returns listOf(offer)
            every { offers.slots(any(), eva.id) } returns Outcome.success(offer to listOf(at))

            call("GET", "/v1/professionals").contentAsString shouldBe
                """{"items":[{"personId":"${eva.id}","name":"Eva","title":"Nutrition","minutes":30}]}"""
            call("GET", "/v1/professionals/${eva.id}/slots").contentAsString shouldBe
                """{"timeZone":"Europe/Madrid","items":["2027-01-11T09:00:00Z"]}"""
        }

        @Test
        fun `an offer is read as it was written`() {
            val written = slot<(Person) -> Offer>()
            every { offers.change(any(), any(), capture(written)) } returns Outcome.success(Unit)
            every { offers.mine(any()) } returns Outcome.success(offer)
            every { offers.withdraw(any()) } returns Outcome.success(Unit)

            call("PUT", "/v1/me/offer", OFFER).status shouldBe 204
            written.captured(eva) shouldBe offer
            call("GET", "/v1/me/offer").contentAsString shouldBe OFFER
            call("DELETE", "/v1/me/offer").status shouldBe 204
        }

        @ParameterizedTest
        @CsvSource(
            delimiter = '|',
            quoteCharacter = '`',
            value = [
                """"title":"Nutrition"    | "title":" "           | /title""",
                """"minutes":30           | "minutes":null        | /minutes""",
                """"pause":5              | "pause":9223372036854775807 | /pause""",
                """"Europe/Madrid"        | "Mars"                | /timeZone""",
                """"MONDAY"               | "FUNDAY"              | /hours/0/day""",
                """"from":"10:00"         | "from":"25:00"        | /hours/0/from""",
                """"to":"14:00"           | "to":"2"              | /hours/0/to""",
                """"to":"14:00"           | "to":"10:00"          | /hours/0/to""",
                """"Allergies?"           | ""                    | /questions/0""",
                """"minutes":30           | "minutes":5           | ``""",
            ],
        )
        fun `a wrong offer is a problem that points at its field`(
            right: String,
            wrong: String,
            pointer: String?,
        ) {
            every { offers.change(any(), any(), any()) } answers {
                Outcome.success(thirdArg<(Person) -> Offer>()(eva)).map {}
            }

            val answer = call("PUT", "/v1/me/offer", OFFER.replace(right, wrong))

            answer.status shouldBe 422
            answer.contentAsString shouldContain """"pointer":"${pointer.orEmpty()}""""
        }

        @Test
        fun `appointments are booked, listed and cancelled`() {
            every { book.book(any(), any(), any(), eva.id, at) } returns Outcome.success(id)
            every { book.bookFor(any(), any(), leo, at) } returns Outcome.success(id)
            every { book.mine(any()) } returns listOf(appointment)
            every { book.find(any(), id) } returns Outcome.success(appointment)
            every { book.cancel(any(), id) } returns Outcome.success(Unit)
            val body =
                """{"id":"$id","title":"Nutrition","professional":{"personId":"${eva.id}","name":"Eva"},""" +
                    """"client":{"personId":"$me","name":"Leo"},"startsAt":"2027-01-11T09:00:00Z",""" +
                    """"endsAt":"2027-01-11T09:30:00Z","timeZone":"Europe/Madrid",""" +
                    """"opensAt":"2027-01-11T08:45:00Z","status":"BOOKED","questions":1}"""

            val mine = call("POST", APPOINTMENTS, """{"professionalId":"${eva.id}","startsAt":"$at"}""")
            val theirs = call("POST", "/v1/me/clients/$me/appointments", """{"name":"Leo","startsAt":"$at"}""")

            listOf(mine, theirs).forEach {
                it.status shouldBe 201
                it.contentAsString shouldBe """{"id":"$id"}"""
            }
            call("GET", APPOINTMENTS).contentAsString shouldBe """{"items":[$body]}"""
            call("GET", "$APPOINTMENTS/$id").contentAsString shouldBe body
            call("DELETE", "$APPOINTMENTS/$id").status shouldBe 204
        }

        @ParameterizedTest
        @CsvSource(
            delimiter = '|',
            quoteCharacter = '`',
            value = [
                """/v1/appointments              | {"startsAt":"2027-01-11T09:00:00Z"} | /professionalId""",
                """/v1/me/clients/ME/appointments | {"name":"Leo"}                      | /startsAt""",
                """/v1/me/clients/ME/appointments | {"startsAt":"2027-01-11T09:00:00Z"} | /name""",
            ],
        )
        fun `a booking says who and when`(
            path: String,
            body: String,
            pointer: String,
        ) {
            val answer = call("POST", path.replace("ME", "$me"), body)

            answer.status shouldBe 422
            answer.contentAsString shouldContain """"pointer":"$pointer""""
        }

        @Test
        fun `whoever waits gets no ticket yet`() {
            every { hold.open(any(), id) } returns Outcome.success(Unit)
            every { hold.end(any(), id) } returns Outcome.success(Unit)
            every { hold.enter(any(), id) } returnsMany
                listOf(Entry(null), Entry(Ticket("wss://video", "token"))).map { Outcome.success(it) }

            call("POST", "$APPOINTMENTS/$id/ticket").contentAsString shouldBe """{"ticket":null}"""
            call("POST", "$APPOINTMENTS/$id/ticket").contentAsString shouldBe
                """{"ticket":{"url":"wss://video","token":"token"}}"""
            call("POST", "$APPOINTMENTS/$id/opening").status shouldBe 204
            call("POST", "$APPOINTMENTS/$id/end").status shouldBe 204
        }

        @Test
        fun `answers, note and summary are read and written`() {
            val words = checkNotNull(FreeText.note("Nuts"))
            every { notes.answers(any(), id) } returns Outcome.success(listOf(question to words))
            every { notes.answer(any(), id, any()) } returns Outcome.success(Unit)
            every { notes.note(any(), id) } returns Outcome.success(words)
            every { notes.write(any(), id, any<FreeText>()) } returns Outcome.success(Unit)
            every { notes.summary(any(), id) } returns Outcome.success(Summary(words, true))
            every { notes.write(any(), id, any<Summary>()) } returns Outcome.success(Unit)

            call("GET", "$APPOINTMENTS/$id/answers").contentAsString shouldBe
                """{"items":[{"question":"Allergies?","answer":"Nuts"}]}"""
            call("GET", "$APPOINTMENTS/$id/note").contentAsString shouldBe """{"text":"Nuts"}"""
            call("GET", "$APPOINTMENTS/$id/summary").contentAsString shouldBe """{"text":"Nuts","shared":true}"""
            call("PUT", "$APPOINTMENTS/$id/answers", """{"answers":["Nuts"]}""").status shouldBe 204
            call("PUT", "$APPOINTMENTS/$id/note", """{"text":"Nuts"}""").status shouldBe 204
            call("PUT", "$APPOINTMENTS/$id/summary", """{"text":"Nuts","shared":true}""").status shouldBe 204
            verify {
                notes.answer(any(), id, listOf(words))
                notes.write(any(), id, words)
                notes.write(any(), id, Summary(words, true))
            }
        }

        @ParameterizedTest
        @CsvSource(
            delimiter = '|',
            quoteCharacter = '`',
            value = [
                """answers | {}                     | /answers""",
                """answers | {"answers":["\u0000"]} | /answers/0""",
                """note    | {}                     | /text""",
                """summary | {"text":"Nuts"}        | /shared""",
                """summary | {"shared":true}        | /text""",
            ],
        )
        fun `words that are not there are not kept`(
            what: String,
            body: String,
            pointer: String,
        ) {
            val answer = call("PUT", "$APPOINTMENTS/$id/$what", body)

            answer.status shouldBe 422
            answer.contentAsString shouldContain """"pointer":"$pointer""""
        }

        @ParameterizedTest
        @CsvSource(
            "GET, /v1/appointments/x",
            "GET, /v1/professionals/x/slots",
        )
        fun `a path that names nothing is a bad request`(
            method: String,
            path: String,
        ) {
            call(method, path).status shouldBe 400
        }

        @ParameterizedTest
        @EnumSource(Refusal::class)
        fun `every refusal has its problem`(refusal: Refusal) {
            every { hold.open(any(), id) } returns Outcome.failure(refusal)

            val answer = call("POST", "$APPOINTMENTS/$id/opening")

            answer.status shouldBe
                when (refusal) {
                    Refusal.NOT_ALLOWED, Refusal.NO_CONSENT -> 403
                    Refusal.NOT_FOUND -> 404
                    Refusal.NOT_A_MEMBER, Refusal.WRONG_TIME, Refusal.WRONG_ANSWERS -> 422
                    Refusal.ROOMS_AWAY -> 503
                    else -> 409
                }
            answer.contentType shouldBe "application/problem+json"
        }

        companion object {
            private const val APPOINTMENTS = "/v1/appointments"
            private const val OFFER =
                """{"title":"Nutrition","minutes":30,"pause":5,"timeZone":"Europe/Madrid",""" +
                    """"hours":[{"day":"MONDAY","from":"10:00","to":"14:00"}],"questions":["Allergies?"]}"""
            private val issuer = TestTokenIssuer()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                issuer.register { name, value -> registry.add(name, value) }
        }
    }
