package io.github.adrianrevilla009.vivara.chat.adapters.inbound

import io.github.adrianrevilla009.vivara.chat.application.CHAT_MODERATE
import io.github.adrianrevilla009.vivara.chat.application.Converse
import io.github.adrianrevilla009.vivara.chat.application.KeepGroups
import io.github.adrianrevilla009.vivara.chat.application.KnowPeople
import io.github.adrianrevilla009.vivara.chat.application.Listen
import io.github.adrianrevilla009.vivara.chat.application.Moderate
import io.github.adrianrevilla009.vivara.chat.application.Part
import io.github.adrianrevilla009.vivara.chat.application.Refusal
import io.github.adrianrevilla009.vivara.chat.domain.Conversation
import io.github.adrianrevilla009.vivara.chat.domain.ConversationId
import io.github.adrianrevilla009.vivara.chat.domain.Label
import io.github.adrianrevilla009.vivara.chat.domain.Message
import io.github.adrianrevilla009.vivara.chat.domain.Person
import io.github.adrianrevilla009.vivara.chat.domain.Report
import io.github.adrianrevilla009.vivara.chat.domain.ReportId
import io.github.adrianrevilla009.vivara.chat.domain.SenderKey
import io.github.adrianrevilla009.vivara.chat.domain.Words
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Cursor
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Page
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageRequest
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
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
import java.time.Instant

private const val CHAT = "/v1/conversations"

@SpringBootTest(
    classes = [ControllersTest.App::class],
    properties = ["vivara.stream.longest=PT2.5S", "vivara.stream.beat=PT1S"],
)
@AutoConfigureMockMvc
class ControllersTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val know: KnowPeople,
        private val groups: KeepGroups,
        private val converse: Converse,
        private val moderate: Moderate,
        private val listen: Listen,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @Import(ConversationController::class, MessageController::class, StreamController::class)
        class App {
            @Bean
            fun know() = mockk<KnowPeople>()

            @Bean
            fun groups() = mockk<KeepGroups>()

            @Bean
            fun converse() = mockk<Converse>()

            @Bean
            fun moderate() = mockk<Moderate>()

            @Bean
            fun listen() = Listen()

            @Bean
            fun time() = TimeSource.system()
        }

        private val at = Instant.parse("2026-12-24T10:00:00Z")
        private val tenant = TenantId.new()
        private val leo = Person(ActorId.new(), label("Leo"))
        private val eva = Person(ActorId.new(), label("Eva"))
        private val id = ConversationId(UuidV7.generate())
        private val here = "$CHAT/$id"
        private val message: Message = Message(7, eva.id, words("Hi"), at)
        private val conversation =
            checkNotNull(Conversation.begin(id, null, listOf(eva, leo), at).written(eva.id, at).getOrNull())

        @BeforeEach
        fun reset() = clearAllMocks()

        private fun label(text: String) = checkNotNull(Label.of(text))

        private fun words(text: String) = checkNotNull(Words.message(text))

        private fun call(
            method: String,
            path: String,
            body: String? = null,
            key: String? = "attempt-1",
            claims: Map<String, Any> = mapOf("name" to "Leo"),
        ): MockHttpServletResponse {
            val token = issuer.token("$tenant", "${leo.id}", claims)
            val call = request(HttpMethod.valueOf(method), path).header("Authorization", "Bearer $token")
            key?.let { call.header("Idempotency-Key", it) }
            body?.let { call.contentType(MediaType.APPLICATION_JSON).content(it) }
            return mvc.perform(call).andReturn().response
        }

        @Test
        fun `whoever introduces themselves is called what the token says`() {
            every { know.introduce(any(), any()) } just runs

            call("PUT", "/v1/me/profile").status shouldBe 204
            call("PUT", "/v1/me/profile", claims = mapOf("email" to "leo@example.com")).status shouldBe 204
            call("PUT", "/v1/me/profile", claims = emptyMap()).status shouldBe 422

            verify { know.introduce(match { it.tenantId == tenant }, leo.name) }
            verify { know.introduce(any(), label("leo@example.com")) }
        }

        @Test
        fun `people are listed and written to`() {
            every { know.staff(any()) } returns listOf(eva)
            every { know.writeTo(any(), leo.name, eva.id, any()) } returns Outcome.success(id)

            call("GET", "/v1/people").contentAsString shouldBe """{"items":[{"personId":"${eva.id}","name":"Eva"}]}"""
            call("PUT", "/v1/people/${eva.id}/conversation", "{}").contentAsString shouldBe """{"id":"$id"}"""
            call("PUT", "/v1/people/${eva.id}/conversation", """{"name":" "}""").status shouldBe 422
            call("PUT", "/v1/people/eva/conversation", "{}").status shouldBe 400
            verify(exactly = 1) { know.writeTo(any(), any(), any(), null) }
        }

        @Test
        fun `conversations come in pages, as the caller sees them`() {
            every { converse.mine(any(), any()) } returns Page(listOf(conversation), Cursor("1_a"))
            every { converse.find(any(), id) } returns Outcome.success(conversation)
            val body =
                """{"id":"$id","title":null,"members":[{"personId":"${eva.id}","name":"Eva","read":1,"here":true},""" +
                    """{"personId":"${leo.id}","name":"Leo","read":0,"here":true}],"last":1,"moderated":0,""" +
                    """"activeAt":"2026-12-24T10:00:00Z","unread":1}"""

            call("GET", "$CHAT?cursor=2_b&limit=5").contentAsString shouldBe """{"items":[$body],"next":"1_a"}"""
            verify { converse.mine(any(), PageRequest(Cursor("2_b"), PageSize(5))) }
            call("GET", here).contentAsString shouldBe body
            call("GET", "$CHAT?limit=201").status shouldBe 400
            call("GET", "$CHAT?cursor=").status shouldBe 400
        }

        @Test
        fun `a group begins with a title and people`() {
            every { groups.begin(any(), any(), any(), any(), any()) } returns Outcome.success(id)
            val body = """{"title":"Runners","members":[{"personId":"${eva.id}","name":"Eva"}]}"""

            call("POST", CHAT, body).status shouldBe 201
            verify {
                groups.begin(
                    any(),
                    checkNotNull(SenderKey.of("attempt-1")),
                    leo.name,
                    label("Runners"),
                    listOf(eva),
                )
            }
            call("POST", CHAT, body, key = "short").status shouldBe 400
            call("POST", CHAT, body, key = null).status shouldBe 400
        }

        @ParameterizedTest
        @CsvSource(
            quoteCharacter = '`',
            textBlock = """
            `{"members":[]}`                                                          | /title
            `{"title":"A"}`                                                           | /members
            `{"title":"A","members":[]}`                                              | needs 1 to 49
            `{"title":"A","members":[{"name":"B"}]}`                                  | /members/0/personId
            `{"title":"A","members":[{"personId":"0198f2f0-1111-7000-8000-000000000001"}]}` | /members/0/name""",
            delimiter = '|',
        )
        fun `a group that is not complete is refused`(
            body: String,
            reason: String,
        ) {
            val answer = call("POST", CHAT, body)
            answer.status shouldBe 422
            answer.contentAsString shouldContain reason
        }

        @Test
        fun `nobody is in a new group twice, and it is not too large`() {
            val one = """{"personId":"${eva.id}","name":"Eva"}"""
            call("POST", CHAT, """{"title":"A","members":[$one,$one]}""").contentAsString shouldContain "twice"
            val many = (1..50).joinToString { """{"personId":"${ActorId.new()}","name":"P"}""" }
            call("POST", CHAT, """{"title":"A","members":[$many]}""").contentAsString shouldContain "1 to 49"
        }

        @Test
        fun `members come and go`() {
            every { groups.add(any(), id, eva.id, eva.name) } returns Outcome.success(Unit)
            every { groups.remove(any(), id, eva.id) } returns Outcome.success(Unit)

            call("PUT", "$here/members/${eva.id}", """{"name":"Eva"}""").status shouldBe 204
            call("DELETE", "$here/members/${eva.id}").status shouldBe 204
        }

        @Test
        fun `messages are read from any place`() {
            every { converse.read(any(), id, any(), any()) } returns Outcome.success(listOf(message.copy(text = null)))
            val body = """{"number":7,"authorId":"${eva.id}","text":null,"writtenAt":"2026-12-24T10:00:00Z"}"""

            call("GET", "$here/messages").contentAsString shouldBe """{"items":[$body]}"""
            call("GET", "$here/messages?after=3&limit=10").status shouldBe 200
            call("GET", "$here/messages?before=9").status shouldBe 200

            verify { converse.read(any(), id, Part.Before(), 50) }
            verify { converse.read(any(), id, Part.After(3), 10) }
            verify { converse.read(any(), id, Part.Before(9), 50) }
            listOf("after=-1", "before=0", "after=x", "limit=0").forEach {
                call("GET", "$here/messages?$it").status shouldBe 400
            }
        }

        @Test
        fun `messages are written, marked and reported`() {
            every { converse.write(any(), id, any(), words("Hi")) } returns Outcome.success(message)
            every { converse.mark(any(), id, 7) } returns Outcome.success(Unit)
            every { moderate.report(any(), id, 7, any()) } returns Outcome.success(Unit)

            val written = call("POST", "$here/messages", """{"text":"Hi"}""")
            written.status shouldBe 201
            written.contentAsString shouldStartWith """{"number":7,"""
            call("POST", "$here/messages", """{"text":" "}""").status shouldBe 422
            call("POST", "$here/messages", """{"text":"Hi"}""", key = "a b").status shouldBe 400

            call("PUT", "$here/read", """{"number":7}""").status shouldBe 204
            listOf("""{"number":-1}""", "{}").forEach { call("PUT", "$here/read", it).status shouldBe 422 }

            call("PUT", "$here/messages/7/report", """{"reason":"Rude"}""").status shouldBe 204
            call("PUT", "$here/messages/7/report", "{}").status shouldBe 422
            call("PUT", "$here/messages/x/report", """{"reason":"Rude"}""").status shouldBe 400
        }

        @Test
        fun `reports are shown and decided`() {
            val report = Report(ReportId(UuidV7.generate()), id, message, eva.name, listOf(words("Rude")))
            every { moderate.open(match { CHAT_MODERATE in it.permissions }) } returns Outcome.success(listOf(report))
            every { moderate.decide(any(), report.id, true) } returns Outcome.success(Unit)

            call("GET", "/v1/reports", claims = mapOf("perms" to listOf("chat:moderate"))).contentAsString shouldBe
                """{"items":[{"id":"${report.id}","author":"Eva","text":"Hi","writtenAt":"2026-12-24T10:00:00Z",""" +
                """"reasons":["Rude"]}]}"""
            call("PUT", "/v1/reports/${report.id}/decision", """{"hide":true}""").status shouldBe 204
            call("PUT", "/v1/reports/${report.id}/decision", "{}").status shouldBe 422
        }

        @ParameterizedTest
        @EnumSource(Refusal::class)
        fun `every refusal has a problem of its own`(refusal: Refusal) {
            every { converse.find(any(), id) } returns Outcome.failure(refusal)
            val (status, code) =
                when (refusal) {
                    Refusal.NOT_ALLOWED -> 403 to "platform.forbidden"
                    Refusal.NOT_FOUND -> 404 to "platform.not-found"
                    Refusal.KEY_REUSED -> 409 to "platform.idempotency-key-reused"
                    Refusal.NOT_A_MEMBER, Refusal.NO_NAME -> 422 to "platform.validation-failed"
                    Refusal.NOT_A_GROUP -> 409 to "chat.not-a-group"
                    Refusal.FULL -> 409 to "chat.full"
                    Refusal.NOBODY_THERE -> 409 to "chat.nobody-there"
                    Refusal.ALREADY_DECIDED -> 409 to "chat.already-decided"
                    Refusal.TOO_MANY_REPORTS -> 409 to "chat.too-many-reports"
                    Refusal.TOO_FAST -> 429 to "chat.too-fast"
                }

            val answer = call("GET", here)
            answer.status shouldBe status
            answer.contentAsString shouldContain "\"code\":\"$code\""
        }

        @Test
        fun `the stream says where something changed, that it is there, and ends`() {
            val teller =
                Thread.startVirtualThread {
                    // Several times, because nobody knows from outside when the stream has joined.
                    repeat(20) {
                        Thread.sleep(50)
                        listen.changed(tenant, listOf(leo.id), id)
                    }
                }
            val answer = call("GET", "/v1/stream")
            teller.join()

            answer.contentType shouldBe "text/event-stream;charset=UTF-8"
            answer.contentAsString shouldStartWith
                "event: ready\ndata: {}\n\nevent: changed\ndata: {\"conversationId\":\"$id\"}\n\n"
            answer.contentAsString shouldContain ": still here"
        }

        @Test
        fun `a stream ends with its token, and when the service stops`(
            @Autowired streams: StreamController,
        ) {
            val onlyReady = "event: ready\ndata: {}\n\n"
            // Still accepted, because clocks differ a little.
            val late = mapOf("name" to "Leo", "exp" to Instant.now().minusSeconds(5))
            call("GET", "/v1/stream", claims = late).contentAsString shouldBe onlyReady

            streams.stop()
            try {
                call("GET", "/v1/stream").contentAsString shouldBe onlyReady
            } finally {
                streams.start()
            }
        }

        @Test
        fun `nobody keeps many streams`() {
            repeat(10) { number -> listen.join(tenant, leo.id) { check(number >= 0) } }

            call("GET", "/v1/stream").status shouldBe 429
        }

        @Test
        fun `a stream that falls behind says everything in one word`() {
            val news = News()
            news.changed(id)
            news.changed(id)
            news.next() shouldBe "event: changed\ndata: {\"conversationId\":\"$id\"}\n\n"
            news.next() shouldBe null

            repeat(News.MOST + 1) { news.changed(ConversationId(UuidV7.generate())) }
            news.next() shouldBe News.EVERYTHING
            news.next() shouldBe null
        }

        @Test
        fun `without a token there is nothing`() {
            mvc
                .perform(request(HttpMethod.GET, "/v1/stream"))
                .andReturn()
                .response.status shouldBe 401
        }

        companion object {
            private val issuer = TestTokenIssuer()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                issuer.register { name, value -> registry.add(name, value) }
        }
    }
