package io.github.adrianrevilla009.vivara.training.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.training.application.GivePrograms
import io.github.adrianrevilla009.vivara.training.application.KeepPrograms
import io.github.adrianrevilla009.vivara.training.domain.AssignmentId
import io.github.adrianrevilla009.vivara.training.domain.Person
import io.github.adrianrevilla009.vivara.training.domain.Program
import io.github.adrianrevilla009.vivara.training.domain.ProgramId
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

/** Implements the programs of `contracts/openapi/training/v1.yaml`. */
@RestController
class ProgramController(
    private val keep: KeepPrograms,
    private val give: GivePrograms,
) {
    @GetMapping("/v1/programs")
    fun all(context: RequestContext) =
        ItemsBody(
            keep.all(context).orRefuse().map { ProgramLineBody(it.id.value, it.title.value, it.sessions.size) },
        )

    @PostMapping("/v1/programs")
    @ResponseStatus(HttpStatus.CREATED)
    fun add(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: ProgramRequest,
    ): ReferenceBody {
        val title = request.title.toLabel("/title")
        return ReferenceBody(keep.add(context, keyOf(key), title, request.toSessions()).orRefuse().value)
    }

    @GetMapping("/v1/programs/{id}")
    fun find(
        context: RequestContext,
        @PathVariable id: String,
    ): ProgramBody = keep.find(context, idOf(id)).orRefuse().toBody()

    @PutMapping("/v1/programs/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun change(
        context: RequestContext,
        @PathVariable id: String,
        @RequestBody request: ProgramRequest,
    ) {
        val sessions = Program.inOrder(request.toSessions())
        keep.change(context, Program(idOf(id), request.title.toLabel("/title"), sessions)).orRefuse()
    }

    @DeleteMapping("/v1/programs/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun remove(
        context: RequestContext,
        @PathVariable id: String,
    ) = keep.remove(context, idOf(id)).orRefuse()

    @PostMapping("/v1/programs/{id}/assignments")
    @ResponseStatus(HttpStatus.CREATED)
    fun give(
        context: RequestContext,
        @PathVariable id: String,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestBody request: AssignmentRequest,
    ): ReferenceBody {
        val person = Person(ActorId(request.personId.orWrong("/personId")), request.name.toLabel("/name"))
        val startsOn = request.startsOn.orWrong("/startsOn")
        return ReferenceBody(give.give(context, keyOf(key), idOf(id), person, startsOn).orRefuse().value)
    }

    @GetMapping("/v1/assignments")
    fun given(context: RequestContext) = ItemsBody(give.given(context).orRefuse().map { it.toBody() })

    @DeleteMapping("/v1/assignments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun end(
        context: RequestContext,
        @PathVariable id: String,
    ) = give.end(context, parsed("id") { AssignmentId.parse(id) }).orRefuse()

    @GetMapping("/v1/me/programs")
    fun mine(context: RequestContext) = ItemsBody(give.mine(context).map { it.toMine() })

    private fun idOf(id: String) = parsed("id") { ProgramId.parse(id) }
}
