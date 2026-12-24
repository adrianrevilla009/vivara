package io.github.adrianrevilla009.vivara.platform.errors

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class ErrorCodeTest {
    @Test
    fun `each category maps to its HTTP status`() {
        ErrorCategory.entries.associate { it to it.httpStatus } shouldBe
            mapOf(
                ErrorCategory.INVALID_REQUEST to 400,
                ErrorCategory.VALIDATION to 422,
                ErrorCategory.UNAUTHENTICATED to 401,
                ErrorCategory.FORBIDDEN to 403,
                ErrorCategory.NOT_FOUND to 404,
                ErrorCategory.CONFLICT to 409,
                ErrorCategory.TOO_LARGE to 413,
                ErrorCategory.RATE_LIMITED to 429,
                ErrorCategory.UNAVAILABLE to 503,
                ErrorCategory.INTERNAL to 500,
            )
        ErrorCategory.entries.filter { it.retryable } shouldBe
            listOf(ErrorCategory.RATE_LIMITED, ErrorCategory.UNAVAILABLE)
    }

    @Test
    fun `codes are namespaced kebab-case slugs`() {
        val code = ErrorCode("billing", "card-declined", ErrorCategory.CONFLICT)
        code.value shouldBe "billing.card-declined"
        code.toString() shouldBe "billing.card-declined"
        listOf("", "Billing", "bill.ing", "billing-", "1billing", "bill--ing").forEach { bad ->
            shouldThrow<IllegalArgumentException> { ErrorCode(bad, "x", ErrorCategory.CONFLICT) }
            shouldThrow<IllegalArgumentException> { ErrorCode("x", bad, ErrorCategory.CONFLICT) }
        }
    }

    @Test
    fun `a catalog finds codes by value and rejects duplicates`() {
        val catalog = PlatformErrors.catalog
        catalog.find("platform.not-found") shouldBe PlatformErrors.NOT_FOUND
        catalog.find("platform.unknown").shouldBeNull()
        catalog.codes.size shouldBe 11

        val twice = ErrorCode("billing", "x", ErrorCategory.CONFLICT)
        shouldThrow<IllegalArgumentException> { ErrorCatalog(listOf(twice, twice)) }

        val clash = ErrorCode("platform", "not-found", ErrorCategory.CONFLICT)
        shouldThrow<IllegalArgumentException> { catalog + ErrorCatalog(listOf(clash)) }
            .message shouldContain "platform.not-found"
    }

    @Test
    fun `catalogs from different namespaces combine`() {
        val service = ErrorCatalog(listOf(ErrorCode("billing", "card-declined", ErrorCategory.CONFLICT)))
        (PlatformErrors.catalog + service).codes.size shouldBe 12
    }

    @Test
    fun `platform codes cover every category`() {
        PlatformErrors.catalog.codes
            .map { it.category }
            .toSet() shouldBe ErrorCategory.entries.toSet()
    }
}
