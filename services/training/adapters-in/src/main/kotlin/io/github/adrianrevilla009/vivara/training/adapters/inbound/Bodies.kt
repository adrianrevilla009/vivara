package io.github.adrianrevilla009.vivara.training.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.training.domain.Label
import io.github.adrianrevilla009.vivara.training.domain.Note
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

data class ItemsBody<T>(
    val items: List<T>,
)

data class ReferenceBody(
    val id: UUID,
)

data class FigureRequest(
    val value: BigDecimal?,
)

data class FigureBody(
    val on: LocalDate,
    val value: BigDecimal,
    val source: String,
)

data class ImportBody(
    val format: String,
    val workouts: Int,
    val figures: Int,
    val known: Int,
)

internal fun keyOf(key: String) = parsed("Idempotency-Key") { IdempotencyKey(key) }

internal fun String?.toLabel(pointer: String): Label = this?.let(Label::of).orWrong(pointer)

internal fun String?.toNote(pointer: String): Note = Note.of(orEmpty()).orWrong(pointer)

/** A year and a bit at once, so that nobody asks for everything. */
internal fun checkDays(
    from: LocalDate,
    to: LocalDate,
) = parsed("to") { to.takeIf { it >= from && it <= from.plusDays(MOST_DAYS) } }

private const val MOST_DAYS = 400L
