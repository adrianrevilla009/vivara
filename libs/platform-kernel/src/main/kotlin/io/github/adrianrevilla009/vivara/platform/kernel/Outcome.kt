package io.github.adrianrevilla009.vivara.platform.kernel

/**
 * The result of an operation that can fail in an expected way.
 *
 * Named `Outcome` so it never clashes with `kotlin.Result`, which wraps
 * exceptions. Use it for business failures that callers must handle.
 *
 * The operators are not `inline`: JaCoCo cannot measure inlined bodies, and
 * the coverage gate matters more here than a lambda allocation.
 */
sealed interface Outcome<out E, out A> {
    data class Success<out A>(
        val value: A,
    ) : Outcome<Nothing, A>

    data class Failure<out E>(
        val error: E,
    ) : Outcome<E, Nothing>

    companion object {
        fun <A> success(value: A): Outcome<Nothing, A> = Success(value)

        fun <E> failure(error: E): Outcome<E, Nothing> = Failure(error)
    }
}

fun <E, A, B> Outcome<E, A>.map(transform: (A) -> B): Outcome<E, B> =
    when (this) {
        is Outcome.Success -> Outcome.Success(transform(value))
        is Outcome.Failure -> this
    }

fun <E, F, A> Outcome<E, A>.mapError(transform: (E) -> F): Outcome<F, A> =
    when (this) {
        is Outcome.Success -> this
        is Outcome.Failure -> Outcome.Failure(transform(error))
    }

fun <E, A, B> Outcome<E, A>.flatMap(transform: (A) -> Outcome<E, B>): Outcome<E, B> =
    when (this) {
        is Outcome.Success -> transform(value)
        is Outcome.Failure -> this
    }

fun <E, A, R> Outcome<E, A>.fold(
    onFailure: (E) -> R,
    onSuccess: (A) -> R,
): R =
    when (this) {
        is Outcome.Success -> onSuccess(value)
        is Outcome.Failure -> onFailure(error)
    }

fun <E, A> Outcome<E, A>.getOrNull(): A? = fold({ null }, { it })
