package io.github.adrianrevilla009.vivara.billing.bootstrap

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
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.apache.avro.generic.GenericRecordBuilder
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.ByteArrayDeserializer
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.apache.kafka.common.serialization.StringDeserializer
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
import org.springframework.kafka.core.DefaultKafkaConsumerFactory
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
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** The whole service on real PostgreSQL and Kafka, with the stand-in for Stripe of the local cluster. */
@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class BillingServiceTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val transaction: TenantTransaction,
        private val jdbc: JdbcOperations,
        private val erasure: ErasableData,
        @Qualifier("requestMappingHandlerMapping") private val mappings: RequestMappingHandlerMapping,
    ) {
        private val tenant = UUID.randomUUID().toString()
        private val owner = UUID.randomUUID().toString()
        private val ana = UUID.randomUUID().toString()
        private val kafka =
            KafkaTemplate(
                DefaultKafkaProducerFactory(
                    mapOf<String, Any>("bootstrap.servers" to TestKafka.bootstrapServers),
                    StringSerializer(),
                    ByteArraySerializer(),
                ),
            )

        private fun call(
            method: String,
            path: String,
            body: String? = null,
            person: String = ana,
        ): MockHttpServletResponse {
            val permissions = if (person == owner) listOf("billing:manage", "credits:manage") else emptyList()
            val token = issuer.token(tenant, person, mapOf("perms" to permissions))
            val call =
                request(HttpMethod.valueOf(method), path)
                    .header("Authorization", "Bearer $token")
                    .header("Idempotency-Key", UUID.randomUUID().toString())
            body?.let { call.contentType(MediaType.APPLICATION_JSON).content(it) }
            return mvc.perform(call).andReturn().response
        }

        private fun MockHttpServletResponse.json(): JsonNode = JsonMapper().readTree(contentAsString)

        private fun read(
            path: String,
            person: String = ana,
        ) = call("GET", path, person = person).also { it.status shouldBe 200 }.json()

        private fun manage(
            path: String,
            body: String? = null,
        ) = call("POST", path, body, owner)

        /** Hands over a message as Stripe would, and says what came back. */
        private fun hear(
            event: JsonNode,
            secret: String = if (event.has("account")) StripeFake.ACCOUNTS_SECRET else StripeFake.PLATFORM_SECRET,
            at: Long = Instant.now().epochSecond,
        ): Int {
            val payload = event.toString()
            val call =
                request(HttpMethod.POST, "/v1/stripe-events")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(payload)
                    .header("Stripe-Signature", StripeFake.sign(payload, secret, at))
            return mvc
                .perform(call)
                .andReturn()
                .response.status
        }

        private var heard = stripe.events().size

        /** Everything Stripe had to say since the last time. */
        private fun hearNews(): List<JsonNode> {
            val news = stripe.events().drop(heard)
            heard += news.size
            news.forEach { hear(it) shouldBe 204 }
            return news
        }

        private fun openAccount() {
            val page = manage("/v1/account/onboarding").json()["url"].asString()
            read("/v1/account", owner)["state"].asString() shouldBe "INCOMPLETE"
            stripe.press(page) shouldBe "https://app.test/billing?account=done"
            hearNews()
            read("/v1/account", owner)["state"].asString() shouldBe "READY"
        }

        private fun sell(
            offer: String,
            cents: Int = 5_000,
        ): String {
            val answer = manage("/v1/products", """{"name":"Yoga <3","cents":$cents,"offer":$offer}""")
            answer.status shouldBe 201
            return answer.json()["id"].asString()
        }

        private fun begin(product: String): String {
            val answer = call("POST", "/v1/purchases", """{"productId":"$product"}""")
            answer.status shouldBe 201
            return answer.json()["url"].asString()
        }

        private fun balance() = read("/v1/me/credits")["balance"].asInt()

        private fun buyPack() {
            stripe.press(begin(sell(PACK))) shouldBe "https://app.test/shop?paid=yes"
            hearNews()
            balance() shouldBe 10
        }

        private fun reconcile(): JsonNode {
            // Until now, as the web app asks: what was paid in this very second counts.
            val now = Instant.now()
            val period = """{"from":"${now - Duration.ofDays(1)}","to":"$now"}"""
            return manage("/v1/reconciliations", period).also { it.status shouldBe 200 }.json()
        }

        private fun rows(
            sql: String,
            tenant: String = this.tenant,
        ): List<Map<String, Any?>> = transaction.execute(TenantId.parse(tenant)) { jdbc.queryForList(sql) }

        @Test
        fun `whatever Stripe repeats, a pack is paid once and the books agree`() {
            openAccount()
            val before = heard
            buyPack()

            val news = stripe.events().drop(before)
            repeat(2) { news.reversed().forEach { hear(it) shouldBe 204 } }

            balance() shouldBe 10
            val purchase = read("/v1/purchases", owner)["items"].values().single()
            purchase["state"].asString() shouldBe "PAID"
            read("/v1/me/invoices")["items"].values().single()["cents"].asInt() shouldBe 5_000
            val report = reconcile()
            report["invoices"].asInt() shouldBe 1
            report["cents"].asInt() shouldBe 5_000
            report["repaired"].asInt() shouldBe 0
            report["findings"].size() shouldBe 0

            manage("/v1/purchases/${purchase["id"].asString()}/refund").status shouldBe 204
            balance() shouldBe 0
            manage("/v1/purchases/${purchase["id"].asString()}/refund").status shouldBe 409
            hearNews().map { it["type"].asString() } shouldContainExactly listOf("charge.refunded")
            read("/v1/me/credits")["lines"].values().map { it["kind"].asString() } shouldContainExactly
                listOf("REVOKE", "GRANT")
        }

        @Test
        fun `messages that never came are found by comparing the books`() {
            openAccount()
            val page = begin(sell(PACK))
            stripe.control("pay-silently/${page.substringAfterLast('/')}")
            hearNews().size shouldBe 0
            balance() shouldBe 0

            val report = reconcile()

            report["repaired"].asInt() shouldBe 1
            report["findings"].size() shouldBe 0
            balance() shouldBe 10
            val purchase = read("/v1/purchases", owner)["items"].values().single()
            purchase["refundable"].asBoolean() shouldBe true
            manage("/v1/purchases/${purchase["id"].asString()}/refund").status shouldBe 204
            hearNews()
            balance() shouldBe 0
        }

        @Test
        fun `a refund made at Stripe counts, even when it is heard of first`() {
            openAccount()
            stripe.press(begin(sell(PACK)))
            val news = stripe.events().drop(heard)
            val payment = news.first { it["type"].asString() == "checkout.session.completed" }
            stripe.control("refund/${payment["data"]["object"]["payment_intent"].asString()}")
            val refund = stripe.events().last()
            refund["type"].asString() shouldBe "charge.refunded"

            (listOf(refund) + news).forEach { hear(it) shouldBe 204 }

            balance() shouldBe 0
            read("/v1/purchases", owner)["items"].values().single()["state"].asString() shouldBe "REFUNDED"
        }

        @Test
        fun `messages that come all at once leave the same as one after another`() {
            openAccount()
            stripe.press(begin(sell(PACK)))
            val news = stripe.events().drop(heard)
            val answers =
                Executors.newVirtualThreadPerTaskExecutor().use { all ->
                    all.invokeAll(List(3) { news }.flatten().map { Callable { hear(it) } }).map { it.get() }
                }
            answers.distinct() shouldContainExactly listOf(204)
            balance() shouldBe 10
            reconcile()["findings"].size() shouldBe 0
        }

        @Test
        fun `a tenant that paid two plans keeps one`() {
            fun page() = manage("/v1/plan/changes", """{"plan":"GROWTH"}""").json()["url"].asString()
            val pages = List(2) { page() }
            pages.forEach { stripe.press(it) }
            hearNews()
            val kept = rows("SELECT subscription FROM tenant_plan").single()["subscription"]
            val ended = hearNews().single()
            ended["type"].asString() shouldBe "customer.subscription.deleted"
            (ended["data"]["object"]["id"].asString() == kept) shouldBe false
            rows("SELECT subscription FROM tenant_plan").single()["subscription"] shouldBe kept
        }

        @Test
        fun `a membership brings credits with every month that is paid, until it is over`() {
            openAccount()
            stripe.press(begin(sell("""{"kind":"MEMBERSHIP","credits":8,"validDays":null}""")))
            hearNews()
            balance() shouldBe 8
            val subscription = rows("SELECT subscription FROM membership").single()["subscription"]

            stripe.control("renew/$subscription?fails")
            hearNews()
            balance() shouldBe 8
            val membership = read("/v1/me/memberships")["items"].values().single()
            membership["status"].asString() shouldBe "PAST_DUE"
            read("/v1/me/invoices")["items"].values().map { it["status"].asString() } shouldContainExactlyInAnyOrder
                listOf("PAID", "OPEN")

            stripe.control("renew/$subscription")
            hearNews()
            balance() shouldBe 16

            call("DELETE", "/v1/me/memberships/${membership["id"].asString()}").status shouldBe 204
            stripe.control("renew/$subscription")
            hearNews()
            read("/v1/me/memberships")["items"].values().single()["status"].asString() shouldBe "ENDED"
        }

        @Test
        fun `the comparison reads every page of what Stripe has`() {
            openAccount()
            stripe.press(begin(sell("""{"kind":"MEMBERSHIP","credits":8,"validDays":null}""")))
            hearNews()
            val subscription = rows("SELECT subscription FROM membership").single()["subscription"]
            repeat(100) { stripe.control("renew/$subscription") }

            val report = reconcile()

            report["invoices"].asInt() shouldBe 101
            report["repaired"].asInt() shouldBe 100
            report["findings"].size() shouldBe 0
        }

        @Test
        fun `a tenant tries, pays, switches and ends its plan`() {
            fun choose(plan: String) = manage("/v1/plan/changes", """{"plan":"$plan"}""")

            fun plan() = read("/v1/plan", owner)["plan"].asString()
            plan() shouldBe "STARTER"
            choose("STARTER").status shouldBe 409
            stripe.press(choose("GROWTH").json()["url"].asString()) shouldBe "https://app.test/billing?paid=yes"
            hearNews()
            plan() shouldBe "GROWTH"

            choose("UNLIMITED").json()["url"].isNull shouldBe true
            plan() shouldBe "UNLIMITED"
            hearNews()
            plan() shouldBe "UNLIMITED"
            val subscription = rows("SELECT subscription FROM tenant_plan").single()["subscription"]
            stripe.control("renew/$subscription")
            hearNews()
            read("/v1/plan", owner)["invoices"].values().map { it["cents"].asInt() } shouldContainExactlyInAnyOrder
                listOf(0, 14_900)

            call("DELETE", "/v1/plan", person = owner).status shouldBe 204
            plan() shouldBe "UNLIMITED"
            stripe.control("renew/$subscription")
            hearNews()
            plan() shouldBe "STARTER"

            relay.forward()
            val codec = AvroEventCodec.load("events/subscription-changed/v1")
            published("vivara.billing.subscription.v1", tenant)
                .map { codec.decode(it)["plan"].toString() }
                .distinct() shouldContainExactly listOf("GROWTH", "UNLIMITED", "STARTER")
        }

        private fun ask(
            booking: String,
            action: String,
            credits: Int = 3,
        ) {
            val codec = AvroEventCodec.load("events/credits-requested/v1")
            val event =
                GenericRecordBuilder(codec.schema)
                    .set("bookingId", booking)
                    .set("action", action)
                    .set("personId", ana)
                    .set("credits", credits)
                    .set("occurredAt", 1L)
                    .build()
            announce("vivara.booking.credit-request.v1", booking, "CreditsRequested", codec.encode(event))
        }

        private fun announce(
            topic: String,
            key: String,
            type: String,
            payload: ByteArray,
        ) {
            val record = ProducerRecord(topic, key, payload)
            mapOf("id" to UUID.randomUUID().toString(), "tenant_id" to tenant, "type" to type)
                .forEach { (name, value) -> record.headers().add(name, value.toByteArray()) }
            kafka.send(record).get()
        }

        /** What this service said about [key], from the beginning. */
        private fun published(
            topic: String,
            key: String,
        ): List<ByteArray> {
            val settings =
                mapOf<String, Any>("bootstrap.servers" to TestKafka.bootstrapServers, "auto.offset.reset" to "earliest")
            val factory = DefaultKafkaConsumerFactory(settings, StringDeserializer(), ByteArrayDeserializer())
            return factory.createConsumer("test-${UUID.randomUUID()}", null).use { consumer ->
                consumer.subscribe(listOf(topic))
                consumer
                    .poll(Duration.ofSeconds(10))
                    .records(topic)
                    .filter { it.key() == key }
                    .map { it.value() }
            }
        }

        private fun eventually(check: () -> Unit) = await.atMost(Duration.ofSeconds(30)).untilAsserted(check)

        private fun give(credits: Int) =
            manage("/v1/people/$ana/credits", """{"credits":$credits,"validDays":30}""").status shouldBe 204

        @Test
        fun `a booking is paid and paid back once, whatever is repeated`() {
            give(5)
            val booking = UUID.randomUUID().toString()
            val dear = UUID.randomUUID().toString()
            repeat(2) { ask(booking, "PAY") }
            eventually { balance() shouldBe 2 }
            ask(dear, "PAY")
            eventually { rows("SELECT state FROM booking_payment").size shouldBe 2 }
            repeat(2) { ask(booking, "RELEASE") }
            eventually { balance() shouldBe 5 }
            relay.forward()
            val codec = AvroEventCodec.load("events/credits-answered/v1")

            fun answers(booking: String) =
                published("vivara.billing.credit-answer.v1", booking).map { codec.decode(it)["paid"] }
            answers(booking) shouldContainExactly listOf(true, true)
            answers(dear) shouldContainExactly listOf(false)
        }

        @Test
        fun `who leaves the tenant stops paying it`() {
            openAccount()
            stripe.press(begin(sell("""{"kind":"MEMBERSHIP","credits":null,"validDays":null}""")))
            hearNews()
            read("/v1/me/credits")["unlimited"].asBoolean() shouldBe true
            val codec = AvroEventCodec.load("events/membership-changed/v1")
            val event =
                GenericRecordBuilder(codec.schema)
                    .set("memberId", UUID.randomUUID().toString())
                    .set("personId", ana)
                    .set("change", "REMOVED")
                    .set("role", "CUSTOMER")
                    .set("occurredAt", Instant.now().toEpochMilli() + 1)
                    .build()

            announce("vivara.tenant.membership.v1", ana, "MembershipChanged", codec.encode(event))

            eventually { read("/v1/me/memberships")["items"].values().single()["ending"].asBoolean() shouldBe true }
            hearNews().single()["data"]["object"]["cancel_at_period_end"].asBoolean() shouldBe true
        }

        @Test
        fun `who is erased stops paying`() {
            openAccount()
            stripe.press(begin(sell("""{"kind":"MEMBERSHIP","credits":null,"validDays":null}""")))
            hearNews()

            val wish = ErasureAnswer(UUID.randomUUID(), ActorId.parse(ana), "billing", 1)
            erasure.erase(wish.person, PrivacyMessages.answer(UUID.randomUUID(), wish, Instant.now()))

            hearNews().single()["type"].asString() shouldBe "customer.subscription.deleted"
        }

        @Test
        fun `only what Stripe signed just now is read`() {
            openAccount()
            val page = begin(sell(PACK))
            stripe.press(page)
            val paid = stripe.events().last { it["type"].asString() == "invoice.paid" }

            hear(paid, secret = "whsec_guess") shouldBe 400
            hear(paid, at = Instant.now().epochSecond - 600) shouldBe 400
            // An endpoint for the platform says nothing about accounts of tenants.
            hear(paid, secret = StripeFake.PLATFORM_SECRET) shouldBe 400
            balance() shouldBe 0
            hear(paid) shouldBe 204
            balance() shouldBe 10
        }

        @Test
        fun `the ledger cannot be changed and another tenant sees nothing`() {
            openAccount()
            buyPack()
            stripe.press(begin(sell("""{"kind":"MEMBERSHIP","credits":8,"validDays":null}""")))
            stripe.press(manage("/v1/plan/changes", """{"plan":"GROWTH"}""").json()["url"].asString())
            hearNews()
            ask(UUID.randomUUID().toString(), "PAY")
            eventually { rows("SELECT state FROM booking_payment").size shouldBe 1 }
            runCatching { rows("UPDATE credit_entry SET credits = 100 RETURNING 1") }.isFailure shouldBe true
            runCatching { rows("DELETE FROM credit_entry RETURNING 1") }.isFailure shouldBe true
            val tables =
                listOf(
                    "product",
                    "account",
                    "purchase",
                    "membership",
                    "invoice",
                    "credit_lot",
                    "credit_entry",
                    "booking_payment",
                    "tenant_plan",
                    "provider_message",
                )
            val query = tables.joinToString(" UNION ALL ") { "SELECT count(*) AS n FROM $it" }
            rows(query).none { it["n"] == 0L } shouldBe true
            rows(query, TenantId.new().toString()).all { it["n"] == 0L } shouldBe true
        }

        @Test
        fun `without permission nobody touches money`() {
            listOf("GET /v1/account", "GET /v1/plan", "GET /v1/purchases", "GET /v1/people/$owner/credits").forEach {
                val (method, path) = it.split(" ")
                call(method, path).status shouldBe 403
            }
            mvc
                .perform(request(HttpMethod.GET, "/v1/shop"))
                .andReturn()
                .response.status shouldBe 401
        }

        @Test
        fun `the service offers exactly the operations of its contract`() {
            val paths =
                FileSystemResource("../../../contracts/openapi/billing/v1.yaml")
                    .inputStream
                    .use { Yaml().load<Map<String, Map<String, Map<String, Any>>>>(it) }["paths"]
                    .orEmpty()
            val documented =
                paths.flatMap { (path, operations) ->
                    operations.map { (method, operation) ->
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
            offered shouldContainExactlyInAnyOrder documented
        }

        private companion object {
            const val PACK = """{"kind":"PACK","credits":10,"validDays":90}"""
            private val issuer = TestTokenIssuer()
            private val relay = OutboxRelay()
            private val stripe = StripeFake()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) {
                listOf(TestPostgres::register, TestKafka::register, issuer::register)
                    .forEach { register -> register { name, value -> registry.add(name, value) } }
                registry.add("STRIPE_API_KEY") { "sk_test_fake" }
                registry.add("STRIPE_API_BASE") { stripe.url }
                registry.add("STRIPE_PLATFORM_SECRET") { StripeFake.PLATFORM_SECRET }
                registry.add("STRIPE_ACCOUNTS_SECRET") { StripeFake.ACCOUNTS_SECRET }
                registry.add("APP_URL") { "https://app.test" }
            }

            @JvmStatic
            @AfterAll
            fun close() {
                issuer.close()
                relay.close()
                stripe.close()
            }
        }
    }
