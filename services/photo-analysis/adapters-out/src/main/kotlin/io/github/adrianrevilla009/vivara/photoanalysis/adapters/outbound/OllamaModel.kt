package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import io.github.adrianrevilla009.vivara.photoanalysis.application.FoodModel
import io.github.adrianrevilla009.vivara.photoanalysis.application.ModelFailure
import io.github.adrianrevilla009.vivara.photoanalysis.application.Question
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Effort
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Kind
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Micros
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Reading
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import java.net.http.HttpClient
import java.time.Duration
import java.util.Base64

/** An open model on a server of our own ([Ollama](https://docs.ollama.com/api/chat)). Photos stay with us. */
class OllamaModel(
    url: String,
    override val name: String,
    patience: Duration,
    private val prompts: Prompts = Prompts(),
) : FoodModel {
    override val price = Micros.NOTHING

    private val http =
        RestClient
            .builder()
            .baseUrl(url)
            .requestFactory(
                JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build())
                    .apply { setReadTimeout(patience) },
            ).build()

    override fun promptOf(kind: Kind) = prompts.nameOf(kind)

    override fun read(question: Question): Reading {
        val begin = System.nanoTime()
        val answer = ask(question)
        // Cut off, so the end of the list is missing.
        if (answer.path("done_reason").asString("") == "length") {
            throw ModelFailure("The answer is too long", isTemporary = false, wasAnswered = true)
        }
        val candidates = prompts.candidatesIn(answer.path("message").path("content").asString(""))
        val effort =
            Effort(
                Duration.ofNanos(System.nanoTime() - begin).toMillis(),
                answer.path("prompt_eval_count").asInt(0),
                answer.path("eval_count").asInt(0),
                Micros.NOTHING,
            )
        return Reading(name, prompts.nameOf(question.kind), candidates, effort)
    }

    @Suppress("SwallowedException") // its message may repeat what somebody eats
    private fun ask(question: Question): JsonNode =
        try {
            val text =
                http
                    .post()
                    .uri("/api/chat")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(JSON.writeValueAsString(requestFor(question)))
                    .retrieve()
                    .body(String::class.java)
            JSON.readTree(text.orEmpty())
        } catch (failure: JacksonException) {
            throw ModelFailure("That is no server for models: ${failure.javaClass.simpleName}")
        } catch (failure: RestClientResponseException) {
            throw ModelFailure(
                "The model answered ${failure.statusCode}",
                isTemporary = failure.statusCode.is5xxServerError,
            )
        } catch (failure: RestClientException) {
            throw ModelFailure("The model does not answer: ${failure.javaClass.simpleName}")
        }

    private fun requestFor(question: Question): Map<String, Any> {
        val words = mapOf("role" to "user", "content" to prompts.wordsOf(question))
        val images =
            (question as? Question.OfPhoto)
                ?.let { mapOf("images" to listOf(Base64.getEncoder().encodeToString(it.photo.jpeg))) }
                .orEmpty()
        return mapOf(
            "model" to name,
            "messages" to listOf(mapOf("role" to "system", "content" to prompts.textFor(question)), words + images),
            "format" to Prompts.SCHEMA,
            "stream" to false,
            // The same question gets the same answer, as far as a model can.
            "options" to mapOf("temperature" to 0, "seed" to 1, "num_predict" to MOST_TOKENS, "num_ctx" to CONTEXT),
            "keep_alive" to "10m",
        )
    }

    private companion object {
        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(5)
        const val MOST_TOKENS = 700
        const val CONTEXT = 4_096
    }
}
