package io.github.adrianrevilla009.vivara.platform.errors.spring

import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.apache.tomcat.util.http.InvalidParameterException
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.AuthenticationServiceException
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.RequestPostProcessor
import org.springframework.validation.BeanPropertyBindingResult
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartException
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.json.JsonMapper
import java.net.URI

@SpringBootTest(classes = [ProblemExceptionHandlerTest.App::class])
@AutoConfigureMockMvc
class ProblemExceptionHandlerTest
    @Autowired
    constructor(
        private val mvc: MockMvc,
    ) {
        @EnableAutoConfiguration
        class App : FailingController()

        @RestController
        open class FailingController {
            @GetMapping("/fail/{kind}")
            fun fail(
                @PathVariable kind: String,
            ): String = throw failure(kind)

            @GetMapping("/number/{number}")
            fun number(
                @PathVariable number: Int,
            ) = number

            @GetMapping("/search")
            fun search(
                @RequestParam(required = false) limit: Int?,
                @RequestParam(required = false) text: String?,
                @RequestParam(name = "tag", required = false) tags: List<String>?,
            ) = "$limit $text $tags"

            @PostMapping("/echo")
            fun echo(
                @RequestBody body: Map<String, String>,
            ) = body

            private fun failure(kind: String): Exception =
                when (kind) {
                    "conflict" -> PlatformException(PlatformErrors.CONFLICT, "Already there", mapOf("id" to "7"))
                    "token" -> BadCredentialsException("secret")
                    "identity-down" -> AuthenticationServiceException("secret")
                    "denied" -> AccessDeniedException("secret")
                    "query" -> InvalidParameterException("secret")
                    "multipart" -> MultipartException("secret")
                    "gone" -> ResponseStatusException(HttpStatus.GONE, "secret")
                    "limited" -> ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "secret")
                    "gateway" -> ResponseStatusException(HttpStatus.BAD_GATEWAY, "secret")
                    else -> IllegalStateException("secret")
                }
        }

        private fun MvcResult.json(): Map<*, *> {
            response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
            return JsonMapper().readValue(response.contentAsString, Map::class.java)
        }

        @Test
        fun `a platform exception keeps its code, detail and extensions`() {
            val result = mvc.perform(get("/fail/conflict")).andReturn()

            result.response.status shouldBe 409
            result.json() shouldBe
                mapOf(
                    "type" to "https://github.com/adrianrevilla009/vivara/problems/platform.conflict",
                    "title" to "Conflict",
                    "status" to 409,
                    "detail" to "Already there",
                    "instance" to "/fail/conflict",
                    "code" to "platform.conflict",
                    "id" to "7",
                )
        }

        @Test
        fun `a body of JSON has at most a megabyte, also when nobody says how long it is`() {
            fun echo(
                length: Int,
                known: Boolean,
            ): MvcResult {
                val body = """{"a":"${"x".repeat(length - 8)}"}""".toByteArray()
                val request = post("/echo").contentType(MediaType.APPLICATION_JSON).content(body)
                val unknown =
                    RequestPostProcessor { mocked ->
                        object : MockHttpServletRequest(mocked.servletContext, "POST", "/echo") {
                            override fun getContentLengthLong() = -1L
                        }.apply {
                            contentType = MediaType.APPLICATION_JSON_VALUE
                            setContent(body)
                        }
                    }
                return mvc.perform(if (known) request else request.with(unknown)).andReturn()
            }
            listOf(true, false).forEach { known ->
                echo(JsonSize.LARGEST, known).response.let { it.status to it.contentLength() } shouldBe (200 to true)
                val refused = echo(JsonSize.LARGEST + 1, known)
                refused.response.status shouldBe 413
                refused.json()["code"] shouldBe "platform.too-large"
            }
        }

        private fun MockHttpServletResponse.contentLength() = contentAsByteArray.size == JsonSize.LARGEST

        @ParameterizedTest
        @CsvSource(
            "token, 401, platform.unauthenticated",
            "identity-down, 503, platform.unavailable",
            "denied, 403, platform.forbidden",
            "query, 400, platform.invalid-request",
            "multipart, 400, platform.invalid-request",
            "gone, 410, platform.invalid-request",
            "limited, 429, platform.rate-limited",
            "gateway, 500, platform.internal",
            "bug, 500, platform.internal",
        )
        fun `other exceptions get a code and never show their message`(
            kind: String,
            status: Int,
            code: String,
        ) {
            val result = mvc.perform(get("/fail/$kind")).andReturn()

            result.response.status shouldBe status
            result.json()["status"] shouldBe status
            result.json()["code"] shouldBe code
            result.response.contentAsString shouldNotContain "secret"
        }

        @Test
        fun `an unknown path is a 404 problem`() {
            val result = mvc.perform(get("/nothing")).andReturn()

            result.response.status shouldBe 404
            result.json()["code"] shouldBe "platform.not-found"
        }

        @Test
        fun `a wrong method keeps its status and Allow header`() {
            val result = mvc.perform(get("/echo")).andReturn()

            result.response.status shouldBe 405
            result.json()["title"] shouldBe "Method Not Allowed"
            result.response.getHeader("Allow") shouldBe "POST"
        }

        @Test
        fun `a parameter of the wrong type is a 400 problem that names it`() {
            val result = mvc.perform(get("/number/many")).andReturn()

            result.response.status shouldBe 400
            result.json()["detail"] shouldBe "'number' is not valid."
        }

        @ParameterizedTest
        @CsvSource(
            "limit=1&text=a&tag=x&tag=y, 200",
            "text=, 200",
            "'', 200",
            "limit=, 400",
            "limit=1&limit=2, 400",
            "text=a&text=b, 400",
            "tag=, 400",
            "tag=x&tag=, 400",
        )
        fun `a single parameter given twice or without its number is a 400 problem`(
            query: String,
            status: Int,
        ) {
            val result = mvc.perform(get(URI("/search?$query"))).andReturn()

            result.response.status shouldBe status
            if (status == 400) {
                result.response.contentType shouldBe "application/problem+json"
                result.json()["code"] shouldBe "platform.invalid-request"
                result.json()["detail"] shouldBe "'${query.substringBefore('=')}' is not valid."
            }
        }

        @ParameterizedTest
        @ValueSource(strings = ["1", "1.5", "true"])
        fun `a number or boolean where the contract has a text is a 400 problem`(value: String) {
            val body = """{"name": $value}"""
            val result =
                mvc.perform(post("/echo").contentType(MediaType.APPLICATION_JSON).content(body)).andReturn()

            result.response.status shouldBe 400
        }

        @Test
        fun `a malformed body is a 400 problem`() {
            val result =
                mvc.perform(post("/echo").contentType(MediaType.APPLICATION_JSON).content("{")).andReturn()

            result.response.status shouldBe 400
            result.json()["code"] shouldBe "platform.invalid-request"
        }

        @Test
        fun `bean validation errors name each field with a JSON Pointer`() {
            val errors = BeanPropertyBindingResult(Any(), "body")
            errors.addError(org.springframework.validation.FieldError("body", "lines[0].name", "must not be blank"))
            val parameter =
                org.springframework.core.MethodParameter(
                    FailingController::class.java.getMethod("echo", Map::class.java),
                    0,
                )
            val failure =
                org.springframework.web.bind
                    .MethodArgumentNotValidException(parameter, errors)

            val translated = WebExceptionTranslator().translate(failure)

            translated?.code shouldBe PlatformErrors.VALIDATION_FAILED
            translated?.extensions shouldBe
                mapOf("errors" to listOf(mapOf("pointer" to "/lines/0/name", "message" to "must not be blank")))
        }
    }
