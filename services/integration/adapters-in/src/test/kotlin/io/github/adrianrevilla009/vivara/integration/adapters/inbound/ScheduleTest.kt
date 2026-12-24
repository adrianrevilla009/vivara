package io.github.adrianrevilla009.vivara.integration.adapters.inbound

import io.github.adrianrevilla009.vivara.integration.application.TellNews
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test

class ScheduleTest {
    private val tell = mockk<TellNews>()
    private val schedule = TellingSchedule(tell)

    @Test
    fun `a round goes on while there is more, and old deliveries go`() {
        every { tell.sendDue(any()) } returnsMany listOf(true, true, false)
        justRun { tell.forgetOld() }
        schedule.sendDue()
        schedule.forgetOld()
        schedule.stop()

        verify(exactly = 3) { tell.sendDue(any()) }
        verify(exactly = 1) { tell.forgetOld() }
    }
}
