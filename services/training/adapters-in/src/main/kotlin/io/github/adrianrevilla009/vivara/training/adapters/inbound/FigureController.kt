package io.github.adrianrevilla009.vivara.training.adapters.inbound

import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.training.application.ImportHealth
import io.github.adrianrevilla009.vivara.training.application.KeepFigures
import io.github.adrianrevilla009.vivara.training.domain.FigureKind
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
import java.io.FilterInputStream
import java.io.InputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore

/** Implements the figures of `contracts/openapi/training/v1.yaml`. */
@RestController
class FigureController(
    private val keep: KeepFigures,
) {
    @GetMapping("/v1/figures")
    fun between(
        context: RequestContext,
        @RequestParam kind: String,
        @RequestParam from: LocalDate,
        @RequestParam to: LocalDate,
    ): ItemsBody<FigureBody> {
        checkDays(from, to)
        val figures = keep.between(context, kindOf(kind), from, to)
        return ItemsBody(figures.map { FigureBody(it.on, it.value, it.source.name) })
    }

    @PutMapping("/v1/figures/{kind}/{on}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun note(
        context: RequestContext,
        @PathVariable kind: String,
        @PathVariable on: LocalDate,
        @RequestBody request: FigureRequest,
    ) = keep.note(context, kindOf(kind), on, request.value.orWrong("/value")).orRefuse()

    @DeleteMapping("/v1/figures/{kind}/{on}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun remove(
        context: RequestContext,
        @PathVariable kind: String,
        @PathVariable on: LocalDate,
    ) = keep.remove(context, kindOf(kind), on).orRefuse()

    private fun kindOf(kind: String) = parsed("kind") { FigureKind.entries.find { it.name == kind } }
}

/** Reads the body of the request itself, so that a large file is never in memory or on a disk. */
@RestController
class ImportController(
    private val import: ImportHealth,
) {
    /** Reading a file is hard work and can take minutes. */
    private val places = Semaphore(MOST_AT_ONCE)
    private val reading = ConcurrentHashMap.newKeySet<Actor>()

    @PostMapping("/v1/imports", consumes = ["application/octet-stream"])
    fun import(
        context: RequestContext,
        @RequestParam timeZone: String,
        request: HttpServletRequest,
    ): ImportBody {
        val zone = parsed("timeZone") { ZoneId.of(timeZone).takeIf { timeZone in ZoneId.getAvailableZoneIds() } }
        if (request.contentLengthLong > LARGEST) throw tooLarge()
        val imported =
            oneAtATime(context.actor) {
                import.import(context, UpTo(LARGEST, request.inputStream), zone).orRefuse()
            }
        return ImportBody(imported.source.name, imported.workouts, imported.figures, imported.known)
    }

    private fun <T> oneAtATime(
        actor: Actor,
        read: () -> T,
    ): T {
        if (!reading.add(actor)) throw PlatformException(PlatformErrors.RATE_LIMITED, "Wait for your other file.")
        try {
            if (!places.tryAcquire()) throw PlatformException(PlatformErrors.UNAVAILABLE, "Try again in a minute.")
            try {
                return read()
            } finally {
                places.release()
            }
        } finally {
            reading -= actor
        }
    }

    internal companion object {
        const val LARGEST = 200_000_000L
        const val MOST_AT_ONCE = 3
    }
}

private fun tooLarge() = PlatformException(PlatformErrors.TOO_LARGE, "A file has at most 200 MB.")

/** For senders that do not say how much is coming. */
internal class UpTo(
    private var left: Long,
    input: InputStream,
) : FilterInputStream(input) {
    override fun read(): Int = super.read().also { if (it >= 0) count(1) }

    override fun read(
        into: ByteArray,
        offset: Int,
        length: Int,
    ): Int = super.read(into, offset, length).also { if (it > 0) count(it) }

    private fun count(bytes: Int) {
        left -= bytes
        if (left < 0) throw tooLarge()
    }
}
