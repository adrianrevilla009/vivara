package io.github.adrianrevilla009.vivara.chat.adapters.outbound

import com.mongodb.client.MongoClient
import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.Filters.exists
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes.ascending
import com.mongodb.client.model.Indexes.compoundIndex
import com.mongodb.client.model.Indexes.descending
import org.bson.conversions.Bson
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class Storage {
    /** Its indexes are there before anybody uses it: some of them keep rules. Making one again does nothing. */
    @Bean
    fun chatDatabase(
        client: MongoClient,
        @Value("\${vivara.database:chat}") name: String,
    ): MongoDatabase =
        client.getDatabase(name).also { database ->
            // Two people have one conversation, and a group is begun once.
            database.index(CONVERSATIONS, ascending(TENANT, "pair"), unique("pair"))
            database.index(CONVERSATIONS, ascending(TENANT, "begun"), unique("begun"))
            database.index(CONVERSATIONS, compoundIndex(ascending(TENANT, "here"), descending("activeAt", "_id")))
            database.index(CONVERSATIONS, ascending("tellAt"), IndexOptions().sparse(true))
            // Numbers have no doubles, and neither has what somebody sent twice.
            database.index(MESSAGES, ascending(TENANT, "conversation", "number"), IndexOptions().unique(true))
            database.index(MESSAGES, ascending(TENANT, "conversation", "author", "key"), IndexOptions().unique(true))
            database.index(MESSAGES, ascending(TENANT, "author", "writtenAt"))
            database.index(REPORTS, ascending(TENANT, "conversation", "number"), IndexOptions().unique(true))
            database.index(PEOPLE, ascending(TENANT, "person"), IndexOptions().unique(true))
        }

    private fun MongoDatabase.index(
        collection: String,
        keys: Bson,
        options: IndexOptions = IndexOptions(),
    ) {
        getCollection(collection).createIndex(keys, options)
    }

    private fun unique(field: String) = IndexOptions().unique(true).partialFilterExpression(exists(field))
}

internal const val CONVERSATIONS = "conversation"
internal const val MESSAGES = "message"
internal const val REPORTS = "report"
internal const val PEOPLE = "person"
internal const val OUTBOX = "outbox"
