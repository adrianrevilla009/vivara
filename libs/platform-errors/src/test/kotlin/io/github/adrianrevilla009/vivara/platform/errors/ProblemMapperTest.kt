package io.github.adrianrevilla009.vivara.platform.errors

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import java.net.URI

class ProblemMapperTest {
    private val mapper = ProblemMapper(URI("https://example.org/problems/"))
    private val instance = URI("/v1/things/42")

    @Test
    fun `maps a platform exception to an RFC 9457 problem`() {
        val failure = PlatformException(PlatformErrors.NOT_FOUND, "Thing 42 does not exist", mapOf("thingId" to "42"))
        mapper.toProblem(failure, instance) shouldBe
            Problem(
                type = URI("https://example.org/problems/platform.not-found"),
                title = "Not found",
                status = 404,
                detail = "Thing 42 does not exist",
                instance = instance,
                code = "platform.not-found",
                extensions = mapOf("thingId" to "42"),
            )
    }

    @Test
    fun `validation failures list each field`() {
        val failure = ValidationException(listOf(FieldViolation("/name", "must not be blank")))
        val problem = mapper.toProblem(failure)
        problem.status shouldBe 422
        problem.code shouldBe "platform.validation-failed"
        problem.extensions["errors"] shouldBe listOf(mapOf("pointer" to "/name", "message" to "must not be blank"))
    }

    @Test
    fun `validation exceptions need violations and a validation code`() {
        shouldThrow<IllegalArgumentException> { ValidationException(emptyList()) }
        shouldThrow<IllegalArgumentException> {
            ValidationException(listOf(FieldViolation("/a", "b")), PlatformErrors.CONFLICT)
        }
    }

    @Test
    fun `unexpected exceptions never leak their message`() {
        val problem = mapper.toProblem(IllegalStateException("SELECT * FROM secrets"), instance)
        problem.status shouldBe 500
        problem.code shouldBe "platform.internal"
        problem.detail shouldBe ProblemMapper.INTERNAL_DETAIL
        problem.toString() shouldNotContain "secrets"
    }

    @Test
    fun `internal platform exceptions collapse to the generic internal problem`() {
        val code = ErrorCode("billing", "ledger-corrupt", ErrorCategory.INTERNAL)
        val problem = mapper.toProblem(PlatformException(code, "row 7 of tenant x", mapOf("row" to 7)))
        problem.status shouldBe 500
        problem.code shouldBe "platform.internal"
        problem.type shouldBe URI("https://example.org/problems/platform.internal")
        problem.detail shouldBe ProblemMapper.INTERNAL_DETAIL
        problem.extensions shouldBe emptyMap()
    }

    @Test
    fun `unavailable problems hide infrastructure detail`() {
        val failure =
            PlatformException(PlatformErrors.UNAVAILABLE, "db-7.internal:5432 refused", mapOf("host" to "db-7"))
        val problem = mapper.toProblem(failure)
        problem.status shouldBe 503
        problem.detail shouldBe ProblemMapper.UNAVAILABLE_DETAIL
        problem.extensions shouldBe emptyMap()
    }

    @Test
    fun `the cause of an expected failure never reaches the problem`() {
        val failure =
            PlatformException(
                PlatformErrors.CONFLICT,
                "Already booked",
                cause = IllegalStateException("password=hunter2"),
            )
        mapper.toProblem(failure).toString() shouldNotContain "hunter2"
    }

    @Test
    fun `exceptions refuse reserved or unsafe extensions where they are thrown`() {
        shouldThrow<IllegalArgumentException> { PlatformException(PlatformErrors.CONFLICT, "x", mapOf("status" to 1)) }
        shouldThrow<IllegalArgumentException> {
            PlatformException(
                PlatformErrors.CONFLICT,
                "x",
                mapOf("entity" to Any()),
            )
        }
        shouldThrow<IllegalArgumentException> {
            PlatformException(PlatformErrors.CONFLICT, "x", mapOf("nested" to listOf(mapOf(1 to "a"))))
        }
        val safe =
            mapOf(
                "n" to 1L,
                "ok" to true,
                "none" to null,
                "list" to listOf("a", mapOf("b" to java.math.BigDecimal.ONE)),
            )
        mapper.toProblem(PlatformException(PlatformErrors.CONFLICT, "x", safe)).extensions shouldBe safe
    }

    @Test
    fun `problem invariants hold`() {
        shouldThrow<IllegalArgumentException> { ProblemMapper(URI("https://example.org/problems")) }
        shouldThrow<IllegalArgumentException> {
            Problem(URI("about:blank"), "t", 400, null, null, "a.b", mapOf("status" to 200))
        }
        Problem.MEDIA_TYPE shouldBe "application/problem+json"
    }
}
