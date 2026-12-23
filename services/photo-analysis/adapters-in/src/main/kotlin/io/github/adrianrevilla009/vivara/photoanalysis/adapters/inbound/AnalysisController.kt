package io.github.adrianrevilla009.vivara.photoanalysis.adapters.inbound

import io.github.adrianrevilla009.vivara.photoanalysis.application.AskAboutFood
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Analysis
import io.github.adrianrevilla009.vivara.photoanalysis.domain.AnalysisId
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Eaten
import io.github.adrianrevilla009.vivara.photoanalysis.domain.FoodId
import io.github.adrianrevilla009.vivara.photoanalysis.domain.FoodName
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Grams
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Language
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Reading
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Sentence
import io.github.adrianrevilla009.vivara.photoanalysis.domain.State
import io.github.adrianrevilla009.vivara.photoanalysis.domain.Verdict
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import jakarta.servlet.http.HttpServletRequest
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
import java.time.Instant
import java.util.UUID

data class AskedBody(
    val id: UUID,
)

data class SentenceRequest(
    val text: String?,
    val after: UUID?,
)

data class CandidateBody(
    val name: String,
    val grams: Int,
    val confidence: Int,
)

data class AnalysisBody(
    val id: UUID,
    val kind: String,
    val state: String,
    val why: String?,
    val candidates: List<CandidateBody>,
)

data class EatenBody(
    val candidate: Int?,
    val name: String?,
    val grams: Int?,
    val foodId: UUID?,
)

data class VerdictRequest(
    val eaten: List<EatenBody>?,
)

data class AllowanceBody(
    val leftToday: Int,
    val leftThisMonth: Int,
)

/** Implements `contracts/openapi/photo-analysis/v1.yaml`. */
@RestController
class AnalysisController(
    private val ask: AskAboutFood,
    private val time: TimeSource,
) {
    @PostMapping("/v1/photos", consumes = ["image/jpeg", "image/png"])
    @ResponseStatus(HttpStatus.ACCEPTED)
    fun askAboutPhoto(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestParam language: String,
        photo: HttpServletRequest,
    ): AskedBody {
        val file = photo.inputStream.readNBytes(MOST_BYTES + 1)
        if (file.size > MOST_BYTES) throw PlatformException(PlatformErrors.INVALID_REQUEST, "The photo is too large.")
        return AskedBody(ask.photo(context, keyOf(key), file, languageOf(language)).orRefuse().value)
    }

    @PostMapping("/v1/sentences")
    @ResponseStatus(HttpStatus.ACCEPTED)
    fun askAboutSentence(
        context: RequestContext,
        @RequestHeader("Idempotency-Key") key: String,
        @RequestParam language: String,
        @RequestBody request: SentenceRequest,
    ): AskedBody {
        val sentence = request.text?.let(Sentence::of).orWrong("/text")
        val after = request.after?.let(::AnalysisId)
        return AskedBody(ask.sentence(context, keyOf(key), sentence, languageOf(language), after).orRefuse().value)
    }

    @GetMapping("/v1/analyses/{id}")
    fun find(
        context: RequestContext,
        @PathVariable id: String,
    ): AnalysisBody = ask.find(context, idOf(id)).orRefuse().toBody()

    @DeleteMapping("/v1/analyses/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun remove(
        context: RequestContext,
        @PathVariable id: String,
    ) = ask.remove(context, idOf(id))

    @PutMapping("/v1/analyses/{id}/verdict")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun judge(
        context: RequestContext,
        @PathVariable id: String,
        @RequestBody request: VerdictRequest,
    ) = ask.judge(context, idOf(id), request.toVerdict(time.now())).orRefuse()

    @GetMapping("/v1/allowance")
    fun allowance(context: RequestContext): AllowanceBody =
        ask.allowance(context).let { AllowanceBody(it.leftToday, it.leftThisMonth) }

    private fun idOf(id: String) = parsed("id") { AnalysisId.parse(id) }

    private fun keyOf(key: String) = parsed("Idempotency-Key") { IdempotencyKey(key) }

    private fun languageOf(code: String) = parsed("language") { Language.of(code) }

    private companion object {
        const val MOST_BYTES = 2 * 1024 * 1024
    }
}

private fun VerdictRequest.toVerdict(at: Instant): Verdict {
    val foods = eaten?.takeIf { it.size <= Reading.MOST * 2 }.orWrong("/eaten")
    val named = foods.mapNotNull { it.candidate }
    if (named.size != named.distinct().size) throw violation("/eaten", "names a candidate twice")
    return Verdict(
        foods.mapIndexed { index, food ->
            Eaten(
                food.candidate,
                food.name?.let(FoodName::of).orWrong("/eaten/$index/name"),
                Grams.of(food.grams).orWrong("/eaten/$index/grams"),
                food.foodId?.let(::FoodId),
            )
        },
        at,
    )
}

private fun Analysis.toBody() =
    AnalysisBody(
        id = id.value,
        kind = kind.name,
        state =
            when (state) {
                is State.Waiting -> "WAITING"
                is State.Read -> "READ"
                is State.Failed -> "FAILED"
            },
        why = (state as? State.Failed)?.why?.name,
        candidates = candidates.map { CandidateBody(it.name.value, it.grams.value, it.confidence.percent) },
    )
