package io.github.adrianrevilla009.vivara.platform.errors

/**
 * An expected failure with a code. [detail] and [extensions] are shown to
 * clients, so they must be safe to expose: no stack traces, SQL, secrets,
 * health data or other tenants' data. Extension values are limited to JSON
 * primitives, lists and string-keyed maps, so no entity can slip through.
 * The [cause] is for logs only and never reaches a client.
 */
open class PlatformException(
    val code: ErrorCode,
    val detail: String,
    val extensions: Map<String, Any?> = emptyMap(),
    cause: Throwable? = null,
) : RuntimeException("${code.value}: $detail", cause) {
    init {
        requireValidExtensions(extensions)
    }
}

internal val RESERVED_MEMBERS = setOf("type", "title", "status", "detail", "instance", "code")

internal fun requireValidExtensions(extensions: Map<String, Any?>) {
    require(extensions.keys.none { it in RESERVED_MEMBERS }) { "Extensions must not override standard members" }
    require(extensions.values.all(::isJsonSafe)) { "Extension values must be JSON primitives, lists or maps" }
}

private fun isJsonSafe(value: Any?): Boolean =
    when (value) {
        null, is String, is Boolean, is Int, is Long, is java.math.BigDecimal -> true
        is List<*> -> value.all(::isJsonSafe)
        is Map<*, *> -> value.all { (key, nested) -> key is String && isJsonSafe(nested) }
        else -> false
    }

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
