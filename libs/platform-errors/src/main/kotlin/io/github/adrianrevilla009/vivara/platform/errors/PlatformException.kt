package io.github.adrianrevilla009.vivara.platform.errors

/**
 * An expected failure with a code. [detail] is shown to clients, so it must
 * be safe to expose: no stack traces, SQL, secrets or other tenants' data.
 */
open class PlatformException(
    val code: ErrorCode,
    val detail: String,
    val extensions: Map<String, Any?> = emptyMap(),
    cause: Throwable? = null,
) : RuntimeException("${code.value}: $detail", cause)

/** One invalid input field. [pointer] is a JSON Pointer such as `/items/0/quantity`. */
data class FieldViolation(
    val pointer: String,
    val message: String,
)

/** Input that breaks validation rules; each violation names its field. */
class ValidationException(
    val violations: List<FieldViolation>,
    code: ErrorCode = PlatformErrors.VALIDATION_FAILED,
) : PlatformException(
        code = code,
        detail = "${violations.size} field(s) failed validation",
        extensions = mapOf("errors" to violations.map { mapOf("pointer" to it.pointer, "message" to it.message) }),
    ) {
    init {
        require(code.category == ErrorCategory.VALIDATION) { "ValidationException needs a validation code" }
        require(violations.isNotEmpty()) { "ValidationException needs at least one violation" }
    }
}
