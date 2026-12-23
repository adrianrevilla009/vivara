package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import com.anthropic.client.okhttp.AnthropicOkHttpClient
import io.github.adrianrevilla009.vivara.photoanalysis.application.FoodModel
import io.github.adrianrevilla009.vivara.photoanalysis.application.ModelFailure
import io.github.adrianrevilla009.vivara.photoanalysis.application.Question
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Reading
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration

enum class Provider { OLLAMA, CLAUDE }

@ConfigurationProperties("vivara.model")
data class ModelProperties(
    val provider: Provider,
    val url: String,
    val name: String,
    /** How long an answer may take. Shorter than the claim of a job (`ReadFood.CLAIM`). */
    val patience: Duration,
    val claude: ClaudeProperties,
) {
    data class ClaudeProperties(
        val apiKey: String,
        val dollarsPerMillionIn: Int,
        val dollarsPerMillionOut: Int,
    ) {
        override fun toString() = "ClaudeProperties($dollarsPerMillionIn, $dollarsPerMillionOut)"
    }
}

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ModelProperties::class)
class ModelConfiguration {
    @Bean
    fun foodModel(properties: ModelProperties): FoodModel =
        LoggedModel(
            when (properties.provider) {
                Provider.OLLAMA -> OllamaModel(properties.url, properties.name, properties.patience)
                Provider.CLAUDE -> claude(properties)
            },
        )

    private fun claude(properties: ModelProperties): ClaudeModel {
        // From the configuration only: a key that happens to lie around must not begin to cost money.
        require(properties.claude.apiKey.isNotBlank()) { "Claude needs an API key (docs/runbooks/food-model.md)" }
        val client =
            AnthropicOkHttpClient
                .builder()
                .apiKey(properties.claude.apiKey)
                .baseUrl(properties.url)
                .timeout(properties.patience)
                // The job is tried again later; a retry here could be paid twice.
                .maxRetries(0)
                .build()
        val prices = TokenPrices(properties.claude.dollarsPerMillionIn, properties.claude.dollarsPerMillionOut)
        return ClaudeModel(client, properties.name, prices)
    }
}

/** Failures end with the person who asked; whoever runs this has to hear of them too. */
class LoggedModel(
    private val model: FoodModel,
) : FoodModel by model {
    override fun read(question: Question): Reading =
        try {
            model.read(question)
        } catch (failure: ModelFailure) {
            LOG.warn("{} did not answer: {}", name, failure.message)
            throw failure
        }

    private companion object {
        val LOG: Logger = LoggerFactory.getLogger(LoggedModel::class.java)
    }
}
