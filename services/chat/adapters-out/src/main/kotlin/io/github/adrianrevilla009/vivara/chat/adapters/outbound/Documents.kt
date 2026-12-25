package io.github.adrianrevilla009.vivara.chat.adapters.outbound

import com.mongodb.MongoException
import com.mongodb.MongoException.TRANSIENT_TRANSACTION_ERROR_LABEL
import com.mongodb.MongoSocketException
import com.mongodb.MongoTimeoutException
import com.mongodb.ReadConcern
import com.mongodb.TransactionOptions
import com.mongodb.WriteConcern
import com.mongodb.client.ClientSession
import com.mongodb.client.FindIterable
import com.mongodb.client.MongoClient
import com.mongodb.client.MongoCollection
import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.ReplaceOptions
import com.mongodb.client.model.UpdateOptions
import io.github.adrianrevilla009.vivara.chat.application.Work
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import org.bson.Document
import org.bson.conversions.Bson
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.UUID
import kotlin.random.Random

internal const val TENANT = "tenant_id"

/**
 * MongoDB has no row-level security, so this class takes its place: outside of [run] there is no collection, and
 * every collection it hands out adds the tenant to whatever is asked, changed or stored.
 */
@Component
class TenantDocuments(
    private val client: MongoClient,
    private val database: MongoDatabase,
) : Work {
    private class Scope(
        val session: ClientSession,
        val tenant: TenantId,
    )

    private val scope = ThreadLocal<Scope>()

    /**
     * Runs [work] again when another transaction was faster. The driver could do that, but it also goes on for two
     * minutes when the database is away, and nobody waits that long for an answer.
     */
    override fun <T : Any> run(
        tenant: TenantId,
        work: () -> T,
    ): T {
        check(scope.get() == null) { "This is in a transaction already" }
        return client.startSession().use { session ->
            scope.set(Scope(session, tenant))
            try {
                session.untilFastEnough(work)
            } finally {
                scope.remove()
            }
        }
    }

    private fun <T : Any> ClientSession.untilFastEnough(work: () -> T): T {
        val end = System.nanoTime() + LONGEST.toNanos()
        while (true) {
            try {
                return once(work)
            } catch (failure: MongoException) {
                if (!failure.isConflict || System.nanoTime() > end) throw failure
            }
            // Not all of them at the same moment again.
            Thread.sleep(Random.nextLong(MOST_PAUSE))
        }
    }

    private fun <T : Any> ClientSession.once(work: () -> T): T {
        startTransaction(SAFE)
        try {
            return work().also { commitTransaction() }
        } finally {
            if (hasActiveTransaction()) abortTransaction()
        }
    }

    private val MongoException.isConflict
        get() =
            hasErrorLabel(TRANSIENT_TRANSACTION_ERROR_LABEL) &&
                this !is MongoSocketException && this !is MongoTimeoutException

    internal fun collection(name: String): TenantCollection {
        val now = checkNotNull(scope.get()) { "Documents are read and written in a transaction of one tenant" }
        return TenantCollection(database.getCollection(name), now.session, now.tenant)
    }

    private companion object {
        val LONGEST: Duration = Duration.ofSeconds(10)
        const val MOST_PAUSE = 50L

        /** Reads see one moment, and what was written survives. */
        val SAFE: TransactionOptions =
            TransactionOptions
                .builder()
                .readConcern(ReadConcern.SNAPSHOT)
                .writeConcern(WriteConcern.MAJORITY)
                .build()
    }
}

/** The documents of one tenant. */
internal class TenantCollection(
    private val all: MongoCollection<Document>,
    private val session: ClientSession,
    private val tenant: TenantId,
) {
    private fun mine(filter: Bson) = and(eq(TENANT, "$tenant"), filter)

    private fun owned(document: Document) = Document(document).append(TENANT, "$tenant")

    fun find(filter: Bson): FindIterable<Document> = all.find(session, mine(filter))

    fun first(filter: Bson): Document? = find(filter).first()

    fun count(filter: Bson): Long = all.countDocuments(session, mine(filter))

    fun add(document: Document) {
        all.insertOne(session, owned(document))
    }

    fun put(
        filter: Bson,
        document: Document,
    ) {
        all.replaceOne(session, mine(filter), owned(document), ReplaceOptions().upsert(true))
    }

    fun change(
        filter: Bson,
        change: Bson,
        orAdd: Boolean = false,
    ): Boolean {
        val result = all.updateOne(session, mine(filter), change, UpdateOptions().upsert(orAdd))
        return result.matchedCount > 0 || result.upsertedId != null
    }

    /** [change] sees each document as it is, so new values can be made of old ones. */
    fun changeAll(
        filter: Bson,
        change: List<Bson>,
    ) {
        all.updateMany(session, mine(filter), change)
    }

    fun remove(filter: Bson) {
        all.deleteOne(session, mine(filter))
    }
}

internal fun Document.uuid(field: String): UUID = UUID.fromString(getString(field))
