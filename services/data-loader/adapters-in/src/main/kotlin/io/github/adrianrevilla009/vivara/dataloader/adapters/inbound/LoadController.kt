package io.github.adrianrevilla009.vivara.dataloader.adapters.inbound

import io.github.adrianrevilla009.vivara.dataloader.application.LoadFoods
import io.github.adrianrevilla009.vivara.dataloader.application.Refusal
import io.github.adrianrevilla009.vivara.dataloader.domain.Run
import io.github.adrianrevilla009.vivara.dataloader.domain.RunId
import io.github.adrianrevilla009.vivara.dataloader.domain.Source
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCategory
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCode
import io.github.adrianrevilla009.vivara.platform.errors.FieldViolation
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

data class StartLoadRequest(
    val source: String?,
)

data class StartedResponse(
    val id: UUID,
)

data class LoadResponse(
    val id: UUID,
    val source: String,
    val state: String,
    val startedAt: Instant,
    val finishedAt: Instant?,
    val read: Long,
    val rejected: Long,
    val sent: Long,
    val failure: String?,
)

data class LoadListResponse(
    val items: List<LoadResponse>,
)

data class RejectedResponse(
    val position: Long,
    val sourceId: String,
    val defect: String,
)

data class RejectedPageResponse(
    val items: List<RejectedResponse>,
    val next: String?,
)

private fun Run.toResponse() =
    LoadResponse(
        id.value,
        source.name,
        state.name,
        startedAt,
        finishedAt,
        tally.read,
        tally.rejected,
        tally.sent,
        failure,
    )

/** Implements `contracts/openapi/data-loader/v1.yaml`. For operators only. */
@RestController
@RequestMapping("/v1/root/loads")
class LoadController(
    private val load: LoadFoods,
) {
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    fun start(
        operator: Actor.Operator,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: StartLoadRequest,
    ): StartedResponse {
        val source =
            Source.entries.find { it.name == request.source }
                ?: throw ValidationException(listOf(FieldViolation("/source", "is missing or not valid")))
        return when (val result = load.start(operator, parsed("Idempotency-Key") { IdempotencyKey(key) }, source)) {
            is Outcome.Success -> StartedResponse(result.value.value)
            is Outcome.Failure -> throw problem(result.error)
        }
    }

    @GetMapping
    fun latest(
        @Suppress("UNUSED_PARAMETER", "UnusedParameter") operator: Actor.Operator, // proves who asks
    ) = LoadListResponse(load.latest(LATEST).map { it.toResponse() })

    @GetMapping("/{id}/rejected")
    fun rejected(
        @Suppress("UNUSED_PARAMETER", "UnusedParameter") operator: Actor.Operator,
        @PathVariable id: String,
        @RequestParam(defaultValue = "0") cursor: String,
        @RequestParam(defaultValue = "50") limit: Int,
    ): RejectedPageResponse {
        val run = parsed("id") { RunId.parse(id) }
        val after = parsed("cursor") { cursor.toLong().also { require(it >= 0) } }
        val most = parsed("limit") { limit.also { require(it in 1..MOST) } }
        val items =
            load.rejected(run, after, most)
                ?: throw PlatformException(PlatformErrors.NOT_FOUND, "There is no such load.")
        return RejectedPageResponse(
            items.map { RejectedResponse(it.position, it.sourceId, it.defect.name) },
            items.lastOrNull()?.takeIf { items.size == most }?.let { "${it.position}" },
        )
    }

    private fun problem(refusal: Refusal) =
        when (refusal) {
            Refusal.NOT_OFFERED -> {
                PlatformException(NOT_OFFERED, "This installation does not load that source.")
            }

            Refusal.ALREADY_RUNNING -> {
                PlatformException(ALREADY_RUNNING, "This source is being loaded already.")
            }

            Refusal.KEY_REUSED -> {
                PlatformException(
                    PlatformErrors.IDEMPOTENCY_KEY_REUSED,
                    "This Idempotency-Key was already used for a different request.",
                )
            }
        }

    private fun <T> parsed(
        parameter: String,
        parse: () -> T,
    ): T =
        try {
            parse()
        } catch (failure: IllegalArgumentException) {
            throw PlatformException(PlatformErrors.INVALID_REQUEST, "'$parameter' is not valid.", cause = failure)
        }

    private companion object {
        const val LATEST = 50
        const val MOST = 200
        val NOT_OFFERED = ErrorCode("data-loader", "source-not-offered", ErrorCategory.CONFLICT)
        val ALREADY_RUNNING = ErrorCode("data-loader", "already-running", ErrorCategory.CONFLICT)
    }
}
