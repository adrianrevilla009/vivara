package io.github.adrianrevilla009.vivara.platform.errors

/**
 * A stable, machine-readable error identifier such as `platform.not-found`.
 * The namespace is the library or service that owns the code; clients may
 * branch on the full value, so a published code never changes meaning.
 */
data class ErrorCode(
    val namespace: String,
    val name: String,
    val category: ErrorCategory,
) {
    init {
        require(namespace.matches(SLUG)) { "Invalid error namespace: '$namespace'" }
        require(name.matches(SLUG)) { "Invalid error name: '$name'" }
    }

    val value: String get() = "$namespace.$name"

    override fun toString(): String = value
}

private val SLUG = Regex("^[a-z][a-z0-9]*(-[a-z0-9]+)*$")

/** All codes a module can emit. Duplicate values are a programming error. */
class ErrorCatalog(
    codes: Collection<ErrorCode>,
) {
    private val byValue: Map<String, ErrorCode>

    init {
        val duplicates = codes.groupBy { it.value }.filterValues { it.size > 1 }.keys
        require(duplicates.isEmpty()) { "Duplicate error codes: ${duplicates.sorted()}" }
        byValue = codes.associateBy { it.value }
    }

    val codes: Collection<ErrorCode> get() = byValue.values

    fun find(value: String): ErrorCode? = byValue[value]

    /** A catalog with this catalog's codes and [other]'s; duplicates still fail. */
    operator fun plus(other: ErrorCatalog): ErrorCatalog = ErrorCatalog(codes + other.codes)
}

/** Codes that every service can emit without defining its own. */
object PlatformErrors {
    private const val NS = "platform"

    val INVALID_REQUEST = ErrorCode(NS, "invalid-request", ErrorCategory.INVALID_REQUEST)
    val VALIDATION_FAILED = ErrorCode(NS, "validation-failed", ErrorCategory.VALIDATION)
    val UNAUTHENTICATED = ErrorCode(NS, "unauthenticated", ErrorCategory.UNAUTHENTICATED)
    val FORBIDDEN = ErrorCode(NS, "forbidden", ErrorCategory.FORBIDDEN)
    val NOT_FOUND = ErrorCode(NS, "not-found", ErrorCategory.NOT_FOUND)
    val CONFLICT = ErrorCode(NS, "conflict", ErrorCategory.CONFLICT)
    val IDEMPOTENCY_KEY_REUSED = ErrorCode(NS, "idempotency-key-reused", ErrorCategory.CONFLICT)
    val TOO_LARGE = ErrorCode(NS, "too-large", ErrorCategory.TOO_LARGE)
    val RATE_LIMITED = ErrorCode(NS, "rate-limited", ErrorCategory.RATE_LIMITED)
    val UNAVAILABLE = ErrorCode(NS, "unavailable", ErrorCategory.UNAVAILABLE)
    val INTERNAL = ErrorCode(NS, "internal", ErrorCategory.INTERNAL)

    val catalog =
        ErrorCatalog(
            listOf(
                INVALID_REQUEST,
                VALIDATION_FAILED,
                UNAUTHENTICATED,
                FORBIDDEN,
                NOT_FOUND,
                CONFLICT,
                IDEMPOTENCY_KEY_REUSED,
                TOO_LARGE,
                RATE_LIMITED,
                UNAVAILABLE,
                INTERNAL,
            ),
        )
}
