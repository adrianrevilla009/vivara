package io.github.adrianrevilla009.vivara.training.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.training.application.Leaderboard
import io.github.adrianrevilla009.vivara.training.domain.ChallengeResult
import io.github.adrianrevilla009.vivara.training.domain.Wod
import java.time.LocalDate
import java.util.UUID

data class WodRequest(
    val on: LocalDate?,
    val title: String?,
    val text: String?,
    val scoring: String?,
)

data class ResultRequest(
    val value: Long?,
    val finished: Boolean?,
    val scaled: Boolean?,
)

data class BenchmarkResultRequest(
    val on: LocalDate?,
    val value: Long?,
    val finished: Boolean?,
    val scaled: Boolean?,
    val splits: List<Int>?,
)

data class ResultBody(
    val id: UUID,
    val on: LocalDate,
    val value: Long,
    val finished: Boolean,
    val scaled: Boolean,
    val splits: List<Int>,
)

data class WodBody(
    val id: UUID,
    val on: LocalDate,
    val title: String,
    val text: String,
    val scoring: String,
    val mine: ResultBody?,
)

data class BenchmarkBody(
    val code: String,
    val scoring: String,
    val segments: List<String>,
)

data class PlaceBody(
    val rank: Int,
    val name: String,
    val value: Long,
    val finished: Boolean,
    val scaled: Boolean,
    val me: Boolean,
)

data class LeaderboardBody(
    val scoring: String,
    val items: List<PlaceBody>,
)

data class VisibilityBody(
    val shown: Boolean?,
    val name: String?,
)

internal fun ChallengeResult.toBody() = ResultBody(id.value, on, score.value, score.finished, score.scaled, splits)

internal fun Wod.toBody(mine: ChallengeResult?) =
    WodBody(id.value, on, title.value, text.value, scoring.name, mine?.toBody())

internal fun Leaderboard.toBody(reader: ActorId?) =
    LeaderboardBody(
        scoring.name,
        places.map {
            PlaceBody(
                it.rank,
                it.name.value,
                it.score.value,
                it.score.finished,
                it.score.scaled,
                me = it.person == reader,
            )
        },
    )
