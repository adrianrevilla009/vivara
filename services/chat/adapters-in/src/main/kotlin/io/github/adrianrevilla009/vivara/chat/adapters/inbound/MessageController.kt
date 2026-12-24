package io.github.adrianrevilla009.vivara.chat.adapters.inbound

import io.github.adrianrevilla009.vivara.chat.application.Converse
import io.github.adrianrevilla009.vivara.chat.application.Moderate
import io.github.adrianrevilla009.vivara.chat.application.Part
import io.github.adrianrevilla009.vivara.chat.domain.ReportId
import io.github.adrianrevilla009.vivara.chat.domain.Words
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/** Implements the messages of `contracts/openapi/chat/v1.yaml` and what is decided about them. */
@RestController
class MessageController(
    private val converse: Converse,
    private val moderate: Moderate,
) {
    @GetMapping("/v1/conversations/{id}/messages")
    fun read(
        context: RequestContext,
        @PathVariable id: String,
        @RequestParam after: Long?,
        @RequestParam before: Long?,
        @RequestParam limit: Int?,
    ): ItemsBody<MessageBody> {
        val part =
            when {
                after != null -> Part.After(parsed("after") { after.takeIf { it >= 0 } })
                before != null -> Part.Before(parsed("before") { before.takeIf { it > 0 } })
                else -> Part.Before()
            }
        return ItemsBody(converse.read(context, idOf(id), part, sizeOf(limit).value).orRefuse().map { it.toBody() })
    }

    @PostMapping("/v1/conversations/{id}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    fun write(
        context: RequestContext,
        @PathVariable id: String,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: NewMessageRequest,
    ): MessageBody {
        val text = request.text?.let(Words::message).orWrong("/text")
        return converse.write(context, idOf(id), keyOf(key), text).orRefuse().toBody()
    }

    @PutMapping("/v1/conversations/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun mark(
        context: RequestContext,
        @PathVariable id: String,
        @RequestBody request: MarkRequest,
    ) {
        val number = request.number?.takeIf { it >= 0 }.orWrong("/number")
        converse.mark(context, idOf(id), number).orRefuse()
    }

    @PutMapping("/v1/conversations/{id}/messages/{number}/report")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun report(
        context: RequestContext,
        @PathVariable id: String,
        @PathVariable number: Long,
        @RequestBody request: ReportRequest,
    ) {
        val reason = request.reason?.let(Words::reason).orWrong("/reason")
        moderate.report(context, idOf(id), number, reason).orRefuse()
    }

    @GetMapping("/v1/reports")
    fun reports(context: RequestContext): ItemsBody<ReportBody> =
        ItemsBody(moderate.open(context).orRefuse().map { it.toBody() })

    @PutMapping("/v1/reports/{id}/decision")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun decide(
        context: RequestContext,
        @PathVariable id: String,
        @RequestBody request: DecisionRequest,
    ) {
        val report = parsed("id") { ReportId.parse(id) }
        moderate.decide(context, report, request.hide.orWrong("/hide")).orRefuse()
    }
}
