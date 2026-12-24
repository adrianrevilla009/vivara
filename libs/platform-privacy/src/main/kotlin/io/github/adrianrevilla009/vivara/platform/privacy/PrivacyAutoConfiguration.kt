package io.github.adrianrevilla009.vivara.platform.privacy

import org.apache.kafka.clients.admin.NewTopic
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.kafka.config.TopicBuilder
import org.springframework.web.bind.annotation.RestController

/** Starts the export in a service that declares its [PersonalData]. */
@AutoConfiguration
@ConditionalOnClass(RestController::class)
@ConditionalOnProperty("spring.application.name") // a store under test is no service
@ConditionalOnBean(PersonalData::class)
class ExportAutoConfiguration {
    @Bean
    fun personalDataController(
        @Value("\${spring.application.name}") service: String,
        data: PersonalData,
    ) = PersonalDataController(service, data)
}

/** Starts the erasure in a service that declares its [ErasableData]. */
@AutoConfiguration
@ConditionalOnClass(RestController::class, TopicBuilder::class)
@ConditionalOnProperty("spring.application.name") // a store under test is no service
@ConditionalOnBean(ErasableData::class)
class ErasureAutoConfiguration {
    @Bean
    fun erasureListener(
        @Value("\${spring.application.name}") service: String,
        data: ErasableData,
    ) = ErasureListener(service, data)

    @Bean
    fun erasureTopic() = topic(ErasureListener.TOPIC)

    @Bean
    fun erasureDeadLetters() = topic("${ErasureListener.TOPIC}-dlt")

    @Bean
    fun erasureAnswerTopic() = topic("vivara.${PrivacyMessages.ANSWERS}")

    private fun topic(name: String): NewTopic = TopicBuilder.name(name).partitions(PARTITIONS).build()

    private companion object {
        const val PARTITIONS = 3
    }
}
