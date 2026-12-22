package io.github.adrianrevilla009.vivara.nutrition.adapters.inbound

import io.github.adrianrevilla009.vivara.nutrition.application.KeepDiary
import io.github.adrianrevilla009.vivara.nutrition.domain.EntryId
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/** Implements the diary of `contracts/openapi/nutrition/v1.yaml`. */
@RestController
class DiaryController(
    private val diary: KeepDiary,
) {
    @GetMapping("/v1/diary/{date}")
    fun day(
        context: RequestContext,
        @PathVariable date: String,
    ): DayResponse = diary.day(context, parsed("date") { diaryDate(date) }).toResponse()

    @PostMapping("/v1/diary/{date}/entries")
    @ResponseStatus(HttpStatus.CREATED)
    fun log(
        context: RequestContext,
        @PathVariable date: String,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: LogRequest,
    ): LoggedResponse {
        val meal = meal(request.meal, "/meal").orWrong("/meal")
        val id = diary.log(context, keyOf(key), parsed("date") { diaryDate(date) }, meal, request.toIntake()).orRefuse()
        return LoggedResponse(id.value)
    }

    @PostMapping("/v1/diary/{date}/copies")
    @ResponseStatus(HttpStatus.CREATED)
    fun copy(
        context: RequestContext,
        @PathVariable date: String,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: CopyRequest,
    ): CopiedResponse {
        val to = parsed("date") { diaryDate(date) }
        return CopiedResponse(diary.copy(context, keyOf(key), to, request.toCopy()).orRefuse())
    }

    @PutMapping("/v1/entries/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun change(
        context: RequestContext,
        @PathVariable id: String,
        @RequestBody request: ChangeRequest,
    ) = diary.change(context, entryId(id), request.toChange()).orRefuse()

    @DeleteMapping("/v1/entries/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun remove(
        context: RequestContext,
        @PathVariable id: String,
    ) = diary.remove(context, entryId(id)).orRefuse()

    private fun entryId(id: String) = parsed("id") { EntryId.parse(id) }

    private fun keyOf(key: String) = parsed("Idempotency-Key") { IdempotencyKey(key) }
}
