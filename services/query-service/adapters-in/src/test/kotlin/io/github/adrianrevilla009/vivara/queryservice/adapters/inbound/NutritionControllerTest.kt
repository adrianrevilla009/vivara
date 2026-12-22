package io.github.adrianrevilla009.vivara.queryservice.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.testing.security.TestTokenIssuer
import io.github.adrianrevilla009.vivara.queryservice.application.ReadNutrition
import io.github.adrianrevilla009.vivara.queryservice.domain.DiaryDay
import io.github.adrianrevilla009.vivara.queryservice.domain.NutrientKey
import io.github.adrianrevilla009.vivara.queryservice.domain.Nutrients
import io.github.adrianrevilla009.vivara.queryservice.domain.Overview
import io.github.adrianrevilla009.vivara.queryservice.domain.Period
import io.github.adrianrevilla009.vivara.queryservice.domain.Target
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import java.math.BigDecimal
import java.time.LocalDate

@SpringBootTest(classes = [NutritionControllerTest.App::class])
@AutoConfigureMockMvc
class NutritionControllerTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
        private val nutrition: ReadNutrition,
    ) {
        @EnableAutoConfiguration(
            exclude = [KafkaAutoConfiguration::class],
            excludeName = ["io.github.adrianrevilla009.vivara.platform.messaging.MessagingAutoConfiguration"],
        )
        @Import(NutritionController::class)
        class App {
            @Bean
            fun nutrition() = mockk<ReadNutrition>()
        }

        private val tenant = TenantId.new()
        private val ana = ActorId.new()

        private fun read(query: String) =
            mvc
                .perform(
                    get(
                        "/v1/nutrition/days?$query",
                    ).header("Authorization", "Bearer ${issuer.token("$tenant", "$ana")}"),
                ).andReturn()
                .response

        @Test
        fun `a week comes with totals, goals and averages`() {
            val monday = LocalDate.of(2026, 11, 30)
            val energy = NutrientKey("energyKcal")
            val day =
                DiaryDay(monday, 1, 2, Nutrients(mapOf(energy to BigDecimal("861.5"))), setOf(NutrientKey("ironMg")))
            val target = Target(monday.plusDays(1), 1, Nutrients(mapOf(energy to BigDecimal("2000"))))
            every {
                nutrition.overview(
                    RequestContext(tenant, Actor.User(ana)),
                    Period(monday, monday.plusDays(6)),
                )
            } returns Overview(listOf(day, day.copy(date = monday.plusDays(1))), listOf(target))

            val facts = """"entries":2,"totals":{"energyKcal":861.5},"incomplete":["ironMg"]"""
            read("from=2026-11-30&to=2026-12-06").contentAsString shouldBe
                """{"days":[{"date":"2026-11-30",$facts,"goal":null},""" +
                """{"date":"2026-12-01",$facts,"goal":{"energyKcal":2000}}],"average":{"energyKcal":861.500},""" +
                """"incomplete":[]}"""
        }

        @ParameterizedTest
        @ValueSource(
            strings = [
                "from=2026-12-06&to=2026-11-30",
                "from=2024-01-01&to=2026-11-30",
                "from=monday&to=2026-11-30",
                "from=+99999-01-01&to=+99999-01-01",
                "from=1999-12-31&to=2000-01-01",
                "from=2026-11-30",
            ],
        )
        fun `a period has to make sense`(query: String) {
            read(query).status shouldBe 400
        }

        @Test
        fun `nobody gets in without a token`() {
            mvc
                .perform(get("/v1/nutrition/days?from=2026-11-30&to=2026-11-30"))
                .andReturn()
                .response.status shouldBe 401
        }

        companion object {
            private val issuer = TestTokenIssuer()

            @JvmStatic
            @DynamicPropertySource
            fun properties(registry: DynamicPropertyRegistry) =
                issuer.register { name, value -> registry.add(name, value) }

            @JvmStatic
            @AfterAll
            fun close() = issuer.close()
        }
    }
