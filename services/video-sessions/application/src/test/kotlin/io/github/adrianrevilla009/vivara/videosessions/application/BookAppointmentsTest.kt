package io.github.adrianrevilla009.vivara.videosessions.application

import io.github.adrianrevilla009.vivara.platform.idempotency.IdempotencyKey
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.getOrNull
import io.github.adrianrevilla009.vivara.videosessions.domain.AppointmentId
import io.github.adrianrevilla009.vivara.videosessions.domain.Change
import io.github.adrianrevilla009.vivara.videosessions.domain.Person
import io.github.adrianrevilla009.vivara.videosessions.domain.Status
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID

internal fun <E> refusal(outcome: Outcome<E, *>): E? = (outcome as? Outcome.Failure)?.error

class BookAppointmentsTest {
    private val practice = Practice()
    private val ten = Instant.parse("2027-01-11T09:00:00Z")

    private fun key() = IdempotencyKey(UUID.randomUUID().toString())

    private fun book(
        client: Person = practice.leo,
        at: Instant = ten,
        key: IdempotencyKey = key(),
    ) = practice.bookings.book(practice.context(client), key, client, practice.eva.id, at)

    private fun bookFor(
        client: Person,
        at: Instant,
    ) = practice.bookings.bookFor(practice.context(practice.eva), key(), client, at)

    private fun freeFor(person: Person) =
        practice.keepOffers
            .slots(practice.context(person), practice.eva.id)
            .getOrNull()
            ?.second
            .orEmpty()

    @Test
    fun `a slot is booked once, and cancelling frees it again`() {
        val key = key()
        val id = checkNotNull(book(key = key).getOrNull())
        book(key = key).getOrNull() shouldBe id
        practice.published.single().let { (change, by, _) -> change to by } shouldBe
            (Change.BOOKED to practice.leo.id)

        refusal(book(practice.ana)) shouldBe Refusal.SLOT_TAKEN
        freeFor(practice.ana) shouldNotContain ten

        repeat(2) {
            practice.bookings.cancel(practice.context(practice.eva), id).getOrNull() shouldBe Unit
        }
        practice.published.map { it.first } shouldContainExactly listOf(Change.BOOKED, Change.CANCELLED)
        freeFor(practice.ana) shouldContain ten
        book(practice.ana).getOrNull() shouldBe
            practice.kept.values
                .last()
                .id
    }

    @Test
    fun `only offered times of others are booked`() {
        refusal(book(at = ten + Duration.ofMinutes(5))) shouldBe Refusal.SLOT_TAKEN
        refusal(book(practice.eva)) shouldBe Refusal.NOT_FOUND
        practice.offers.clear()
        refusal(book()) shouldBe Refusal.NOT_FOUND
    }

    @Test
    fun `what a client has planned elsewhere is not free for them`() {
        practice.offers[practice.ana.id] = practice.offer(practice.ana)
        practice.bookings.book(practice.context(practice.leo), key(), practice.leo, practice.ana.id, ten)

        freeFor(practice.leo) shouldNotContain ten
        freeFor(practice.eva) shouldContain ten
        refusal(book()) shouldBe Refusal.SLOT_TAKEN
    }

    @Test
    fun `ten coming appointments are enough`() {
        repeat(BookAppointments.MOST_COMING) { book(at = ten + Duration.ofDays(it.toLong())).getOrNull() }
        refusal(book(at = ten + Duration.ofDays(11))) shouldBe Refusal.TOO_MANY
    }

    @Test
    fun `nobody books and cancels all day`() {
        repeat(BookAppointments.MOST_A_DAY) {
            val id = book().getOrNull().shouldNotBeNull()
            practice.bookings.cancel(practice.context(practice.leo), id).getOrNull() shouldBe Unit
        }
        refusal(book()) shouldBe Refusal.TOO_MANY
        practice.time.advance(Duration.ofDays(1))
        book(at = ten + Duration.ofDays(1)).getOrNull().shouldNotBeNull()
    }

    @Test
    fun `a professional books any time both have free, for members only`() {
        val evening = ten + Duration.ofHours(10)
        bookFor(practice.leo, evening).getOrNull() shouldBe practice.kept.keys.single()
        refusal(bookFor(practice.ana, evening + Duration.ofMinutes(29))) shouldBe Refusal.SLOT_TAKEN
        refusal(bookFor(practice.eva, evening)) shouldBe Refusal.NOT_A_MEMBER
        refusal(bookFor(practice.ana, practice.time.now() - Duration.ofMinutes(1))) shouldBe Refusal.WRONG_TIME
        refusal(bookFor(practice.ana, practice.time.now() + Duration.ofDays(29))) shouldBe Refusal.WRONG_TIME
        leaves(practice.ana)
        refusal(bookFor(practice.ana, ten)) shouldBe Refusal.NOT_A_MEMBER
        val asClient = practice.context(practice.leo)
        refusal(practice.bookings.bookFor(asClient, key(), practice.ana, ten)) shouldBe Refusal.NOT_ALLOWED
        practice.offers.clear()
        refusal(bookFor(practice.leo, ten)) shouldBe Refusal.NOT_FOUND
    }

    private fun leaves(
        person: Person,
        here: Boolean = false,
        at: Instant = practice.time.now(),
    ) = practice.bookings.follow(practice.tenant, person.id, here, offering = here, at)

    @Test
    fun `who leaves loses what was planned, and old news changes nothing`() {
        val id = checkNotNull(book().getOrNull())
        leaves(practice.leo, here = true)
        leaves(practice.leo, at = practice.time.now() - Duration.ofDays(1))
        practice.kept.getValue(id).status shouldBe Status.BOOKED

        leaves(practice.leo)
        practice.kept.getValue(id).status shouldBe Status.CANCELLED
        practice.published.last().second shouldBe null
        refusal(book()) shouldBe Refusal.NOT_ALLOWED
    }

    @Test
    fun `whoever is no professional any more has no offer and no clients, but stays a client`() {
        practice.offers[practice.ana.id] = practice.offer(practice.ana)
        val theirs = checkNotNull(book(practice.ana).getOrNull())
        val client =
            checkNotNull(
                practice.bookings
                    .book(
                        practice.context(practice.leo),
                        key(),
                        practice.leo,
                        practice.ana.id,
                        ten + Duration.ofHours(1),
                    ).getOrNull(),
            )

        practice.bookings.follow(practice.tenant, practice.ana.id, here = true, offering = false, practice.time.now())

        practice.keepOffers.professionals(practice.context(practice.leo)).map { it.professional } shouldContainExactly
            listOf(practice.eva)
        practice.kept.getValue(client).status shouldBe Status.CANCELLED
        practice.kept.getValue(theirs).status shouldBe Status.BOOKED

        // Their token still says otherwise for some minutes.
        val ana = practice.context(practice.ana).copy(permissions = setOf(APPOINTMENTS_MANAGE))
        refusal(practice.keepOffers.change(ana, practice.ana.name, practice::offer)) shouldBe Refusal.NOT_ALLOWED
        refusal(practice.bookings.bookFor(ana, key(), practice.leo, ten)) shouldBe Refusal.NOT_ALLOWED
    }

    @Test
    fun `a professional who left offers nothing`() {
        practice.bookings.follow(practice.tenant, practice.eva.id, here = false, offering = true, practice.time.now())
        practice.offers.keys.shouldBeEmpty()
        practice.offers[practice.eva.id] = practice.offer() // written by a request that was under way

        practice.keepOffers.professionals(practice.context(practice.leo)).shouldBeEmpty()
        refusal(practice.keepOffers.slots(practice.context(practice.leo), practice.eva.id)) shouldBe Refusal.NOT_FOUND
        refusal(book()) shouldBe Refusal.NOT_FOUND
        refusal(bookFor(practice.leo, ten)) shouldBe Refusal.NOT_ALLOWED
        val context = practice.context(practice.eva)
        refusal(practice.keepOffers.change(context, practice.eva.name, practice::offer)) shouldBe Refusal.NOT_ALLOWED
    }

    @Test
    fun `an offer is kept by professionals only`() {
        val eva = practice.context(practice.eva)
        val leo = practice.context(practice.leo)
        practice.keepOffers.withdraw(eva).getOrNull() shouldBe Unit
        refusal(practice.keepOffers.mine(eva)) shouldBe Refusal.NOT_FOUND
        practice.keepOffers.change(eva, practice.eva.name, practice::offer).getOrNull() shouldBe Unit
        practice.keepOffers.mine(eva).getOrNull() shouldBe practice.offer()

        refusal(practice.keepOffers.mine(leo)) shouldBe Refusal.NOT_ALLOWED
        refusal(practice.keepOffers.change(leo, practice.leo.name, practice::offer)) shouldBe Refusal.NOT_ALLOWED
        refusal(practice.keepOffers.withdraw(leo)) shouldBe Refusal.NOT_ALLOWED
    }

    @Test
    fun `an appointment exists for its two people`() {
        val id: AppointmentId = checkNotNull(book().getOrNull())
        listOf(practice.eva, practice.leo).forEach {
            practice.bookings
                .find(practice.context(it), id)
                .getOrNull()
                ?.id shouldBe id
            practice.bookings.mine(practice.context(it)).map { one -> one.id } shouldContainExactly listOf(id)
        }
        val ana = practice.context(practice.ana)
        refusal(practice.bookings.find(ana, id)) shouldBe Refusal.NOT_FOUND
        refusal(practice.bookings.cancel(ana, id)) shouldBe Refusal.NOT_FOUND
        practice.bookings.mine(ana).shouldBeEmpty()
        practice.time.advance(Duration.ofDays(91))
        practice.bookings.mine(practice.context(practice.leo)).shouldBeEmpty()
    }
}
