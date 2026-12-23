package io.github.adrianrevilla009.vivara.billing.adapters.inbound

import io.github.adrianrevilla009.vivara.billing.application.SellProducts
import io.github.adrianrevilla009.vivara.billing.domain.Money
import io.github.adrianrevilla009.vivara.billing.domain.Offer
import io.github.adrianrevilla009.vivara.billing.domain.Product
import io.github.adrianrevilla009.vivara.billing.domain.ProductId
import io.github.adrianrevilla009.vivara.billing.domain.ProductName
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

data class OfferBody(
    val kind: String?,
    val credits: Int?,
    val validDays: Int?,
)

data class ProductRequest(
    val name: String?,
    val cents: Long?,
    val offer: OfferBody?,
)

data class ProductBody(
    val id: UUID,
    val name: String,
    val cents: Long,
    val offer: OfferBody,
)

data class ShopBody(
    val open: Boolean,
    val items: List<ProductBody>,
)

data class PurchaseRequest(
    val productId: UUID?,
)

internal fun Offer.toBody() =
    when (this) {
        is Offer.Pack -> OfferBody("PACK", credits, validDays)
        is Offer.Membership -> OfferBody("MEMBERSHIP", monthlyCredits, null)
    }

private fun OfferBody.toOffer(): Offer =
    when (kind) {
        "PACK" -> {
            Offer.Pack(
                credits.field("/offer/credits") { it.takeIf(Offer.CREDITS::contains) },
                validDays.field("/offer/validDays") { it.takeIf(Offer.VALID_DAYS::contains) },
            )
        }

        "MEMBERSHIP" -> {
            Offer.Membership(credits?.field("/offer/credits") { it.takeIf(Offer.CREDITS::contains) })
        }

        else -> {
            throw violation("/offer/kind", "is missing or not valid")
        }
    }

internal fun Product.toBody() = ProductBody(id.value, name.value, price.cents, offer.toBody())

/** Implements `contracts/openapi/billing/v1.yaml`: what the tenant sells. */
@RestController
@RequestMapping("/v1")
class ShopController(
    private val sell: SellProducts,
) {
    @GetMapping("/shop")
    fun shop(context: RequestContext): ShopBody =
        sell.shop(context).let { shop -> ShopBody(shop.isOpen, shop.products.map { it.toBody() }) }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    fun add(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: ProductRequest,
    ): Created {
        val name = request.name.field("/name", ::ProductName)
        val price = request.cents.field("/cents") { Money(it).takeIf(PRICES::contains) }
        val offer = request.offer.field("/offer") { it }.toOffer()
        return Created("${sell.add(context, key(key), name, price, offer).orRefuse()}")
    }

    @DeleteMapping("/products/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun archive(
        context: RequestContext,
        @PathVariable id: UUID,
    ) = sell.archive(context, ProductId(id)).orRefuse()

    @PostMapping("/purchases")
    @ResponseStatus(HttpStatus.CREATED)
    fun buy(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: PurchaseRequest,
    ): PageBody {
        val product = request.productId.field("/productId", ::ProductId)
        return PageBody("${sell.buy(context, key(key), product).orRefuse()}")
    }

    private companion object {
        val PRICES = Product.LEAST..Product.MOST
    }
}
