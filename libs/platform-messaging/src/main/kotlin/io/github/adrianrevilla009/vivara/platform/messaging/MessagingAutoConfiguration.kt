package io.github.adrianrevilla009.vivara.platform.messaging

import org.apache.kafka.clients.producer.ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.dao.TransientDataAccessException
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.core.ProducerFactory
import org.springframework.kafka.listener.CommonErrorHandler
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer.HeaderNames.HeadersToAdd
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.transaction.CannotCreateTransactionException
import org.springframework.util.backoff.ExponentialBackOff
import java.time.Duration

/** How often a failing event is retried before it goes to `<topic>-dlt`. */
@ConfigurationProperties("vivara.messaging")
data class MessagingProperties(
    val maxRetries: Long = 5,
    val firstRetryAfter: Duration = Duration.parse("PT0.5S"),
    /** Longest pause while a store is down; such events are retried until it is back. */
    val maxRetryInterval: Duration = Duration.ofMinutes(1),
)

/** Retries with exponential backoff, then moves the message aside so its partition keeps flowing. */
@AutoConfiguration(after = [KafkaAutoConfiguration::class])
@EnableConfigurationProperties(MessagingProperties::class)
class MessagingAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean
    fun deadLetterErrorHandler(
        producers: ProducerFactory<Any, Any>,
        properties: MessagingProperties,
    ): CommonErrorHandler {
        val backOff = ExponentialBackOff(properties.firstRetryAfter.toMillis(), BACKOFF_MULTIPLIER)
        backOff.maxAttempts = properties.maxRetries
        // Listeners take raw bytes, whatever serializer the service configures for its own messages.
        val bytes = mapOf<String, Any>(VALUE_SERIALIZER_CLASS_CONFIG to ByteArraySerializer::class.java)
        val recoverer = DeadLetterPublishingRecoverer(KafkaTemplate(producers, bytes))
        // Messages and stack traces may quote personal data; the exception class is enough.
        recoverer.excludeHeader(HeadersToAdd.EX_MSG, HeadersToAdd.EX_STACKTRACE)
        return DefaultErrorHandler(recoverer, backOff).apply {
            addNotRetryableExceptions(MalformedEventException::class.java)
            // An outage is not the event's fault: wait for the store instead of moving good events aside.
            setBackOffFunction { _, failure -> if (isOutage(failure)) outageBackOff(properties) else null }
        }
    }

    private fun outageBackOff(properties: MessagingProperties) =
        ExponentialBackOff(properties.firstRetryAfter.toMillis(), BACKOFF_MULTIPLIER)
            .apply { maxInterval = properties.maxRetryInterval.toMillis() }

    private fun isOutage(failure: Throwable) =
        generateSequence(failure) { it.cause }.any {
            it is TransientDataAccessException ||
                it is DataAccessResourceFailureException ||
                it is CannotCreateTransactionException
        }

    private companion object {
        const val BACKOFF_MULTIPLIER = 2.0
    }
}
