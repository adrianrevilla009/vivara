package io.github.adrianrevilla009.vivara.platform.kernel.paging

/** An opaque position in a result set; clients send it back unchanged. */
@JvmInline
value class Cursor(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "A cursor must not be blank" }
        require(value.length <= MAX_LENGTH) { "A cursor must be at most $MAX_LENGTH characters" }
    }

    override fun toString(): String = value

    companion object {
        const val MAX_LENGTH = 512
    }
}

/** How many items a client asks for, within the platform's limits. */
@JvmInline
value class PageSize(
    val value: Int,
) {
    init {
        require(value in 1..MAX) { "Page size must be between 1 and $MAX, was $value" }
    }

    companion object {
        const val MAX = 200
        val DEFAULT = PageSize(50)
    }
}

/** A request for one page: start after [after], or from the beginning when null. */
data class PageRequest(
    val after: Cursor? = null,
    val size: PageSize = PageSize.DEFAULT,
)

/** One page of items and the cursor of the next page, or null on the last page. */
data class Page<out T>(
    val items: List<T>,
    val next: Cursor?,
) {
    val isLast: Boolean get() = next == null

    fun <R> map(transform: (T) -> R): Page<R> = Page(items.map(transform), next)
}
