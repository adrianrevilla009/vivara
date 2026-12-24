package io.github.adrianrevilla009.vivara.chat.application

import io.github.adrianrevilla009.vivara.chat.domain.ConversationId
import io.github.adrianrevilla009.vivara.chat.domain.Label
import io.github.adrianrevilla009.vivara.chat.domain.PATIENCE
import io.github.adrianrevilla009.vivara.chat.domain.Person
import io.github.adrianrevilla009.vivara.chat.domain.ReportId
import io.github.adrianrevilla009.vivara.chat.domain.SenderKey
import io.github.adrianrevilla009.vivara.chat.domain.Words
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.Permission
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.kernel.id.TenantId
import io.github.adrianrevilla009.vivara.platform.kernel.paging.PageRequest
import io.github.adrianrevilla009.vivara.platform.testing.time.SteppableTimeSource
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class ChatTest {
    private val time = SteppableTimeSource(Instant.parse("2026-12-24T10:00:00Z"))
    private val tenant = TenantId(UUID.randomUUID())
    private val memory = Memory(tenant)
    private val know = KnowPeople(memory, memory.people, memory.conversations, time)
    private val groups = KeepGroups(memory, memory.people, memory.conversations, time)
    private val converse = Converse(memory, memory.people, memory.conversations, memory.messages, time)
    private val moderate =
        Moderate(memory, memory.people, memory.conversations, memory.messages, memory.reports, memory, time)
    private val tellWhoWaits =
        TellWhoWaits(memory, memory, memory.conversations, memory.messages, memory, time)

    private inner class Somebody(
        name: String,
        permissions: Set<Permission> = emptySet(),
    ) {
        val id = ActorId(UUID.randomUUID())
        val label = Label.of(name).shouldNotBeNull()
        val person = Person(id, label)
        val context = RequestContext(tenant, Actor.User(id), permissions)

        fun writeTo(
            other: Somebody,
            name: Label? = null,
        ) = know.writeTo(context, label, other.id, name)

        fun write(
            id: ConversationId,
            text: String,
            key: String = "${UUID.randomUUID()}",
        ) = converse.write(context, id, keyOf(key), words(text))

        fun reads(
            id: ConversationId,
            part: Part = Part.Before(),
        ) = converse.read(context, id, part, limit = 3).getOrNull()?.map { it.text?.value }
    }

    private val eva = Somebody("Eva", setOf(MEMBERS_READ))
    private val max = Somebody("Max", setOf(MEMBERS_READ, CHAT_MODERATE))
    private val leo = Somebody("Leo")
    private val mia = Somebody("Mia")

    private fun words(text: String) = Words.message(text).shouldNotBeNull()

    private fun keyOf(text: String) = SenderKey.of(text).shouldNotBeNull()

    private fun <T> Outcome<Refusal, T>.ok(): T & Any = getOrNull().shouldNotBeNull()

    private val no = { refusal: Refusal -> Outcome.failure(refusal) }

    private fun pair() = eva.writeTo(leo, leo.label).ok()

    private fun group() =
        groups.begin(eva.context, keyOf("group-key"), eva.label, max.label, listOf(max.person, leo.person)).ok()

    @Test
    fun `clients find staff who introduced themselves, and write to them only`() {
        leo.writeTo(eva) shouldBe no(Refusal.NOT_FOUND)
        know.introduce(eva.context, eva.label)
        know.introduce(mia.context, mia.label)

        know.staff(leo.context) shouldContainExactly listOf(eva.person)
        know.staff(eva.context).shouldBeEmpty()
        leo.writeTo(mia) shouldBe no(Refusal.NOT_FOUND)
        val id = leo.writeTo(eva).ok()
        eva.writeTo(leo, leo.label) shouldBe Outcome.success(id)
        converse.find(mia.context, id) shouldBe no(Refusal.NOT_FOUND)
    }

    @Test
    fun `staff write to anybody of the tenant whom they can name`() {
        eva.writeTo(leo) shouldBe no(Refusal.NO_NAME)
        eva.writeTo(eva, eva.label) shouldBe no(Refusal.NOT_A_MEMBER)
        val id = pair()

        eva.writeTo(leo) shouldBe Outcome.success(id)
        know.follow(tenant, leo.id, here = false, Standing.CLIENT, time.now())
        eva.writeTo(leo) shouldBe no(Refusal.NOT_A_MEMBER)
        leo.writeTo(eva) shouldBe no(Refusal.NOT_ALLOWED)
        converse.find(leo.context, id) shouldBe no(Refusal.NOT_FOUND)
        eva.write(id, "Hi") shouldBe no(Refusal.NOBODY_THERE)
    }

    @Test
    fun `whoever comes back to the tenant finds the conversation again`() {
        val id = pair()
        eva.write(id, "Hi").ok()
        know.follow(tenant, leo.id, here = false, Standing.CLIENT, time.now())
        know.follow(tenant, leo.id, here = true, Standing.CLIENT, time.now().minusSeconds(9))
        eva.writeTo(leo) shouldBe no(Refusal.NOT_A_MEMBER)
        know.follow(tenant, leo.id, here = true, Standing.CLIENT, time.now().plusSeconds(9))

        eva.writeTo(leo) shouldBe Outcome.success(id)
        leo.reads(id) shouldBe listOf("Hi")
    }

    @Test
    fun `a message that is sent again is there once`() {
        val id = pair()
        val first = eva.write(id, "Hi", "first-key").ok()

        eva.write(id, "Hi", "first-key").ok() shouldBe first
        eva.write(id, "Other", "first-key") shouldBe no(Refusal.KEY_REUSED)
        leo.write(id, "Hello", "first-key").ok().number shouldBe 2
        leo.reads(id) shouldBe listOf("Hi", "Hello")
    }

    @Test
    fun `whoever comes back reads what came after the last message they have`() {
        val id = pair()
        (1..7).forEach { eva.write(id, "$it").ok() }

        leo.reads(id, Part.After(2)) shouldBe listOf("3", "4", "5")
        leo.reads(id, Part.After(5)) shouldBe listOf("6", "7")
        leo.reads(id, Part.After(7)) shouldBe emptyList()
        leo.reads(id) shouldBe listOf("5", "6", "7")
        leo.reads(id, Part.Before(3)) shouldBe listOf("1", "2")
        mia.reads(id).shouldBeNull()
    }

    @Test
    fun `nobody floods the others`() {
        val id = pair()
        repeat(Converse.MOST_IN_A_WHILE) { eva.write(id, "Hi").ok() }

        eva.write(id, "Hi") shouldBe no(Refusal.TOO_FAST)
        leo.write(id, "Stop").ok()
        time.advance(Converse.A_WHILE)
        eva.write(id, "Hi").ok()
    }

    @Test
    fun `two clients cannot go on when the one who was staff is not any more`() {
        know.introduce(eva.context, eva.label)
        val id = leo.writeTo(eva).ok()
        leo.write(id, "Hi").ok()
        know.follow(tenant, eva.id, here = true, Standing.CLIENT, time.now())

        leo.write(id, "Still there?") shouldBe no(Refusal.NOT_ALLOWED)
        leo.reads(id) shouldBe listOf("Hi")
    }

    @Test
    fun `reading is marked`() {
        val id = pair()
        eva.write(id, "Hi").ok()

        fun unread() =
            converse
                .mine(leo.context, PageRequest())
                .items
                .single()
                .unread(leo.id)
        unread() shouldBe 1
        converse.mark(leo.context, id, 1).ok()
        unread() shouldBe 0
        converse.mark(mia.context, id, 1) shouldBe no(Refusal.NOT_FOUND)
    }

    @Test
    fun `groups are begun and changed by staff, and everybody can leave`() {
        val id = group()
        group() shouldBe id
        val again = { title: Label ->
            groups.begin(eva.context, keyOf("group-key"), eva.label, title, listOf(leo.person))
        }
        again(leo.label) shouldBe no(Refusal.KEY_REUSED)
        again(max.label) shouldBe no(Refusal.KEY_REUSED)
        groups.begin(leo.context, keyOf("leos-key"), leo.label, leo.label, listOf(mia.person)) shouldBe
            no(Refusal.NOT_ALLOWED)
        groups.begin(eva.context, keyOf("own-key-"), eva.label, eva.label, listOf(eva.person)) shouldBe
            no(Refusal.NOT_A_MEMBER)

        eva.write(id, "Before").ok()
        groups.add(leo.context, id, mia.id, mia.label) shouldBe no(Refusal.NOT_ALLOWED)
        groups.add(eva.context, id, mia.id, null) shouldBe no(Refusal.NO_NAME)
        groups.add(eva.context, id, mia.id, mia.label).ok()
        leo.write(id, "After").ok()
        mia.reads(id) shouldBe listOf("After")
        mia.reads(id, Part.After(0)) shouldBe listOf("After")

        groups.remove(leo.context, id, mia.id) shouldBe no(Refusal.NOT_ALLOWED)
        groups.remove(eva.context, id, mia.id).ok()
        mia.reads(id).shouldBeNull()
        repeat(2) { groups.remove(leo.context, id, leo.id).ok() }
        groups.remove(mia.context, pair(), mia.id) shouldBe no(Refusal.NOT_FOUND)
        leo.reads(id).shouldBeNull()
        know.follow(tenant, mia.id, here = false, Standing.CLIENT, time.now())
        groups.add(eva.context, id, mia.id, mia.label) shouldBe no(Refusal.NOT_A_MEMBER)
        groups.add(eva.context, pair(), max.id, max.label) shouldBe no(Refusal.NOT_A_GROUP)
    }

    @Test
    fun `a token from before does not count more than the news`() {
        val group = group()
        eva.write(group, "Rude").ok()
        moderate.report(leo.context, group, 1, Words.reason("Rude").shouldNotBeNull()).ok()
        val report = moderate.open(max.context).ok().single()
        know.introduce(max.context, max.label)

        know.follow(tenant, max.id, here = true, Standing.TEAM, time.now())
        moderate.open(max.context) shouldBe no(Refusal.NOT_ALLOWED)
        moderate.decide(max.context, report.id, hide = true) shouldBe no(Refusal.NOT_ALLOWED)
        groups.add(max.context, group, mia.id, mia.label).ok()

        know.follow(tenant, max.id, here = true, Standing.CLIENT, time.now().plusSeconds(1))
        groups.remove(max.context, group, mia.id) shouldBe no(Refusal.NOT_ALLOWED)
        groups.add(max.context, group, mia.id, mia.label) shouldBe no(Refusal.NOT_ALLOWED)
        groups.begin(max.context, keyOf("maxs-key"), max.label, max.label, listOf(mia.person)) shouldBe
            no(Refusal.NOT_ALLOWED)
        max.writeTo(mia, mia.label) shouldBe no(Refusal.NOT_FOUND)

        know.follow(tenant, max.id, here = false, Standing.MODERATOR, time.now().plusSeconds(2))
        moderate.open(max.context) shouldBe no(Refusal.NOT_ALLOWED)
        know.staff(max.context).shouldBeEmpty()
    }

    @Test
    fun `who left the tenant while they were added reads nothing`() {
        val id = group()
        eva.write(id, "Hi").ok()
        val before = memory.conversations.find(id).shouldNotBeNull()
        know.follow(tenant, leo.id, here = false, Standing.CLIENT, time.now())
        memory.conversations.save(before)

        leo.reads(id).shouldBeNull()
    }

    @Test
    fun `nobody goes by another name than their own, or decides about their own message`() {
        know.introduce(max.context, max.label)
        val called = listOf(max.person.copy(name = leo.label), leo.person)
        val id = groups.begin(eva.context, keyOf("group-key"), eva.label, eva.label, called).ok()
        converse.find(eva.context, id).ok().nameOf(max.id) shouldBe max.label

        max.write(id, "Rude").ok()
        val report = ReportId(UUID.randomUUID())
        val reason = Words.reason("Rude").shouldNotBeNull()
        memory.reports.add(NewReport(report, id, 1, leo.id, reason, time.now()))
        moderate.open(max.context).ok().shouldBeEmpty()
        moderate.decide(max.context, report, hide = false) shouldBe no(Refusal.NOT_ALLOWED)
    }

    @Test
    fun `messages that wait are told once, with the name of who wrote or of the group`() {
        val id = pair()
        eva.write(id, "Secret").ok()
        tellWhoWaits.tell()
        memory.told.shouldBeEmpty()

        time.advance(PATIENCE)
        tellWhoWaits.tell()
        eva.write(id, "More").ok()
        time.advance(PATIENCE)
        tellWhoWaits.tell()
        memory.told shouldContainExactly listOf(leo.id to "Eva")

        val group = group()
        leo.write(group, "Hi").ok()
        converse.mark(max.context, group, 1).ok()
        time.advance(PATIENCE)
        tellWhoWaits.tell()
        memory.told.drop(1) shouldContainExactly listOf(eva.id to "Max")
    }

    @Test
    fun `nobody hides a report behind many others`() {
        val id = group()
        val reason = Words.reason("Not nice").shouldNotBeNull()
        val most = Moderate.MOST_OF_ONE
        repeat(most + 1) { eva.write(id, "Rude $it").ok() }
        repeat(most) { moderate.report(leo.context, id, it + 1L, reason).ok() }
        moderate.report(leo.context, id, most + 1L, reason) shouldBe no(Refusal.TOO_MANY_REPORTS)

        moderate
            .decide(
                max.context,
                moderate
                    .open(max.context)
                    .ok()
                    .first()
                    .id,
                hide = false,
            ).ok()
        moderate.report(leo.context, id, most + 1L, reason).ok()
    }

    @Test
    fun `a reported message is shown to who moderates, and hidden for everybody`() {
        val id = group()
        eva.write(id, "Rude").ok()
        val reason = Words.reason("Not nice").shouldNotBeNull()
        moderate.report(eva.context, id, 1, reason) shouldBe no(Refusal.NOT_FOUND)
        moderate.report(mia.context, id, 1, reason) shouldBe no(Refusal.NOT_FOUND)
        moderate.report(leo.context, id, 2, reason) shouldBe no(Refusal.NOT_FOUND)
        moderate.report(leo.context, id, 1, reason).ok()

        moderate.open(eva.context) shouldBe no(Refusal.NOT_ALLOWED)
        val report = moderate.open(max.context).ok().single()
        report.message.text?.value shouldBe "Rude"
        report.author shouldBe eva.label
        report.reasons shouldBe listOf(reason)

        moderate.decide(eva.context, report.id, hide = true) shouldBe no(Refusal.NOT_ALLOWED)
        moderate.decide(max.context, report.id, hide = true).ok()
        moderate.decide(max.context, report.id, hide = true).ok()
        moderate.decide(max.context, report.id, hide = false) shouldBe no(Refusal.ALREADY_DECIDED)
        moderate.open(max.context).ok().shouldBeEmpty()
        leo.reads(id) shouldBe listOf(null)
        converse.find(leo.context, id).ok().moderated shouldBe 1
        memory.log shouldContainExactly listOf("read 1", "hidden true")
    }

    @Test
    fun `a message can stay, and what a newcomer cannot read they cannot report`() {
        val id = group()
        eva.write(id, "Fine").ok()
        groups.add(eva.context, id, mia.id, mia.label).ok()
        val reason = Words.reason("Hm").shouldNotBeNull()
        moderate.report(mia.context, id, 1, reason) shouldBe no(Refusal.NOT_FOUND)
        moderate.report(leo.context, id, 1, reason).ok()

        val report = moderate.open(max.context).ok().single()
        moderate.decide(max.context, report.id, hide = false).ok()
        leo.reads(id) shouldBe listOf("Fine")
        moderate.decide(max.context, ReportId(UUID.randomUUID()), hide = true) shouldBe no(Refusal.NOT_FOUND)
    }

    @Test
    fun `whoever listens hears where something changed until they stop`() {
        val listen = Listen()
        val heard = mutableListOf<ConversationId?>()
        val id = ConversationId(UUID.randomUUID())
        val stop = listen.join(tenant, leo.id) { heard += it }.shouldNotBeNull()

        listen.changed(tenant, listOf(eva.id, leo.id), id)
        listen.changed(TenantId(UUID.randomUUID()), listOf(leo.id), id)
        listen.lookAgain()
        stop.close()
        listen.changed(tenant, listOf(leo.id), id)

        heard shouldContainExactly listOf(id, null)
    }

    @Test
    fun `one person listens ten times at most`() {
        val listen = Listen()
        val all = (1..10).map { number -> listen.join(tenant, leo.id) { check(number > 0) }.shouldNotBeNull() }

        listen.join(tenant, leo.id) { }.shouldBeNull()
        all.first().close()
        listen.join(tenant, leo.id) { }.shouldNotBeNull()
    }
}
