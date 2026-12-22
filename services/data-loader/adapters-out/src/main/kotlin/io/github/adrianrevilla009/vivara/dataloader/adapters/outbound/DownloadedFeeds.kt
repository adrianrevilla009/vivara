package io.github.adrianrevilla009.vivara.dataloader.adapters.outbound

import io.github.adrianrevilla009.vivara.dataloader.application.Feeds
import io.github.adrianrevilla009.vivara.dataloader.domain.Source
import io.github.adrianrevilla009.vivara.dataloader.domain.SourceRecord
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Component
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Where each source is; one without files is not offered. */
@ConfigurationProperties("vivara.feeds")
data class FeedProperties(
    val usda: List<URI> = emptyList(),
    val openFoodFacts: List<URI> = emptyList(),
    /** Tags of Open Food Facts, such as `en:spain`. */
    val countries: Set<String> = setOf("en:spain"),
    /** For one file; `/tmp` of the pod has to hold it. */
    val mostBytes: Long = 1_900_000_000,
    val longestDownload: Duration = Duration.ofHours(1),
)

/**
 * Downloads a file first and reads it then: a source would close a connection
 * that waits for our database. The addresses come from the configuration only.
 */
@Component
@EnableConfigurationProperties(FeedProperties::class)
class DownloadedFeeds(
    private val properties: FeedProperties,
) : Feeds {
    private val http =
        HttpClient
            .newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(CONNECT_SECONDS))
            .build()

    override fun offers(source: Source) = files(source).isNotEmpty()

    override fun read(
        source: Source,
        consume: (SourceRecord) -> Unit,
    ) = files(source).forEach { address ->
        val file = Files.createTempFile("feed", null)
        try {
            downloadInTime(address, file)
            Files.newInputStream(file).buffered().use { format(source).read(it, consume) }
        } finally {
            Files.delete(file)
        }
    }

    private fun files(source: Source): List<URI> =
        when (source) {
            Source.USDA -> properties.usda
            Source.OPEN_FOOD_FACTS -> properties.openFoodFacts
            Source.BEDCA, Source.AESAN -> emptyList()
        }

    private fun format(source: Source): Format =
        when (source) {
            Source.USDA -> UsdaFormat
            Source.OPEN_FOOD_FACTS -> OpenFoodFactsFormat(properties.countries)
            Source.BEDCA, Source.AESAN -> error("$source has no files")
        }

    /** The client's own time limit ends with the first byte of the answer; a file can stall after that. */
    private fun downloadInTime(
        address: URI,
        file: Path,
    ) {
        val executor = Executors.newVirtualThreadPerTaskExecutor()
        try {
            val task = executor.submit { download(address, file) }
            executor.shutdown()
            if (!executor.awaitTermination(properties.longestDownload.toMillis(), TimeUnit.MILLISECONDS)) {
                throw IOException("$address took longer than ${properties.longestDownload}")
            }
            task.get()
        } catch (failure: ExecutionException) {
            throw IOException(failure.cause?.message, failure)
        } finally {
            executor.shutdownNow()
        }
    }

    private fun download(
        address: URI,
        file: Path,
    ) {
        val request =
            HttpRequest
                .newBuilder(address)
                .timeout(properties.longestDownload)
                .header("User-Agent", "vivara-data-loader")
                .build()
        val response = http.send(request, BodyHandlers.ofInputStream())
        response.body().use { body ->
            if (response.statusCode() != OK) throw IOException("$address answered with status ${response.statusCode()}")
            save(body, file)
        }
    }

    private fun save(
        body: InputStream,
        file: Path,
    ) = Files.newOutputStream(file).use { out ->
        val buffer = ByteArray(BUFFER)
        var total = 0L
        while (true) {
            val count = body.read(buffer)
            if (count < 0) break
            total += count
            if (total > properties.mostBytes) throw IOException("The file is larger than ${properties.mostBytes} bytes")
            out.write(buffer, 0, count)
        }
    }

    private companion object {
        const val CONNECT_SECONDS = 20L
        const val BUFFER = 65_536
        const val OK = 200
    }
}
