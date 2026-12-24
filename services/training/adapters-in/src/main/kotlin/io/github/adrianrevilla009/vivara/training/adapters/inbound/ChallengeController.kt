package io.github.adrianrevilla009.vivara.training.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.training.application.Attempt
import io.github.adrianrevilla009.vivara.training.application.KeepBenchmarks
import io.github.adrianrevilla009.vivara.training.application.Refusal
import io.github.adrianrevilla009.vivara.training.application.RunWods
import io.github.adrianrevilla009.vivara.training.application.ShowLeaderboards
import io.github.adrianrevilla009.vivara.training.domain.Benchmark
import io.github.adrianrevilla009.vivara.training.domain.ResultId
import io.github.adrianrevilla009.vivara.training.domain.Score
import io.github.adrianrevilla009.vivara.training.domain.Wod
import io.github.adrianrevilla009.vivara.training.domain.WodId
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate
import java.util.UUID

/** Implements the workouts of the day of `contracts/openapi/training/v1.yaml`. */
@RestController
class WodController(
    private val run: RunWods,
    private val boards: ShowLeaderboards,
) {
    @GetMapping("/v1/wods")
    fun between(
        context: RequestContext,
        @RequestParam from: LocalDate,
        @RequestParam to: LocalDate,
    ): ItemsBody<WodBody> {
        checkDays(from, to)
        return ItemsBody(run.between(context, from, to).map { (wod, mine) -> wod.toBody(mine) })
    }

    @PostMapping("/v1/wods")
    @ResponseStatus(HttpStatus.CREATED)
    fun publish(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: WodRequest,
    ): ReferenceBody {
        val wod =
            Wod(
                WodId(UUID(0, 0)),
                request.on.orWrong("/on"),
                request.title.toLabel("/title"),
                request.text
                    ?.takeIf(String::isNotBlank)
                    .orWrong("/text")
                    .toNote("/text"),
                request.scoring.constant("/scoring"),
            )
        return ReferenceBody(run.publish(context, keyOf(key)) { wod.copy(id = it) }.orRefuse().value)
    }

    @DeleteMapping("/v1/wods/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun withdraw(
        context: RequestContext,
        @PathVariable id: String,
    ) = run.withdraw(context, idOf(id)).orRefuse()

    @PutMapping("/v1/wods/{id}/result")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun note(
        context: RequestContext,
        @PathVariable id: String,
        @RequestBody request: ResultRequest,
    ) {
        val value = request.value.orWrong("/value")
        val score = within("/value") { Score(value, request.finished ?: true, request.scaled ?: false) }
        run.note(context, idOf(id), score).orRefuse()
    }

    @DeleteMapping("/v1/wods/{id}/result")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun forget(
        context: RequestContext,
        @PathVariable id: String,
    ) = run.forget(context, idOf(id)).orRefuse()

    @GetMapping("/v1/wods/{id}/leaderboard")
    fun leaderboard(
        context: RequestContext,
        @PathVariable id: String,
    ): LeaderboardBody = boards.ofWod(context, idOf(id)).orRefuse().toBody(context.reader)

    private fun idOf(id: String) = parsed("id") { WodId.parse(id) }
}

/** Implements the benchmarks and who is seen of `contracts/openapi/training/v1.yaml`. */
@RestController
class BenchmarkController(
    private val keep: KeepBenchmarks,
    private val boards: ShowLeaderboards,
) {
    @GetMapping("/v1/benchmarks")
    fun all() = ItemsBody(Benchmark.entries.map { BenchmarkBody(it.name, it.scoring.name, it.segments) })

    @GetMapping("/v1/benchmarks/{code}/results")
    fun mine(
        context: RequestContext,
        @PathVariable code: String,
    ) = ItemsBody(keep.mine(context, benchmarkOf(code)).map { it.toBody() })

    @PostMapping("/v1/benchmarks/{code}/results")
    @ResponseStatus(HttpStatus.CREATED)
    fun note(
        context: RequestContext,
        @PathVariable code: String,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: BenchmarkResultRequest,
    ): ReferenceBody {
        if (request.value != null && request.value < 0) throw violation("/value", "is negative")
        val attempt =
            Attempt(
                request.on.orWrong("/on"),
                request.value,
                request.finished ?: true,
                request.scaled ?: false,
                request.splits.orEmpty(),
            )
        return ReferenceBody(keep.note(context, keyOf(key), benchmarkOf(code), attempt).orRefuse().value)
    }

    @DeleteMapping("/v1/benchmarks/{code}/results/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun forget(
        context: RequestContext,
        @PathVariable code: String,
        @PathVariable id: String,
    ) = keep.forget(context, benchmarkOf(code), parsed("id") { ResultId.parse(id) }).orRefuse()

    @GetMapping("/v1/benchmarks/{code}/leaderboard")
    fun leaderboard(
        context: RequestContext,
        @PathVariable code: String,
    ): LeaderboardBody = boards.ofBenchmark(context, benchmarkOf(code)).toBody(context.reader)

    @GetMapping("/v1/me/leaderboards")
    fun visibility(context: RequestContext): VisibilityBody {
        val name = boards.visibleAs(context).orRefuse()
        return VisibilityBody(name != null, name?.value)
    }

    @PutMapping("/v1/me/leaderboards")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun change(
        context: RequestContext,
        @RequestBody request: VisibilityBody,
    ) = boards.change(context, request.shown.orWrong("/shown"), request.name?.toLabel("/name")).orRefuse()

    private fun benchmarkOf(code: String) =
        Benchmark.entries.find { it.name == code } ?: throw problem(Refusal.NOT_FOUND)
}

private val RequestContext.reader get() = (actor as? Actor.User)?.id
