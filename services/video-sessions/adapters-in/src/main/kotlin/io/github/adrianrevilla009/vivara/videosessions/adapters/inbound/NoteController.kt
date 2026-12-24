package io.github.adrianrevilla009.vivara.videosessions.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.videosessions.application.KeepNotes
import io.github.adrianrevilla009.vivara.videosessions.application.Summary
import io.github.adrianrevilla009.vivara.videosessions.domain.FreeText
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/** Implements the notes of `contracts/openapi/video-sessions/v1.yaml`. */
@RestController
@RequestMapping("/v1/appointments/{id}")
class NoteController(
    private val keep: KeepNotes,
) {
    @GetMapping("/answers")
    fun answers(
        context: RequestContext,
        @PathVariable id: String,
    ): ItemsBody<AnswerBody> =
        ItemsBody(
            keep.answers(context, idOf(id)).orRefuse().map { (question, answer) ->
                AnswerBody(question.value, answer.value)
            },
        )

    @PutMapping("/answers")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun answer(
        context: RequestContext,
        @PathVariable id: String,
        @RequestBody request: AnswersRequest,
    ) {
        val answers =
            request.answers.orWrong("/answers").mapIndexed { index, text ->
                FreeText.answer(text).orWrong("/answers/$index")
            }
        keep.answer(context, idOf(id), answers).orRefuse()
    }

    @GetMapping("/note")
    fun note(
        context: RequestContext,
        @PathVariable id: String,
    ) = TextBody(keep.note(context, idOf(id)).orRefuse().value)

    @PutMapping("/note")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun writeNote(
        context: RequestContext,
        @PathVariable id: String,
        @RequestBody request: TextBody,
    ) = keep.write(context, idOf(id), request.text?.let(FreeText::note).orWrong("/text")).orRefuse()

    @GetMapping("/summary")
    fun summary(
        context: RequestContext,
        @PathVariable id: String,
    ) = keep.summary(context, idOf(id)).orRefuse().let { SummaryBody(it.text.value, it.shared) }

    @PutMapping("/summary")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun writeSummary(
        context: RequestContext,
        @PathVariable id: String,
        @RequestBody request: SummaryBody,
    ) {
        val text = request.text?.let(FreeText::note).orWrong("/text")
        keep.write(context, idOf(id), Summary(text, request.shared.orWrong("/shared"))).orRefuse()
    }
}
