package io.github.adrianrevilla009.vivara.platform.errors

/**
 * The platform's error taxonomy. Every error code belongs to one category,
 * and the category alone decides the HTTP status and whether a client may
 * retry.
 */
enum class ErrorCategory(
    val httpStatus: Int,
    val title: String,
    val retryable: Boolean,
) {
    INVALID_REQUEST(400, "Bad request", retryable = false),
    VALIDATION(422, "Validation failed", retryable = false),
    UNAUTHENTICATED(401, "Authentication required", retryable = false),
    FORBIDDEN(403, "Forbidden", retryable = false),
    NOT_FOUND(404, "Not found", retryable = false),
    CONFLICT(409, "Conflict", retryable = false),
    TOO_LARGE(413, "Too large", retryable = false),
    RATE_LIMITED(429, "Too many requests", retryable = true),
    UNAVAILABLE(503, "Service unavailable", retryable = true),
    INTERNAL(500, "Internal error", retryable = false),
}
