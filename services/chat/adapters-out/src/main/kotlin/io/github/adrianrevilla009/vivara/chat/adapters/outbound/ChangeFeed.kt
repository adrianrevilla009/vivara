package io.github.adrianrevilla009.vivara.chat.adapters.outbound

import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.Aggregates.match
import com.mongodb.client.model.Filters.`in`
import com.mongodb.client.model.changestream.FullDocument
import io.github.adrianrevilla009.vivara.chat.application.Listen
import io.github.adrianrevilla009.vivara.chat.domain.ConversationId
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import org.bson.Document
import org.slf4j.LoggerFactory
import org.springframework.context.SmartLifecycle
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * Tells whoever listens at this instance which conversations change, whichever instance changed them. It holds no
 * position: after a break it asks everybody to look again, which finds whatever happened in between.
 */
@Component
class ChangeFeed(
    private val database: MongoDatabase,
    private val listen: Listen,
    private val time: TimeSource,
) : SmartLifecycle {
    @Volatile
    private var running = false
    private var worker: Thread? = null

    override fun start() {
        running = true
        worker = Thread.ofVirtual().name("change-feed").start(::follow)
    }

    /** The feed looks up every second. */
    override fun stop() {
        running = false
        worker?.join(LONGEST_GOODBYE)
    }

    override fun isRunning() = running

    private fun follow() {
        while (running) {
            // Whatever it is: when this thread ends, nobody at this instance hears anything any more.
            runCatching { watch() }.onFailure {
                LOG.warn("The changes of conversations are not heard, trying again", it)
                Thread.sleep(PAUSE)
            }
        }
    }

    private fun watch() {
        val changes = listOf(match(`in`("operationType", "insert", "update")))
        database
            .getCollection(CONVERSATIONS)
            .watch(changes)
            .fullDocument(FullDocument.UPDATE_LOOKUP)
            .maxAwaitTime(1, TimeUnit.SECONDS)
            .cursor()
            .use { cursor ->
                listen.lookAgain()
                while (running) cursor.tryNext()?.fullDocument?.let(::tell)
            }
    }

    private fun tell(conversation: Document) {
        // Whoever has just left is told too, so their list loses it at once; later it is none of their business.
        val lately = time.now() - LATELY
        val people =
            conversation
                .getList("members", Document::class.java)
                .filter { member -> member.getDate("leftAt")?.toInstant()?.let { it > lately } ?: true }
                .map { ActorId(it.uuid("id")) }
        listen.changed(
            TenantId(conversation.uuid(TENANT)),
            people,
            ConversationId(conversation.uuid("_id")),
        )
    }

    private companion object {
        val LOG = LoggerFactory.getLogger(ChangeFeed::class.java)
        val LATELY: Duration = Duration.ofSeconds(5)
        val PAUSE: Duration = Duration.ofSeconds(1)
        val LONGEST_GOODBYE: Duration = Duration.ofSeconds(5)
    }
}
