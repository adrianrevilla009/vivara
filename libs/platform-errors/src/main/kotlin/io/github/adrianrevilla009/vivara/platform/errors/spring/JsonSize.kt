package io.github.adrianrevilla009.vivara.platform.errors.spring

import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.servlet.HandlerExceptionResolver
import java.io.ByteArrayInputStream

/**
 * Refuses JSON that is larger than [LARGEST] before anybody builds objects from it, which take many times its
 * size. Files are none of its business: who takes them counts for itself.
 */
internal class JsonSize(
    private val errors: HandlerExceptionResolver,
) : OncePerRequestFilter() {
    override fun shouldNotFilter(request: HttpServletRequest) =
        request.contentType?.substringBefore(';')?.endsWith("json", ignoreCase = true) != true

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain,
    ) {
        // Not every sender says how much is coming, so this counts.
        val body = if (request.contentLengthLong > LARGEST) null else request.inputStream.readNBytes(LARGEST + 1)
        if (body == null || body.size > LARGEST) {
            val refusal = PlatformException(PlatformErrors.TOO_LARGE, "A request has at most 1 MB.")
            errors.resolveException(request, response, null, refusal)
        } else {
            chain.doFilter(WithBody(request, body), response)
        }
    }

    private class WithBody(
        request: HttpServletRequest,
        body: ByteArray,
    ) : HttpServletRequestWrapper(request) {
        private val content = Content(ByteArrayInputStream(body))

        override fun getInputStream(): ServletInputStream = content

        override fun getReader() = content.bufferedReader(characterEncoding?.let(::charset) ?: Charsets.UTF_8)
    }

    private class Content(
        private val bytes: ByteArrayInputStream,
    ) : ServletInputStream() {
        override fun read() = bytes.read()

        override fun read(
            into: ByteArray,
            offset: Int,
            length: Int,
        ) = bytes.read(into, offset, length)

        override fun isFinished() = bytes.available() == 0

        override fun isReady() = true

        override fun setReadListener(listener: ReadListener) = error("Everything is here already")
    }

    internal companion object {
        const val LARGEST = 1_000_000
    }
}
