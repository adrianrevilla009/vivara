package io.github.adrianrevilla009.vivara.notification.adapters.inbound

import io.github.adrianrevilla009.vivara.notification.application.Failure
import io.github.adrianrevilla009.vivara.notification.application.OperateMessages
import io.github.adrianrevilla009.vivara.notification.domain.MessageId
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

data class FailureResponse(
    val id: UUID,
    val tenantId: UUID,
    val kind: String,
    val channel: String,
    val dueAt: Instant,
    val expiresAt: Instant,
    val attempts: Int,
    val reason: String,
)

data class FailurePage(
    val items: List<FailureResponse>,
    val next: UUID?,
)

private fun Failure.toResponse() =
    FailureResponse(
        message.id.value,
        message.reader.tenant.value,
        message.kind.name,
        message.channel.name,
        message.dueAt,
        message.expiresAt,
        message.attempts,
        reason,
    )

/** Operators see what failed and send it again; whom it was for stays out of it. */
@RestController
@RequestMapping("/v1/root/failed-messages")
class RootMessageController(
    private val operate: OperateMessages,
) {
    @GetMapping
    fun failed(
        operator: Actor.Operator,
        @RequestParam cursor: UUID?,
        @RequestParam(defaultValue = "50") limit: Int,
    ): FailurePage {
        if (limit !in LIMITS) throw PlatformException(PlatformErrors.INVALID_REQUEST, "'limit' is not valid.")
        val items = operate.failed(operator, cursor?.let(::MessageId), limit).map { it.toResponse() }
        return FailurePage(items, items.lastOrNull()?.id?.takeIf { items.size == limit })
    }

    @PostMapping("/{id}/retry")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun retry(
        operator: Actor.Operator,
        @PathVariable id: UUID,
    ) = operate.retry(operator, MessageId(id)).orRefuse()

    private companion object {
        val LIMITS = 1..200
    }
}
