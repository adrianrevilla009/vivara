package io.github.adrianrevilla009.vivara.chat.adapters.inbound

import io.github.adrianrevilla009.vivara.chat.application.Converse
import io.github.adrianrevilla009.vivara.chat.application.KeepGroups
import io.github.adrianrevilla009.vivara.chat.application.KnowPeople
import io.github.adrianrevilla009.vivara.chat.application.person
import io.github.adrianrevilla009.vivara.chat.domain.ConversationId
import io.github.adrianrevilla009.vivara.chat.domain.Label
import io.github.adrianrevilla009.vivara.chat.domain.SenderKey
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.paging.Cursor
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageRequest
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.platform.security.SignedInPerson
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

/** Implements the people and conversations of `contracts/openapi/chat/v1.yaml`. */
@RestController
class ConversationController(
    private val know: KnowPeople,
    private val groups: KeepGroups,
    private val converse: Converse,
) {
    @PutMapping("/v1/me/profile")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun introduce(
        context: RequestContext,
        me: SignedInPerson,
    ) = know.introduce(context, me.label())

    @GetMapping("/v1/people")
    fun people(context: RequestContext): ItemsBody<PersonBody> = ItemsBody(know.staff(context).map { it.toBody() })

    @PutMapping("/v1/people/{id}/conversation")
    fun writeTo(
        context: RequestContext,
        me: SignedInPerson,
        @PathVariable id: String,
        @RequestBody request: WriteToRequest,
    ): ReferenceBody = ReferenceBody(know.writeTo(context, me.label(), personOf(id), request.label()).orRefuse().value)

    @GetMapping("/v1/conversations")
    fun mine(
        context: RequestContext,
        @RequestParam cursor: String?,
        @RequestParam limit: Int?,
    ): PageBody<ConversationBody> {
        val page = PageRequest(cursor?.let { parsed("cursor") { Cursor(it) } }, sizeOf(limit))
        val found = converse.mine(context, page)
        return PageBody(found.items.map { it.toBody(context.person) }, found.next?.value)
    }

    @PostMapping("/v1/conversations")
    @ResponseStatus(HttpStatus.CREATED)
    fun begin(
        context: RequestContext,
        me: SignedInPerson,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: NewGroupRequest,
    ): ReferenceBody {
        val title = request.title?.let(Label::of).orWrong("/title")
        return ReferenceBody(groups.begin(context, keyOf(key), me.label(), title, request.people()).orRefuse().value)
    }

    @GetMapping("/v1/conversations/{id}")
    fun find(
        context: RequestContext,
        @PathVariable id: String,
    ): ConversationBody = converse.find(context, idOf(id)).orRefuse().toBody(context.person)

    @PutMapping("/v1/conversations/{id}/members/{person}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun add(
        context: RequestContext,
        @PathVariable id: String,
        @PathVariable person: String,
        @RequestBody request: WriteToRequest,
    ) = groups.add(context, idOf(id), personOf(person), request.label()).orRefuse()

    @DeleteMapping("/v1/conversations/{id}/members/{person}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun remove(
        context: RequestContext,
        @PathVariable id: String,
        @PathVariable person: String,
    ) = groups.remove(context, idOf(id), personOf(person)).orRefuse()

    private fun personOf(id: String) = parsed("person") { ActorId.parse(id) }
}

internal fun idOf(id: String) = parsed("id") { ConversationId.parse(id) }

internal fun keyOf(key: String) = parsed("Idempotency-Key") { SenderKey.of(key) }

internal fun sizeOf(limit: Int?) = limit?.let { parsed("limit") { PageSize(it) } } ?: PageSize.DEFAULT
