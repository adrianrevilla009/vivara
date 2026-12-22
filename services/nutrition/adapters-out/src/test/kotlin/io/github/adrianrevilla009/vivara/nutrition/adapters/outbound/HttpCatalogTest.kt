package io.github.adrianrevilla009.vivara.nutrition.adapters.outbound

import com.sun.net.httpserver.HttpServer
import io.github.adrianrevilla009.vivara.nutrition.domain.FoodId
import io.github.adrianrevilla009.vivara.nutrition.domain.Measure
import io.github.adrianrevilla009.vivara.nutrition.domain.NutrientKey
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.security.authentication.TestingAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.core.OAuth2AccessToken
import org.springframework.security.oauth2.core.OAuth2AccessToken.TokenType
import java.math.BigDecimal
import java.net.InetSocketAddress
import java.time.Instant

class HttpCatalogTest {
    private val id = FoodId.parse("0195d3a0-0000-7000-8000-000000000001")
    private var answer = 200 to FOOD
    private val asked = mutableListOf<String>()
    private val server =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                asked += "${exchange.requestURI} ${exchange.requestHeaders.getFirst("Authorization")}"
                val body = answer.second.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(answer.first, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            start()
        }
    private val catalog = HttpCatalog(CatalogProperties("http://127.0.0.1:${server.address.port}"))

    init {
        val token = OAuth2AccessToken(TokenType.BEARER, "anas-token", Instant.EPOCH, Instant.MAX)
        SecurityContextHolder.getContext().authentication = TestingAuthenticationToken("ana", token)
    }

    @AfterEach
    fun close() {
        SecurityContextHolder.clearContext()
        server.stop(0)
    }

    @Test
    fun `a food is asked for with the token of the caller`() {
        val food = catalog.find(id)!!

        asked shouldBe listOf("/v1/foods/$id Bearer anas-token")
        listOf(food.id, food.name, food.brand, food.measure) shouldBe listOf(id, "Milk", null, Measure.ML)
        food.perBase.amounts shouldBe
            mapOf(NutrientKey.ENERGY to BigDecimal("61.5"), NutrientKey("calciumMg") to BigDecimal("113"))
        food.servings.mapValues { "${it.value}" } shouldBe mapOf("cup" to "240")
    }

    @Test
    fun `a food the caller cannot see does not exist`() {
        answer = 404 to "{}"

        catalog.find(id) shouldBe null
    }

    @Test
    fun `a catalog in trouble is told as such`() {
        listOf(503 to "{}", 401 to "{}", 200 to "no json").forEach {
            answer = it
            failure().code shouldBe PlatformErrors.UNAVAILABLE
        }
        server.stop(0)
        failure().code shouldBe PlatformErrors.UNAVAILABLE
    }

    /** What ends in the log must not tell what somebody eats. */
    private fun failure() =
        shouldThrow<PlatformException> { catalog.find(id) }.also { it.stackTraceToString() shouldNotContain "$id" }

    private companion object {
        const val FOOD =
            """{"id":"x","name":"Milk","brand":null,"basis":"ML","nutrition":{"energyKcal":61.5,"calciumMg":113},""" +
                """"servings":[{"label":"cup","amount":240}],"origin":{"source":"USDA"}}"""
    }
}
