package io.github.adrianrevilla009.vivara.identity.adapters.inbound

import io.github.adrianrevilla009.vivara.identity.application.EraseAccounts
import io.github.adrianrevilla009.vivara.identity.domain.ErasureId
import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId
import io.github.adrianrevilla009.vivara.platform.privacy.ErasureAnswer
import io.github.adrianrevilla009.vivara.platform.privacy.PrivacyMessages
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class ErasureRoundsTest {
    private val accounts = mockk<EraseAccounts>()
    private val rounds = ErasureRounds(accounts)

    @Test
    fun `an answer is noted, and the schedule goes on with what is open`() {
        val answer = ErasureAnswer(UUID.randomUUID(), ActorId.new(), "booking", 2)
        val payload = PrivacyMessages.answer(UUID.randomUUID(), answer, Instant.now()).payload
        every { accounts.answered(any(), any(), any(), any()) } returns Unit
        every { accounts.goOn() } returns 1

        rounds.on(ConsumerRecord(ErasureRounds.TOPIC, 0, 0, "key", payload))
        rounds.goOn()

        verify { accounts.answered(answer.person, ErasureId(answer.erasure), "booking", 2) }
        verify { accounts.goOn() }
    }
}
