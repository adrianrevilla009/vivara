package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import com.sun.net.httpserver.HttpServer
import io.github.adrianrevilla009.vivara.photoanalysis.application.FoodModel
import io.github.adrianrevilla009.vivara.photoanalysis.application.ModelFailure
import io.github.adrianrevilla009.vivara.photoanalysis.application.Photo
import io.github.adrianrevilla009.vivara.photoanalysis.application.Question
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Candidate
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Confidence
import io.github.adrianrevilla009.vivara.photoanalysis.domain.FoodName
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Grams
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Kind
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Language
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Micros
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Sentence
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.InetSocketAddress
import java.time.Duration

/** Both models against a server that answers as theirs does. */
class ModelsTest {
    private val json = JsonMapper()
    private var status = 200
    private var answer = ""
    private val asked = mutableListOf<Pair<String, JsonNode>>()
    private val server =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                val key = exchange.requestHeaders.getFirst("Authorization")?.removePrefix("Bearer ")
                asked += "${exchange.requestURI} $key" to json.readTree(exchange.requestBody.readAllBytes())
                val body = answer.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(status, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            start()
        }
    private val url = "http://127.0.0.1:${server.address.port}"

    private val photo = Question.OfPhoto(Photo(byteArrayOf(1, 2, 3)), Language.SPANISH)
    private val egg = Candidate(FoodName.of("Egg")!!, Grams(60), Confidence(90))
    private val sentence = Question.OfSentence(Sentence.of("no \"egg\"")!!, listOf(egg), Language.ENGLISH)

    @AfterEach
    fun close() = server.stop(0)

    private fun model(
        provider: Provider,
        key: String = "a-key",
    ): FoodModel {
        val claude = ModelProperties.ClaudeProperties(key, 4, 20)
        return ModelConfiguration().foodModel(ModelProperties(provider, url, "a-model", Duration.ofSeconds(5), claude))
    }

    private fun ollama(
        content: String,
        reason: String = "stop",
    ) {
        answer =
            """{"message":{"role":"assistant","content":${json.writeValueAsString(content)}},""" +
            """"done_reason":"$reason","prompt_eval_count":700,"eval_count":40}"""
    }

    private fun claude(
        text: String,
        stop: String = "end_turn",
    ) {
        answer =
            """{"id":"msg_1","type":"message","role":"assistant","model":"a-model","stop_reason":"$stop",""" +
            """"stop_sequence":null,"content":[{"type":"text","text":${json.writeValueAsString(text)}}],""" +
            """"usage":{"input_tokens":1000,"output_tokens":50}}"""
    }

    private fun failureOf(
        model: FoodModel,
        question: Question = photo,
    ) = shouldThrow<ModelFailure> { model.read(question) }

    @Test
    fun `Ollama is asked about a photo`() {
        ollama("""{"foods":[{"name":"Egg","grams":60,"confidence":90}]}""")

        val reading = model(Provider.OLLAMA).read(photo)

        reading.candidates shouldContainExactly listOf(egg)
        reading.run { listOf(model, prompt) } shouldBe listOf("a-model", "food-photo/v1")
        reading.effort.run { Triple(tokensIn, tokensOut, cost) } shouldBe Triple(700, 40, Micros.NOTHING)
        val (path, request) = asked.single()
        path shouldBe "/api/chat null"
        request["messages"][0]["content"].asString().run {
            this shouldContain "in Spanish"
            this shouldNotContain "{{"
        }
        request["messages"][1]["images"][0].asString() shouldBe "AQID"
        request["format"]["required"][0].asString() shouldBe "foods"
        request["stream"].asBoolean() shouldBe false
    }

    @Test
    fun `words of people are data beside the prompt`() {
        ollama("""{"foods":[]}""")

        model(Provider.OLLAMA).read(sentence).run {
            candidates shouldBe emptyList()
            prompt shouldBe "food-sentence/v1"
        }

        val messages = asked.single().second["messages"]
        messages[0]["content"].asString() shouldNotContain "no \"egg\""
        json.readTree(messages[1]["content"].asString()).run {
            this["words"].asString() shouldBe "no \"egg\""
            this["before"][0]["name"].asString() shouldBe "Egg"
        }
    }

    @Test
    fun `what a model overdoes is dropped`() {
        val foods =
            listOf(
                """{"name":"Egg","grams":59.7,"confidence":130}""",
                """{"name":"egg","grams":10,"confidence":1}""",
                """{"name":"","grams":10,"confidence":1}""",
                """{"name":"Air","grams":0,"confidence":1}""",
                """{"grams":7}""",
                """{"name":"Tea","grams":200}""",
            ) + (1..20).map { """{"name":"Food $it","grams":1,"confidence":1}""" }
        ollama("""{"foods":$foods}""")

        val candidates = model(Provider.OLLAMA).read(photo).candidates

        candidates.size shouldBe 12
        candidates.take(2) shouldContainExactly
            listOf(
                Candidate(FoodName.of("Tea")!!, Grams(200), Confidence(0)),
                egg.copy(grams = Grams(59), confidence = Confidence(100)),
            )
    }

    @Test
    fun `Ollama in trouble may answer later, a wrong question never`() {
        val model = model(Provider.OLLAMA)
        ollama("""{"foods":[{"na""", "length")
        failureOf(model).run { isTemporary to wasAnswered } shouldBe (false to true)
        listOf("no json", "{}", """{"foods":"none"}""").forEach {
            ollama(it)
            failureOf(model).run { isTemporary to wasAnswered } shouldBe (true to true)
        }
        answer = "<html>no server for models</html>"
        failureOf(model).run { isTemporary to wasAnswered } shouldBe (true to false)
        status = 503
        failureOf(model).isTemporary shouldBe true
        status = 404
        failureOf(model).isTemporary shouldBe false
        server.stop(0)
        failureOf(model).isTemporary shouldBe true
    }

    @Test
    fun `Claude is asked, and what that costs is known`() {
        claude("""{"foods":[{"name":"Egg","grams":60,"confidence":90}]}""")
        val model = model(Provider.CLAUDE)

        val reading = model.read(photo)

        reading.candidates shouldContainExactly listOf(egg)
        reading.effort.cost shouldBe Micros(1000L * 4 + 50 * 20)
        model.price shouldBe Micros(4000L * 4 + 4000 * 20)
        model.promptOf(Kind.PHOTO) shouldBe "food-photo/v1"
        val (path, request) = asked.single()
        path shouldBe "/v1/messages a-key"
        request["model"].asString() shouldBe "a-model"
        request["system"].asString() shouldContain "in Spanish"
        request["messages"][0]["content"][0]["source"]["data"].asString() shouldBe "AQID"
        request["output_config"]["format"]["schema"]["required"][0].asString() shouldBe "foods"
    }

    @Test
    fun `Claude may refuse for good, or be busy`() {
        val model = model(Provider.CLAUDE)
        val paid = Micros(1000L * 4 + 50 * 20)
        listOf("refusal", "max_tokens").forEach {
            claude("""{"foods":[""", it)
            failureOf(model).run { Triple(isTemporary, wasAnswered, cost) } shouldBe Triple(false, true, paid)
        }
        claude("no json")
        failureOf(model).run { Triple(isTemporary, wasAnswered, cost) } shouldBe Triple(true, true, paid)
        answer = """{"type":"error","error":{"type":"some_error","message":"Egg"}}"""
        listOf(429 to true, 529 to true, 500 to true, 400 to false, 401 to false).forEach { (code, isTemporary) ->
            status = code
            failureOf(model, sentence).run {
                this.isTemporary shouldBe isTemporary
                cost shouldBe Micros.NOTHING
                // What ends in the log must not tell what somebody eats.
                "$message" shouldNotContain "Egg"
            }
        }
        val before = asked.size
        failureOf(model)
        asked.size shouldBe before + 1
        server.stop(0)
        // Nobody knows whether it was answered, so it counts as the dearest answer.
        failureOf(model).run { isTemporary to cost } shouldBe (true to model.price)
    }

    @Test
    fun `Claude is never asked by accident, and its key stays out of the log`() {
        shouldThrow<IllegalArgumentException> { model(Provider.CLAUDE, key = " ") }
        "${ModelProperties.ClaudeProperties("a-key", 1, 5)}" shouldNotContain "a-key"
    }
}
