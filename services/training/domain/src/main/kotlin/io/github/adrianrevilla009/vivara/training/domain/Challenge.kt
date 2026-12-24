package io.github.adrianrevilla009.vivara.training.domain

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import java.time.LocalDate

/** How a workout is scored. */
enum class Scoring {
    /** Seconds; less is better. */
    TIME,

    /** A thousand times the rounds, plus the repetitions of the round that was not finished. */
    ROUNDS,

    REPS,

    /** Grams. */
    LOAD,
}

/** The workout of the day, which a tenant publishes for everybody in it. */
data class Wod(
    val id: WodId,
    val on: LocalDate,
    val title: Label,
    val text: Note,
    val scoring: Scoring,
)

/** Well-known workouts. People repeat them after months to see whether they got better. */
enum class Benchmark(
    val scoring: Scoring,
    val segments: List<String> = emptyList(),
) {
    FRAN(Scoring.TIME),
    GRACE(Scoring.TIME),
    HELEN(Scoring.TIME),
    DIANE(Scoring.TIME),
    KAREN(Scoring.TIME),
    ANNIE(Scoring.TIME),
    MURPH(Scoring.TIME),
    CINDY(Scoring.ROUNDS),

    /** Eight times a kilometre and a station; the times between them are kept as one. */
    HYROX(
        Scoring.TIME,
        listOf(
            "RUN_1",
            "SKI_ERG",
            "RUN_2",
            "SLED_PUSH",
            "RUN_3",
            "SLED_PULL",
            "RUN_4",
            "BURPEE_BROAD_JUMPS",
            "RUN_5",
            "ROWING",
            "RUN_6",
            "FARMERS_CARRY",
            "RUN_7",
            "SANDBAG_LUNGES",
            "RUN_8",
            "WALL_BALLS",
            "ROXZONE",
        ),
    ),
    ;

    /** The sum of [splits], or null when they do not fit. */
    fun totalOf(splits: List<Int>): Long? =
        splits
            .takeIf { it.size == segments.size && segments.isNotEmpty() && it.all { time -> time in 0..DAY } }
            ?.sumOf { it.toLong() }
            ?.takeIf { it > 0 }

    private companion object {
        const val DAY = 86_400
    }
}

data class Score(
    val value: Long,
    /** False when the time ran out before the end: then [value] counts repetitions. */
    val finished: Boolean = true,
    /** Done in an easier way than it was written. */
    val scaled: Boolean = false,
) {
    init {
        require(value in 0..MOST) { "A score of $value" }
    }

    companion object {
        const val MOST = 100_000_000L
    }
}

data class ChallengeResult(
    val id: ResultId,
    val person: ActorId,
    val on: LocalDate,
    val score: Score,
    val splits: List<Int> = emptyList(),
)

/** The best first: as it was written before scaled, finished before not finished. */
fun Scoring.bestFirst(): Comparator<Score> =
    compareBy<Score>({ it.scaled }, { !it.finished })
        .thenComparing { a, b ->
            val lessIsBetter = this == Scoring.TIME && a.finished
            if (lessIsBetter) a.value.compareTo(b.value) else b.value.compareTo(a.value)
        }

/** One line of a leaderboard. Whoever did as well as the one before has the same rank. */
data class Place(
    val rank: Int,
    val name: Label,
    val score: Score,
    val person: ActorId,
)

/** The best of each person, ranked. Whoever chose not to be seen must not be in [results]. */
fun Scoring.rank(results: List<Pair<Person, Score>>): List<Place> {
    val order = bestFirst()
    val best =
        results
            .groupBy({ it.first.id }, { it })
            .values
            .map { those -> those.minWith { a, b -> order.compare(a.second, b.second) } }
            .sortedWith { a, b ->
                order.compare(a.second, b.second).takeIf { it != 0 } ?: a.first.name.value
                    .compareTo(b.first.name.value)
            }
    return best.map { (person, score) ->
        Place(1 + best.count { order.compare(it.second, score) < 0 }, person.name, score, person.id)
    }
}
