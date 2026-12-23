package io.github.adrianrevilla009.vivara.billing.application

import io.github.adrianrevilla009.vivara.billing.domain.Money
import io.github.adrianrevilla009.vivara.billing.domain.Offer
import io.github.adrianrevilla009.vivara.billing.domain.Product
import io.github.adrianrevilla009.vivara.billing.domain.ProductId
import io.github.adrianrevilla009.vivara.billing.domain.ProductName
import io.github.adrianrevilla009.vivara.billing.domain.Purchase
import io.github.adrianrevilla009.vivara.billing.domain.PurchaseId
import io.github.adrianrevilla009.vivara.billing.domain.SubscriptionStatus
import io.github.adrianrevilla009.vivara.platform.idempotency.Fingerprint
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.id.parseUuid
import io.github.adrianrevilla009.vivara.platform.kernel.map
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.net.URI

data class Shop(
    /** Whether the tenant can be paid; without that nothing can be bought. */
    val isOpen: Boolean,
    val products: List<Product>,
)

/** What a tenant sells, and how somebody buys it. */
@Suppress("LongParameterList") // the ports of the use case
class SellProducts(
    private val work: Work,
    private val log: CommandLog,
    private val products: Products,
    private val accounts: Accounts,
    private val books: Books,
    private val checkout: Checkout,
    private val trail: Trail,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    fun shop(context: RequestContext): Shop =
        work.run(context.tenantId) { Shop(accounts.current()?.takesMoney == true, products.sold()) }

    fun add(
        context: RequestContext,
        key: IdempotencyKey,
        name: ProductName,
        price: Money,
        offer: Offer,
    ): Outcome<Refusal, ProductId> =
        context
            .ifMay(BILLING_MANAGE) {
                work.run(context.tenantId) {
                    log.once(
                        context.tenantId,
                        key,
                        Fingerprint.of(context.actor, "add-product", "$name", "${price.cents}", "$offer"),
                    ) {
                        if (products.sold().size >= MOST_PRODUCTS) {
                            refused(Refusal.LIMIT_REACHED)
                        } else {
                            val product = Product(ProductId(ids.next()), name, price, offer)
                            products.save(product)
                            val details = mapOf("name" to "$name", "cents" to "${price.cents}")
                            trail.record(
                                context.tenantId,
                                context.actor,
                                "product.added",
                                "product" to "${product.id}",
                                details,
                            )
                            Outcome.success("${product.id}")
                        }
                    }
                }
            }.map { ProductId(parseUuid(it)) }

    /** It is not sold any more. Memberships that were bought go on. */
    fun archive(
        context: RequestContext,
        id: ProductId,
    ): Outcome<Refusal, Unit> =
        context.ifMay(BILLING_MANAGE) {
            work.run(context.tenantId) {
                val product = products.find(id)
                if (product == null) {
                    refused(Refusal.NOT_FOUND)
                } else {
                    products.save(product.copy(archived = true))
                    trail.record(context.tenantId, context.actor, "product.archived", "product" to "$id", emptyMap())
                    Outcome.success(Unit)
                }
            }
        }

    /** Begins a purchase and says where to pay. With the same key it leads to the same page. */
    fun buy(
        context: RequestContext,
        key: IdempotencyKey,
        id: ProductId,
    ): Outcome<Refusal, URI> =
        work
            .run(context.tenantId) {
                log
                    .once(context.tenantId, key, Fingerprint.of(context.actor, "buy", "$id")) {
                        order(context, id).map { "${it.id}" }
                    }.map { bought ->
                        val purchase = checkNotNull(books.purchases.find(PurchaseId(parseUuid(bought))))
                        purchase to checkNotNull(accounts.current())
                    }
            }.flatMap { (purchase, account) ->
                providing {
                    val page = checkout.purchase(context.tenantId, account.ref, purchase)
                    // Should this process end here, the message about the page still names the payment.
                    work.withProvider(context.tenantId) {
                        books.purchases.find(purchase.id)?.let { books.purchases.save(it.copy(checkout = page.ref)) }
                        page.url
                    }
                }
            }

    private fun order(
        context: RequestContext,
        id: ProductId,
    ): Outcome<Refusal, Purchase> {
        val product = products.find(id)
        return when {
            product == null -> {
                refused(Refusal.NOT_FOUND)
            }

            product.archived -> {
                refused(Refusal.ARCHIVED)
            }

            accounts.current()?.takesMoney != true -> {
                refused(Refusal.CANNOT_SELL)
            }

            product.offer is Offer.Membership && isMember(context, product) -> {
                refused(Refusal.ALREADY_MEMBER)
            }

            else -> {
                val purchase =
                    Purchase(
                        PurchaseId(ids.next()),
                        context.person,
                        product.name,
                        product.price,
                        product.offer,
                        time.now(),
                    )
                books.purchases.save(purchase)
                Outcome.success(purchase)
            }
        }
    }

    private fun isMember(
        context: RequestContext,
        product: Product,
    ) = books.memberships.of(context.person).any {
        it.name == product.name && it.subscription.status != SubscriptionStatus.ENDED && !it.subscription.ending
    }

    private companion object {
        const val MOST_PRODUCTS = 50
    }
}

/** Asks the provider; when it is away, the person can try again. */
internal fun <T> providing(ask: () -> T): Outcome<Refusal, T> =
    try {
        Outcome.success(ask())
    } catch (_: ProviderFailure) {
        refused(Refusal.PROVIDER_AWAY)
    }
