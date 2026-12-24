package io.github.adrianrevilla009.vivara.chat.domain

import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.util.UUID

private val NOW = Instant.parse("2026-12-24T10:00:00Z")

private fun label(text: String) = Label.of(text).shouldNotBeNull()

private fun person(name: String) = Person(ActorId(UUID.randomUUID()), label(name))

class ConversationTest {
    private val eva = person("Eva")
    private val leo = person("Leo")
    private val mia = person("Mia")

    private fun conversation(
        title: String?,
        vararg people: Person,
    ) = Conversation.begin(ConversationId(UUID.randomUUID()), title?.let(::label), people.toList(), NOW)

    private val pair = conversation(null, eva, leo)
    private val group = conversation("Runners", eva, leo)

    private fun Conversation.write(
        author: Person,
        at: Instant = NOW,
    ) = written(author.id, at).getOrNull().shouldNotBeNull()

    private fun Conversation.told(now: Instant) = tell(now).first.map { it.person }

    @Test
    fun `a message is the next number, read by its author and unread by the others`() {
        val next = pair.write(eva, NOW.plusSeconds(5)).write(eva, NOW.plusSeconds(9))

        next.last shouldBe 2
        next.activeAt shouldBe NOW.plusSeconds(9)
        next.unread(eva.id) shouldBe 0
        next.unread(leo.id) shouldBe 2
        next.unread(mia.id) shouldBe 0
    }

    @Test
    fun `marks move forward only, and not further than the last message`() {
        val written = pair.write(eva).write(eva).write(eva)

        val read = written.read(leo.id, 2)
        read.unread(leo.id) shouldBe 1
        read.read(leo.id, 1) shouldBe read
        read.read(leo.id, 99).member(leo.id)?.read shouldBe 3
        read.read(mia.id, 3) shouldBe read
    }

    @Test
    fun `whoever does not read in time is told once, until they have read everything`() {
        val late = NOW + PATIENCE
        val written = pair.write(eva).write(eva, NOW.plusSeconds(30))

        written.tellAt shouldBe late
        written.told(late.minusMillis(1)).shouldBeEmpty()
        written.told(late) shouldContainExactly listOf(leo)

        val told = written.tell(late).second
        told.tellAt.shouldBeNull()
        told.write(eva).tellAt.shouldBeNull()
        told
            .read(leo.id, 1)
            .write(eva)
            .tellAt
            .shouldBeNull()
        told.read(leo.id, 2).write(eva).tellAt shouldBe late
    }

    @Test
    fun `whoever reads in time is not told`() {
        pair
            .write(eva)
            .read(leo.id, 1)
            .tellAt
            .shouldBeNull()
        pair
            .write(eva)
            .write(leo)
            .told(NOW + PATIENCE) shouldContainExactly listOf(eva)
    }

    @Test
    fun `a newcomer sees what is written from then on`() {
        val joined =
            group
                .write(eva)
                .add(mia)
                .getOrNull()
                .shouldNotBeNull()

        joined.unread(mia.id) shouldBe 0
        joined.member(mia.id)?.from shouldBe 2
        joined.write(leo).unread(mia.id) shouldBe 1
        joined.add(mia) shouldBe Outcome.success(joined)
    }

    @Test
    fun `whoever left is still named, and misses what was written until they come back`() {
        val gone =
            group
                .remove(leo.id, NOW)
                .getOrNull()
                .shouldNotBeNull()

        gone.member(leo.id).shouldBeNull()
        gone.hasLeft(leo.id) shouldBe true
        gone.without(leo.id, NOW.plusSeconds(9)) shouldBe gone
        gone.nameOf(leo.id) shouldBe leo.name
        gone.unread(leo.id) shouldBe 0
        gone.written(eva.id, NOW) shouldBe Outcome.failure(ConversationRefusal.NOBODY_THERE)

        val busy =
            gone
                .add(mia)
                .getOrNull()
                .shouldNotBeNull()
                .write(eva)
        busy.told(NOW + PATIENCE) shouldContainExactly listOf(mia)
        val back = busy.add(leo).getOrNull().shouldNotBeNull()
        back.members.size shouldBe 3
        back.member(leo.id)?.from shouldBe 2
    }

    @Test
    fun `leaving takes a waiting message along`() {
        pair
            .write(eva)
            .without(leo.id, NOW)
            .tellAt
            .shouldBeNull()
    }

    @Test
    fun `two people stay two, and find what they wrote when both are back`() {
        pair.add(mia) shouldBe Outcome.failure(ConversationRefusal.NOT_A_GROUP)
        pair.remove(leo.id, NOW) shouldBe Outcome.failure(ConversationRefusal.NOT_A_GROUP)

        val renamed = leo.copy(name = label("Leo B"))
        val back = pair.write(eva).without(leo.id, NOW).again(listOf(eva, renamed))
        back.unread(leo.id) shouldBe 1
        back.nameOf(leo.id) shouldBe renamed.name
    }

    @Test
    fun `a group has room for fifty who are here`() {
        val full =
            (3..Conversation.MOST_MEMBERS).fold(group) { all, number ->
                all.add(person("P$number")).getOrNull().shouldNotBeNull()
            }

        full.add(mia) shouldBe Outcome.failure(ConversationRefusal.FULL)
        full
            .remove(leo.id, NOW)
            .getOrNull()
            .shouldNotBeNull()
            .add(mia)
            .getOrNull()
            .shouldNotBeNull()
    }

    @Test
    fun `everybody is here once, and only a group has more than two`() {
        assertThrows<IllegalArgumentException> { conversation("Twice", eva, eva) }
        assertThrows<IllegalArgumentException> { conversation(null, eva, leo, mia) }
    }
}

class ValuesTest {
    @Test
    fun `messages have words and an end`() {
        Words.message("  Hi\nthere ")?.value shouldBe "Hi\nthere"
        Words.message(" \n ").shouldBeNull()
        Words.message("x".repeat(Words.LONGEST_MESSAGE)).shouldNotBeNull()
        Words.message("x".repeat(Words.LONGEST_MESSAGE + 1)).shouldBeNull()
        Words.message("😀".repeat(Words.LONGEST_MESSAGE)).shouldNotBeNull()
        Words.reason("x".repeat(Words.LONGEST_REASON + 1)).shouldBeNull()
        Words.message("a\u0000b").shouldBeNull()
        "${Words.message("secret")}" shouldBe "***"
    }

    @Test
    fun `names are one line`() {
        Label.of(" Eva ")?.value shouldBe "Eva"
        listOf(" ", "a\nb", "x".repeat(Label.MAX_LENGTH + 1)).forEach { Label.of(it).shouldBeNull() }
        "${label("Eva")}" shouldBe "Eva"
    }

    @Test
    fun `keys are plain text of some length`() {
        "${SenderKey.of("12345678")}" shouldBe "12345678"
        listOf("1234567", "1234 5678", "x".repeat(129)).forEach { SenderKey.of(it).shouldBeNull() }
    }

    @Test
    fun `ids are read back from their text`() {
        val id = UUID.randomUUID()
        "${ConversationId.parse("$id")}" shouldBe "$id"
        "${ReportId.parse("$id")}" shouldBe "$id"
    }
}
