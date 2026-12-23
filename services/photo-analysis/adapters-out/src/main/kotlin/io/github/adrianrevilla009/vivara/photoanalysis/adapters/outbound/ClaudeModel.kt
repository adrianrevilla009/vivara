package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import com.anthropic.client.AnthropicClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.messages.Base64ImageSource
import com.anthropic.models.messages.ContentBlockParam
import com.anthropic.models.messages.ImageBlockParam
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.TextBlockParam
import io.github.adrianrevilla009.vivara.photoanalysis.application.FoodModel
import io.github.adrianrevilla009.vivara.photoanalysis.application.ModelFailure
import io.github.adrianrevilla009.vivara.photoanalysis.application.Question
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Effort
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Kind
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Micros
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Reading
import java.time.Duration
import java.util.Base64

/** Dollars per million tokens are micro-dollars per token. */
data class TokenPrices(
    val input: Int,
    val output: Int,
)

/**
 * Claude through its paid API. Built and tested against a stand-in, and off until the owner
 * decides to pay and to send photos of meals to somebody else (docs/runbooks/food-model.md).
 */
class ClaudeModel(
    private val client: AnthropicClient,
    override val name: String,
    private val prices: TokenPrices,
    private val prompts: Prompts = Prompts(),
) : FoodModel {
    override val price = costOf(MOST_TOKENS_IN, MOST_TOKENS_OUT)

    override fun promptOf(kind: Kind) = prompts.nameOf(kind)

    override fun read(question: Question): Reading {
        val begin = System.nanoTime()
        val answer = ask(question)
        val stop = answer.stopReason().orElse(null)
        val used = answer.usage()
        val cost = costOf(used.inputTokens(), used.outputTokens())
        if (stop != StopReason.END_TURN) {
            throw ModelFailure("Claude stopped with $stop", isTemporary = false, wasAnswered = true, cost = cost)
        }
        val text = answer.content().mapNotNull { it.text().orElse(null)?.text() }.lastOrNull()
        val candidates = prompts.candidatesIn(text.orEmpty(), cost)
        val effort =
            Effort(
                Duration.ofNanos(System.nanoTime() - begin).toMillis(),
                used.inputTokens().toInt(),
                used.outputTokens().toInt(),
                cost,
            )
        return Reading(name, prompts.nameOf(question.kind), candidates, effort)
    }

    private fun costOf(
        tokensIn: Long,
        tokensOut: Long,
    ) = Micros(tokensIn * prices.input + tokensOut * prices.output)

    @Suppress("SwallowedException") // its message may repeat what somebody eats
    private fun ask(question: Question): Message =
        try {
            client.messages().create(requestFor(question))
        } catch (failure: AnthropicServiceException) {
            val status = failure.statusCode()
            throw ModelFailure("Claude answered $status", isTemporary = status >= SERVER_ERROR || status == TOO_MANY)
        } catch (failure: AnthropicIoException) {
            // Perhaps it did, and only the answer was lost.
            throw ModelFailure("Claude does not answer: ${failure.javaClass.simpleName}", cost = price)
        } catch (failure: AnthropicException) {
            throw ModelFailure("Claude could not be asked: ${failure.javaClass.simpleName}")
        }

    private fun requestFor(question: Question): MessageCreateParams {
        val words = ContentBlockParam.ofText(TextBlockParam.builder().text(prompts.wordsOf(question)).build())
        val photo = (question as? Question.OfPhoto)?.let { ContentBlockParam.ofImage(imageOf(it)) }
        return MessageCreateParams
            .builder()
            .model(name)
            .maxTokens(MOST_TOKENS_OUT)
            .system(prompts.textFor(question))
            .outputConfig(
                OutputConfig
                    .builder()
                    .effort(OutputConfig.Effort.LOW)
                    .format(JsonOutputFormat.builder().schema(SCHEMA).build())
                    .build(),
            ).addUserMessageOfContentBlockParams(listOfNotNull(photo, words))
            .build()
    }

    private fun imageOf(question: Question.OfPhoto): ImageBlockParam =
        ImageBlockParam
            .builder()
            .source(
                Base64ImageSource
                    .builder()
                    .mediaType(Base64ImageSource.MediaType.IMAGE_JPEG)
                    .data(Base64.getEncoder().encodeToString(question.photo.jpeg))
                    .build(),
            ).build()

    private companion object {
        /** The prompt, a photo of 768 pixels and some room. */
        const val MOST_TOKENS_IN = 4_000L
        const val MOST_TOKENS_OUT = 4_000L
        const val SERVER_ERROR = 500
        const val TOO_MANY = 429
        val SCHEMA: JsonOutputFormat.Schema =
            JsonOutputFormat.Schema
                .builder()
                .apply { Prompts.SCHEMA.forEach { (key, value) -> putAdditionalProperty(key, JsonValue.from(value)) } }
                .build()
    }
}
