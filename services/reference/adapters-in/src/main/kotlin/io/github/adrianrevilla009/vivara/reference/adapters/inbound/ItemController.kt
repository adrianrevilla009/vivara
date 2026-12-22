package io.github.adrianrevilla009.vivara.reference.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.errors.FieldViolation
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageSize
import io.github.adrianrevilla009.vivara.reference.application.ItemQueries
import io.github.adrianrevilla009.vivara.reference.application.ItemView
import io.github.adrianrevilla009.vivara.reference.application.RegisterItem
import io.github.adrianrevilla009.vivara.reference.application.RegisterItemHandler
import io.github.adrianrevilla009.vivara.reference.domain.InvalidItemName
import io.github.adrianrevilla009.vivara.reference.domain.Item
import io.github.adrianrevilla009.vivara.reference.domain.ItemId
import io.github.adrianrevilla009.vivara.reference.domain.ItemName
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.net.URI
import java.time.Instant
import java.util.UUID

data class RegisterItemRequest(
    val name: String?,
)

data class RegisteredResponse(
    val id: UUID,
)

data class ItemResponse(
    val id: UUID,
    val name: String,
    val registeredAt: Instant,
)

data class ItemPageResponse(
    val items: List<ItemResponse>,
    val next: String?,
)

private fun Item.toResponse() = ItemResponse(id.value, name.value, registeredAt)

private fun ItemView.toListEntry() = ItemResponse(id.value, name, registeredAt)

/** Implements `contracts/openapi/reference/v1.yaml`. */
@RestController
@RequestMapping("/v1/items")
class ItemController(
    private val register: RegisterItemHandler,
    private val queries: ItemQueries,
) {
    @PostMapping
    fun register(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: RegisterItemRequest,
    ): ResponseEntity<RegisteredResponse> {
        val command = RegisterItem(parsed("Idempotency-Key") { IdempotencyKey(key) }, name(request))
        return when (val result = register.handle(context, command)) {
            is Outcome.Success -> {
                val id = result.value.value
                ResponseEntity.created(URI("/v1/items/$id")).body(RegisteredResponse(id))
            }

            is Outcome.Failure -> {
                throw PlatformException(
                    PlatformErrors.IDEMPOTENCY_KEY_REUSED,
                    "This Idempotency-Key was already used for a different request.",
                )
            }
        }
    }

    @GetMapping("/{id}")
    fun find(
        context: RequestContext,
        @PathVariable id: String,
    ): ItemResponse =
        queries.find(context, parsed("id") { ItemId.parse(id) })?.toResponse()
            ?: throw PlatformException(PlatformErrors.NOT_FOUND, "There is no such item.")

    @GetMapping
    fun newest(
        context: RequestContext,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(required = false) limit: Int?,
    ): ItemPageResponse {
        val after = cursor?.let { parsed("cursor") { ItemId.parse(it) } }
        val size = limit?.let { parsed("limit") { PageSize(it) } } ?: PageSize.DEFAULT
        val page = queries.newest(context, after, size)
        return ItemPageResponse(page.items.map { it.toListEntry() }, page.next?.value)
    }

    private fun name(request: RegisterItemRequest): ItemName =
        when (val name = ItemName.of(request.name.orEmpty())) {
            is Outcome.Success -> name.value
            is Outcome.Failure -> throw ValidationException(listOf(FieldViolation("/name", message(name.error))))
        }

    private fun message(problem: InvalidItemName) =
        when (problem) {
            InvalidItemName.BLANK -> "must not be blank"
            InvalidItemName.TOO_LONG -> "must have at most ${ItemName.MAX_LENGTH} characters"
            InvalidItemName.CONTROL_CHARACTER -> "must not contain control characters"
        }

    /** Parameters outside the body are 400s: the request itself is malformed. */
    private fun <T> parsed(
        parameter: String,
        parse: () -> T,
    ): T =
        try {
            parse()
        } catch (failure: IllegalArgumentException) {
            throw PlatformException(PlatformErrors.INVALID_REQUEST, "'$parameter' is not valid.", cause = failure)
        }
}
