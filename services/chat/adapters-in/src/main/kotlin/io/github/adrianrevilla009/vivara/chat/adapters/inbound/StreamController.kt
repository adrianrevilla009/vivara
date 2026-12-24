package io.github.adrianrevilla009.vivara.chat.adapters.inbound

import io.github.adrianrevilla009.vivara.chat.application.Listen
import io.github.adrianrevilla009.vivara.chat.application.Listener
import io.github.adrianrevilla009.vivara.chat.application.person
import io.github.adrianrevilla009.vivara.chat.domain.ConversationId
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCategory
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCode
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.SmartLifecycle
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Server-sent events. Each stream is written by the virtual thread of its request, so a slow browser holds back
 * nobody else. It ends with the access token at the latest, and before the server stops.
 */
@RestController
class StreamController(
    private val listen: Listen,
    private val time: TimeSource,
    @param:Value("\${vivara.stream.longest:PT10M}") private val longest: Duration,
    @param:Value("\${vivara.stream.beat:PT15S}") private val beat: Duration,
) : SmartLifecycle {
    @Volatile
    private var running = false

    override fun start() {
        running = true
    }

    override fun stop() {
        running = false
    }

    override fun isRunning() = running

    @GetMapping("/v1/stream", produces = ["text/event-stream"])
    fun listen(
        context: RequestContext,
        @AuthenticationPrincipal token: Jwt,
        response: HttpServletResponse,
    ) {
        val news = News()
        val end = listOfNotNull(time.now() + longest, token.expiresAt).min()
        val leave = listen.join(context.tenantId, context.person, news) ?: throw TOO_MANY saying "Close another one."
        response.contentType = "text/event-stream;charset=UTF-8"
        response.setHeader("Cache-Control", "no-store")
        try {
            leave.use { response.pass(news, end) }
        } catch (_: IOException) {
            // The browser has gone, which is how most streams end.
        }
    }

    private fun HttpServletResponse.pass(
        news: News,
        end: Instant,
    ) {
        send("event: ready\ndata: {}\n\n")
        var sent = time.now()
        while (running && time.now() < end) {
            // Now and then something has to be said: it shows both sides whether the other is still there.
            val next = news.next() ?: STILL_HERE.takeIf { time.now() >= sent + beat }
            if (next != null) {
                send(next)
                sent = time.now()
            }
        }
    }

    private fun HttpServletResponse.send(text: String) {
        writer.write(text)
        flushBuffer()
    }

    private companion object {
        const val STILL_HERE = ": still here\n\n"
        val TOO_MANY = ErrorCode("chat", "too-many-streams", ErrorCategory.RATE_LIMITED)
    }
}

/** What one stream still has to say. When that is too much, one word says it all: look at everything again. */
internal class News : Listener {
    private val waiting = ArrayBlockingQueue<String>(MOST)

    override fun changed(conversation: ConversationId?) {
        val text = conversation?.let { "\"$it\"" } ?: "null"
        val event = "event: changed\ndata: {\"conversationId\":$text}\n\n"
        if (event !in waiting && !waiting.offer(event)) {
            waiting.clear()
            waiting.offer(EVERYTHING)
        }
    }

    /** Null when nothing happened for [PATIENCE]. */
    fun next(): String? = waiting.poll(PATIENCE.toMillis(), TimeUnit.MILLISECONDS)

    companion object {
        const val MOST = 50
        const val EVERYTHING = "event: changed\ndata: {\"conversationId\":null}\n\n"
        val PATIENCE: Duration = Duration.ofSeconds(1)
    }
}
