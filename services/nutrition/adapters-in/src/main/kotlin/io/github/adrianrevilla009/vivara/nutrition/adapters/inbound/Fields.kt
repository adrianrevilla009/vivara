package io.github.adrianrevilla009.vivara.nutrition.adapters.inbound

import io.github.adrianrevilla009.vivara.nutrition.domain.Meal
import java.time.LocalDate

/** Null when it is not given. */
internal fun meal(
    text: String?,
    pointer: String,
): Meal? = text?.let { Meal.entries.find { meal -> meal.name == it }.orWrong(pointer) }

private const val FIRST_YEAR = 2000
private const val LAST_YEAR = 2199

/** Null when it is no date of a diary. */
internal fun diaryDate(text: String): LocalDate? =
    runCatching { LocalDate.parse(text) }.getOrNull()?.takeIf { it.year in FIRST_YEAR..LAST_YEAR }
