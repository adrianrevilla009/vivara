package io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound

import io.github.adrianrevilla009.vivara.photoanalysis.domain.Candidate
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Confidence
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Eaten
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Effort
import io.github.adrianrevilla009.vivara.photoanalysis.domain.FoodId
import io.github.adrianrevilla009.vivara.photoanalysis.domain.FoodName
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Grams
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Micros
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Reading
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Verdict
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.kotlinModule
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/** The tenant and the person of the transaction, which the policies of the tables compare with too. */
internal const val TENANT = "current_setting('app.tenant_id')::uuid"
internal const val PERSON = "current_setting('app.person_id')::uuid"

internal fun ResultSet.uuid(column: String): UUID = getObject(column, UUID::class.java)

internal fun ResultSet.uuidOrNull(column: String): UUID? = getObject(column, UUID::class.java)

internal fun ResultSet.instant(column: String): Instant = getTimestamp(column).toInstant()

internal fun Instant.sql(): Timestamp = Timestamp.from(this)

internal val JSON: JsonMapper = JsonMapper.builder().addModule(kotlinModule()).build()

/** How a reading is kept. The domain does not know, so that it can change without a migration of old rows. */
internal data class StoredReading(
    val model: String,
    val prompt: String,
    val candidates: List<StoredCandidate>,
    val millis: Long,
    val tokensIn: Int,
    val tokensOut: Int,
    val costMicros: Long,
)

internal data class StoredCandidate(
    val name: String,
    val grams: Int,
    val confidence: Int,
)

internal data class StoredVerdict(
    val eaten: List<StoredEaten>,
    val at: String,
)

internal data class StoredEaten(
    val candidate: Int?,
    val name: String,
    val grams: Int,
    val food: UUID?,
)

private fun stored(name: String) = checkNotNull(FoodName.of(name)) { "A stored name of a food is not valid" }

internal fun Reading.toStored() =
    StoredReading(
        model,
        prompt,
        candidates.map { StoredCandidate(it.name.value, it.grams.value, it.confidence.percent) },
        effort.millis,
        effort.tokensIn,
        effort.tokensOut,
        effort.cost.value,
    )

internal fun StoredReading.toReading() =
    Reading(
        model,
        prompt,
        candidates.map { Candidate(stored(it.name), Grams(it.grams), Confidence(it.confidence)) },
        Effort(millis, tokensIn, tokensOut, Micros(costMicros)),
    )

internal fun Verdict.toStored() =
    StoredVerdict(eaten.map { StoredEaten(it.candidate, it.name.value, it.grams.value, it.food?.value) }, "$at")

internal fun StoredVerdict.toVerdict() =
    Verdict(
        eaten.map { Eaten(it.candidate, stored(it.name), Grams(it.grams), it.food?.let(::FoodId)) },
        Instant.parse(at),
    )
