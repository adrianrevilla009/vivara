package io.github.adrianrevilla009.vivara.booking.bootstrap

import io.github.adrianrevilla009.vivara.booking.application.BookClasses
import io.github.adrianrevilla009.vivara.booking.application.PlanClasses
import io.github.adrianrevilla009.vivara.booking.application.Work
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.messaging.AvroEventCodec
import io.github.adrianrevilla009.vivara.platform.persistence.TenantTransaction
import io.github.adrianrevilla009.vivara.platform.privacy.ErasableData
import io.github.adrianrevilla009.vivara.platform.privacy.ErasureAnswer
import io.github.adrianrevilla009.vivara.platform.privacy.PrivacyMessages
import io.github.adrianrevilla009.vivara.platform.security.OpenToKeys
import io.github.adrianrevilla009.vivara.platform.testing.containers.OutboxRelay
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestKafka
import io.github.adrianrevilla009.vivara.platform.testing.containers.TestPostgres
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.apache.kafka.common.serialization.StringSerializer
import org.awaitility.kotlin.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.core.io.FileSystemResource
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import org.yaml.snakeyaml.Yaml
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** The whole service on real PostgreSQL and Kafka; [OutboxRelay] stands in for Debezium. */
@Suppress("LongParameterList") // what the test looks at
@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class BookingServiceTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val work: Work,
        private val plan: PlanClasses,
        private val transaction: TenantTransaction,
        private val jdbc: JdbcOperations,
        private val book: BookClasses,
        private val erasure: ErasableData,
        @Qualifier("requestMappingHandlerMapping") private val mappings: RequestMappingHandlerMapping,
    ) {
        private val tenant = UUID.randomUUID().toString()
        private val staff = UUID.randomUUID().toString()
        private val kafka =
            KafkaTemplate(
                DefaultKafkaProducerFactory(
                    mapOf<String, Any>("bootstrap.servers" to TestKafka.bootstrapServers),
                    StringSerializer(),
                    ByteArraySerializer(),
                ),
            )
        private val tomorrow = LocalDate.now(ZoneId.of(ZONE)).plusDays(1)

        private fun call(
            method: String,
            path: String,
            body: String? = null,
            person: String = staff,
            tenant: String = this.tenant,
            claims: Map<String, Any> = emptyMap(),
        ): MockHttpServletResponse {
            val perms = if (person == staff) listOf("classes:manage", "bookings:manage") else emptyList()
            val token = issuer.token(tenant, person, mapOf("perms" to perms) + claims)
            val call =
                request(HttpMethod.valueOf(method), path)
                    .header("Authorization", "Bearer $token")
                    .header("Idempotency-Key", UUID.randomUUID().toString())
            body?.let { call.contentType(MediaType.APPLICATION_JSON).content(it) }
            return mvc.perform(call).andReturn().response
        }

        private fun MockHttpServletResponse.json(): JsonNode = JsonMapper().readTree(contentAsString)

        private fun created(
            path: String,
            body: String? = null,
            person: String = staff,
        ): String {
            val answer = call("POST", path, body, person)
            check(answer.status == 201) { "${answer.status} ${answer.contentAsString}" }
            return answer.json()["id"].asString()
        }

        private fun room(): String {
            val location = created("/v1/locations", """{"name":"Centro","timeZone":"$ZONE"}""")
            return created("/v1/locations/$location/rooms", """{"name":"Sala","capacity":50}""")
        }

        private fun type(
            capacity: Int,
            waitlist: Int,
            credits: Int = 0,
        ) = created(
            "/v1/class-types",
            """{"name":"Yoga","minutes":60,"capacity":$capacity,"waitlist":$waitlist,""" +
                """"opensHoursBefore":168,"cancelHoursBefore":1,"credits":$credits}""",
        )

        private fun yoga(
            capacity: Int,
            waitlist: Int = 5,
            hour: Int = 23,
            credits: Int = 0,
        ) = created(
            "/v1/classes",
            """{"typeId":"${type(
                capacity,
                waitlist,
                credits,
            )}","roomId":"${room()}","date":"$tomorrow","time":"$hour:00",
                "instructor":{"personId":"$staff","name":"Eva"}}""",
        )

        private fun somebody() = UUID.randomUUID().toString()

        private fun statuses(session: String) =
            call("GET", "/v1/classes/$session/list").json()["items"].values().map { it["status"].asString() }

        @Test
        fun `two hundred requests at once never fill more seats than there are`() {
            val session = yoga(capacity = 12, waitlist = 20)

            val answers =
                Executors.newFixedThreadPool(32).use { pool ->
                    pool
                        .invokeAll(
                            List(200) { Callable { call("POST", "/v1/classes/$session/bookings", null, somebody()) } },
                        ).map { it.get().status }
                }

            answers.groupingBy { it }.eachCount() shouldBe mapOf(201 to 32, 409 to 168)
            statuses(session).groupingBy { it }.eachCount() shouldBe mapOf("BOOKED" to 12, "WAITING" to 20)
        }

        @Test
        fun `cancelling and booking at once keeps every seat with one person`() {
            val session = yoga(capacity = 5, waitlist = 50)
            val people = List(20) { somebody() }
            val bookings = people.associateWith { created("/v1/classes/$session/bookings", person = it) }

            Executors.newFixedThreadPool(16).use { pool ->
                val leaving =
                    people
                        .take(
                            10,
                        ).map { Callable { call("DELETE", "/v1/bookings/${bookings[it]}", null, it) } }
                val coming = List(10) { Callable { call("POST", "/v1/classes/$session/bookings", null, somebody()) } }
                pool.invokeAll((leaving + coming).shuffled()).map { it.get().status }.toSet() shouldBe setOf(201, 204)
            }

            val statuses = statuses(session).groupingBy { it }.eachCount()
            statuses shouldBe mapOf("BOOKED" to 5, "WAITING" to 15, "CANCELLED" to 10)
        }

        @Test
        fun `one person who books many classes at once keeps to the limit`() {
            val classes = List(8) { yoga(capacity = 5, hour = 15 + it) }
            call("PUT", "/v1/policy", """{"mostUpcoming":2,"strikes":0}""").status shouldBe 204
            val ana = somebody()

            val answers =
                Executors.newFixedThreadPool(8).use { pool ->
                    pool
                        .invokeAll(classes.map { Callable { call("POST", "/v1/classes/$it/bookings", null, ana) } })
                        .map { it.get().status }
                }

            answers.groupingBy { it }.eachCount() shouldBe mapOf(201 to 2, 409 to 6)
        }

        @Test
        fun `a booking is announced and the next in line moves up`() {
            val session = yoga(capacity = 1)
            val (ana, ben, cleo) = List(3) { somebody() }
            val hers = created("/v1/classes/$session/bookings", person = ana)
            created("/v1/classes/$session/bookings", person = ben)
            created("/v1/classes/$session/bookings", person = cleo)
            relay.forward()

            call("DELETE", "/v1/bookings/$hers", null, ana).status shouldBe 204

            relay.forward() shouldBe 2
            val mine = call("GET", "/v1/bookings", null, ben).json()["items"].values().single()
            mine["booking"]["status"].asString() shouldBe "BOOKED"
            mine["taken"].asInt() shouldBe 1
            call("GET", "/v1/bookings/calendar", null, ben).contentAsString.lines() shouldContain "SUMMARY:Yoga"
        }

        /** What billing would say. */
        private fun answer(
            booking: String,
            paid: Boolean,
        ) {
            val codec = AvroEventCodec.load("events/credits-answered/v1")
            val event =
                GenericRecordBuilder(codec.schema)
                    .set("bookingId", booking)
                    .set("paid", paid)
                    .set("occurredAt", 1L)
                    .build()
            val record = ProducerRecord("vivara.billing.credit-answer.v1", booking, codec.encode(event))
            mapOf("id" to somebody(), "tenant_id" to tenant, "type" to "CreditsAnswered")
                .forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }
            kafka.send(record).get()
        }

        @Test
        fun `whoever cannot pay makes room, and no seat is ever sold twice`() {
            val session = yoga(capacity = 5, waitlist = 50, credits = 2)
            val people = List(20) { somebody() }
            val bookings = people.map { created("/v1/classes/$session/bookings", person = it) }
            statuses(session).groupingBy { it }.eachCount() shouldBe mapOf("PAYING" to 5, "WAITING" to 15)

            // Every second one has no credits; everything is answered twice.
            bookings.forEachIndexed { index, booking ->
                await
                    .atMost(
                        Duration.ofSeconds(30),
                    ).until { status(session, index) != "WAITING" || booked(session) == 5 }
                repeat(2) { answer(booking, paid = index % 2 == 1) }
            }

            await.atMost(Duration.ofSeconds(30)).untilAsserted {
                statuses(session).groupingBy { it }.eachCount() shouldBe
                    mapOf("DECLINED" to 5, "BOOKED" to 5, "WAITING" to 10)
            }
        }

        @Test
        fun `payments, cancellations and new bookings at once leave every seat with one person`() {
            val session = yoga(capacity = 5, waitlist = 50, credits = 2)
            val people = List(15) { somebody() }
            val bookings = people.map { created("/v1/classes/$session/bookings", person = it) }

            Executors.newFixedThreadPool(16).use { pool ->
                val leaving =
                    List(5) { Callable<Any> { call("DELETE", "/v1/bookings/${bookings[it]}", null, people[it]) } }
                val coming =
                    List(5) { Callable<Any> { call("POST", "/v1/classes/$session/bookings", null, somebody()) } }
                val paying = bookings.map { Callable<Any> { answer(it, paid = true) } }
                pool.invokeAll((leaving + coming + paying).shuffled()).forEach { it.get() }
            }

            statuses(session).count { it == "CANCELLED" } shouldBe 5
            await.atMost(Duration.ofSeconds(30)).untilAsserted {
                val now = statuses(session)
                now.count { it == "PAYING" || it == "BOOKED" } shouldBe 5
                now.zip(bookings).filter { it.first == "PAYING" }.forEach { answer(it.second, paid = true) }
                now.count { it == "BOOKED" } shouldBe 5
            }
        }

        private fun status(
            session: String,
            index: Int,
        ) = statuses(session)[index]

        private fun booked(session: String) = statuses(session).count { it == "BOOKED" }

        @Test
        fun `a weekly class fills four weeks once and can be ended`() {
            val body =
                """{"typeId":"${type(5, 0)}","roomId":"${room()}","day":"${tomorrow.dayOfWeek}","time":"23:00",
                    "from":"$tomorrow"}"""
            val weekly = created("/v1/weekly-classes", body)
            call("POST", "/v1/weekly-classes", body).json()["code"].asString() shouldBe "booking.clash"

            work.tenantsWithWeeklyClasses() shouldContain TenantId.parse(tenant)
            plan.planAhead(TenantId.parse(tenant))

            coming() shouldHaveSize 5
            call("GET", "/v1/weekly-classes").json()["items"].values() shouldHaveSize 1
            call("PUT", "/v1/locations/${location()}/closed-days/$tomorrow").status shouldBe 204
            coming() shouldHaveSize 4
            call("DELETE", "/v1/weekly-classes/$weekly").status shouldBe 204
            coming().shouldBeEmpty()
        }

        private fun location() =
            call("GET", "/v1/locations")
                .json()["items"]
                .values()
                .single()["id"]
                .asString()

        private fun secondRoom() = created("/v1/locations/${location()}/rooms", """{"name":"Patio","capacity":9}""")

        private fun coming(): List<JsonNode> {
            val from = Instant.now()
            val to = from + Duration.ofDays(31)
            return call("GET", "/v1/classes?from=$from&to=$to")
                .json()["items"]
                .values()
                .filter { it["status"].asString() == "SCHEDULED" }
        }

        @Test
        fun `another tenant sees nothing, in the API and in the tables`() {
            val session = yoga(capacity = 1)
            created("/v1/classes/$session/bookings", person = somebody())
            val stranger = somebody()
            call("PUT", "/v1/policy", """{"mostUpcoming":1,"strikes":0}""").status shouldBe 204
            call("PUT", "/v1/locations/${location()}/closed-days/2099-01-01").status shouldBe 204
            created(
                "/v1/weekly-classes",
                """{"typeId":"${type(5, 0)}","roomId":"${secondRoom()}","day":"MONDAY","time":"10:00",
                    "from":"$tomorrow"}""",
            )
            book.follow(TenantId.parse(tenant), ActorId.new(), here = true, Instant.now())

            call("GET", "/v1/classes/$session", tenant = stranger).status shouldBe 404
            call("POST", "/v1/classes/$session/bookings", tenant = stranger).status shouldBe 404
            call("GET", "/v1/classes/$session/list", tenant = stranger).status shouldBe 404
            call("GET", "/v1/locations", tenant = stranger).json()["items"].values().shouldBeEmpty()

            fun rows(tenant: String) =
                transaction.execute(TenantId.parse(tenant)) {
                    listOf(
                        "location",
                        "room",
                        "class_type",
                        "session",
                        "booking",
                        "policy",
                        "closed_day",
                        "weekly_class",
                        "member",
                    ).map { checkNotNull(jdbc.queryForObject("SELECT count(*) FROM $it", Int::class.java)) }
                }
            rows(tenant).none { it == 0 } shouldBe true
            rows(stranger).all { it == 0 } shouldBe true
        }

        @Test
        fun `staff check people in, close the list and change the rules`() {
            val session = yoga(capacity = 2)
            val ana = somebody()
            created("/v1/classes/$session/list", """{"personId":"$ana"}""")
            val code = call("GET", "/v1/bookings", null, ana).json()["items"][0]["booking"]["code"].asString()

            // The class is tomorrow.
            call("POST", "/v1/check-ins", """{"code":"$code"}""").json()["code"].asString() shouldBe
                "booking.too-early"
            call("POST", "/v1/classes/$session/completion").status shouldBe 409
            call("PUT", "/v1/policy", """{"mostUpcoming":1,"strikes":0}""").status shouldBe 204
            call("GET", "/v1/policy").contentAsString shouldBe """{"mostUpcoming":1,"strikes":0}"""
            call("POST", "/v1/classes/$session/cancellation").status shouldBe 204
            statuses(session) shouldContainExactly listOf("CANCELLED")
        }

        @Test
        fun `whoever leaves the tenant loses their seats`() {
            val session = yoga(capacity = 1)
            val ana = somebody()
            created("/v1/classes/$session/bookings", person = ana)
            val codec = AvroEventCodec.load("events/membership-changed/v1")
            val left =
                GenericRecordBuilder(codec.schema)
                    .set("memberId", somebody())
                    .set("personId", ana)
                    .set("change", "REMOVED")
                    .set("role", "CLIENT")
                    .set("occurredAt", System.currentTimeMillis())
                    .build()
            val record = ProducerRecord("vivara.tenant.membership.v1", ana, codec.encode(left))
            mapOf("id" to somebody(), "tenant_id" to tenant, "type" to "MembershipChanged")
                .forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }

            val settings = mapOf<String, Any>("bootstrap.servers" to TestKafka.bootstrapServers)
            KafkaTemplate(
                DefaultKafkaProducerFactory(settings, StringSerializer(), ByteArraySerializer()),
            ).send(record).get()

            await.atMost(Duration.ofSeconds(30)).untilAsserted {
                statuses(session) shouldContainExactly listOf("CANCELLED")
            }
        }

        @Test
        fun `the seat of somebody who is erased goes to the next in line`() {
            val session = yoga(capacity = 1)
            val (ana, ben) = List(2) { somebody() }
            listOf(ana, ben).forEach { created("/v1/classes/$session/bookings", person = it) }
            statuses(session) shouldContainExactlyInAnyOrder listOf("BOOKED", "WAITING")

            val wish = ErasureAnswer(UUID.randomUUID(), ActorId.parse(ana), "booking", 1)
            erasure.erase(wish.person, PrivacyMessages.answer(UUID.randomUUID(), wish, Instant.now()))

            statuses(session) shouldContainExactly listOf("BOOKED")
            val coming = call("GET", "/v1/bookings", person = ben).json()["items"].values().single()
            coming["booking"]["status"].asString() shouldBe "BOOKED"
        }

        @Test
        fun `a program with a key works the front desk, but books nothing for itself`() {
            val key =
                mapOf("key_of" to tenant, "key_id" to "${UUID.randomUUID()}", "perms" to listOf("bookings:manage"))

            fun asKey(
                method: String,
                path: String,
                body: String? = null,
            ) = call(method, path, body, somebody(), claims = key)
            val id = yoga(capacity = 5)
            val leo = somebody()

            asKey("GET", "/v1/classes?from=${tomorrow}T00:00:00Z&to=${tomorrow.plusDays(1)}T00:00:00Z").status shouldBe
                200
            asKey("POST", "/v1/classes/$id/list", """{"personId":"$leo"}""").status shouldBe 201
            (leo in asKey("GET", "/v1/classes/$id/list").contentAsString) shouldBe true
            asKey("POST", "/v1/locations", """{"name":"Sur","timeZone":"$ZONE"}""").status shouldBe 403
            asKey("POST", "/v1/classes/$id/bookings").status shouldBe 403
            asKey("GET", "/v1/bookings").status shouldBe 403
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val paths =
                FileSystemResource("../../../contracts/openapi/booking/v1.yaml")
                    .inputStream
                    .use { Yaml().load<Map<String, Map<String, Map<String, Any>>>>(it) }["paths"]
                    .orEmpty()
            val documented =
                paths.flatMap { (path, operations) ->
                    operations.filterKeys { it in METHODS }.map { (method, operation) ->
                        "${method.uppercase()} $path" +
                            if ((operation as Map<*, *>)["x-api-key"] == true) " for keys" else ""
                    }
                }
            val offered =
                mappings.handlerMethods
                    .filterValues { it.beanType.packageName.startsWith("io.github.adrianrevilla009.vivara") }
                    .flatMap { (info, handler) ->
                        val keys = if (handler.hasMethodAnnotation(OpenToKeys::class.java)) " for keys" else ""
                        info.methodsCondition.methods.flatMap { m -> info.patternValues.map { "$m $it$keys" } }
                    }

            offered.sorted() shouldBe documented.sorted()
        }

        companion object {
            private const val ZONE = "Europe/Madrid"
            private val METHODS = setOf("get", "post", "put", "patch", "delete")
            private val issuer = TestTokenIssuer()
            private val relay = OutboxRelay()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                listOf(TestPostgres::register, TestKafka::register, issuer::register).forEach { register ->
                    register { name, value -> registry.add(name, value) }
                }
            }

            @JvmStatic
            @AfterAll
            fun close() {
                relay.close()
                issuer.close()
            }
        }
    }
