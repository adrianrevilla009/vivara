package io.github.adrianrevilla009.vivara.nutrition.adapters.outbound

import io.github.adrianrevilla009.vivara.nutrition.application.Catalog
import io.github.adrianrevilla009.vivara.nutrition.application.CatalogFood
import io.github.adrianrevilla009.vivara.nutrition.domain.FoodId
import io.github.adrianrevilla009.vivara.nutrition.domain.Measure
import io.github.adrianrevilla009.vivara.nutrition.domain.NutrientKey
import io.github.adrianrevilla009.vivara.nutrition.domain.Nutrients
import io.github.adrianrevilla009.vivara.nutrition.domain.Quantity
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.core.AbstractOAuth2Token
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import org.springframework.web.client.body
import java.io.IOException
import java.math.BigDecimal
import java.net.http.HttpClient
import java.time.Duration

@ConfigurationProperties("vivara.food-catalog")
data class CatalogProperties(
    /** Address of the food catalog inside the cluster. */
    val url: String,
)

/** What we read of the catalog's answer; anything else in it is ignored. */
private data class FoodMessage(
    val name: String,
    val brand: String?,
    val basis: String,
    val nutrition: Map<String, BigDecimal>,
    val servings: List<ServingMessage>,
)

private data class ServingMessage(
    val label: String,
    val amount: BigDecimal,
)

/** Asks the food catalog with the caller's own token, so it answers what the caller may see. */
@Component
@EnableConfigurationProperties(CatalogProperties::class)
class HttpCatalog(
    properties: CatalogProperties,
) : Catalog {
    private val http =
        RestClient
            .builder()
            .baseUrl(properties.url)
            .requestFactory(
                JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build())
                    .apply { setReadTimeout(READ_TIMEOUT) },
            ).build()

    override fun find(id: FoodId): CatalogFood? =
        try {
            http
                .get()
                .uri("/v1/foods/{id}", "$id")
                .headers { it.setBearerAuth(callersToken()) }
                .retrieve()
                .body<FoodMessage>()
                ?.toFood(id)
        } catch (_: HttpClientErrorException.NotFound) {
            null
        } catch (failure: RestClientException) {
            throw PlatformException(
                PlatformErrors.UNAVAILABLE,
                "The food catalog does not answer.",
                cause = plain(failure),
            )
        }

    /** The original names the address, and with it what somebody eats; causes end in the log. */
    private fun plain(failure: RestClientException) =
        IOException("${failure.javaClass.simpleName} ${(failure as? RestClientResponseException)?.statusCode ?: ""}")

    private fun callersToken(): String {
        val credentials = SecurityContextHolder.getContext().authentication?.credentials
        return checkNotNull(credentials as? AbstractOAuth2Token) { "Only signed-in people look for foods" }.tokenValue
    }

    private fun FoodMessage.toFood(id: FoodId) =
        CatalogFood(
            id = id,
            name = name,
            brand = brand,
            measure = Measure.valueOf(basis),
            perBase = Nutrients(nutrition.mapKeys { NutrientKey(it.key) }),
            servings = servings.mapNotNull { (label, amount) -> Quantity.of(amount)?.let { label to it } }.toMap(),
        )

    private companion object {
        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(2)
        val READ_TIMEOUT: Duration = Duration.ofSeconds(3)
    }
}
