package io.github.adrianrevilla009.vivara.chat.adapters.outbound

import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.exists
import com.mongodb.client.model.Filters.`in`
import com.mongodb.client.model.Filters.ne
import com.mongodb.client.model.Sorts.ascending
import com.mongodb.client.model.Updates.combine
import com.mongodb.client.model.Updates.inc
import com.mongodb.client.model.Updates.set
import io.github.adrianrevilla009.vivara.chat.application.Known
import io.github.adrianrevilla009.vivara.chat.application.People
import io.github.adrianrevilla009.vivara.chat.application.Standing
import io.github.adrianrevilla009.vivara.chat.domain.Person
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import org.bson.Document
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.Date

@Component
class MongoPeople(
    private val documents: TenantDocuments,
) : People {
    private val all get() = documents.collection(PEOPLE)

    private fun document(person: ActorId) = all.first(eq("person", "$person"))

    override fun find(person: ActorId): Known? =
        document(person)?.let { known ->
            Known(known.getString("name")?.let { known.label("name") }, known.standing(), known.isHere())
        }

    override fun staff(): List<Person> =
        all
            .find(and(`in`("standing", STAFF), ne("here", false), exists("name")))
            .sort(ascending("name"))
            .limit(MOST)
            .map { Person(ActorId(it.uuid("person")), it.label("name")) }
            .toList()

    override fun introduce(
        person: Person,
        standing: Standing,
    ) {
        val known = document(person.id)
        val changes =
            listOfNotNull(
                set("name", person.name.value).takeIf { known?.getString("name") != person.name.value },
                set("standing", "$standing").takeIf {
                    known?.getDate("notedAt") == null && known?.standing() != standing
                },
            )
        if (changes.isNotEmpty()) all.change(eq("person", "${person.id}"), combine(changes), orAdd = true)
    }

    /** Two transactions that write the same document cannot both succeed as they are. */
    override fun hold(people: Collection<ActorId>) {
        people.forEach { all.change(eq("person", "$it"), inc("held", 1)) }
    }

    override fun note(
        person: ActorId,
        here: Boolean,
        standing: Standing,
        at: Instant,
    ): Boolean {
        val before = document(person)?.getDate("notedAt")?.toInstant()
        if (before != null && before >= at) return false
        val news = combine(set("here", here), set("standing", "$standing"), set("notedAt", Date.from(at)))
        return all.change(eq("person", "$person"), news, orAdd = true)
    }

    private fun Document.standing() = getString("standing")?.let(Standing::valueOf)

    private fun Document.isHere() = getBoolean("here", true)

    private companion object {
        const val MOST = 200
        val STAFF = Standing.entries.filter { it >= Standing.TEAM }.map { "$it" }
    }
}
