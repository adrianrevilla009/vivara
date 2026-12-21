package io.github.adrianrevilla009.vivara.platform.testing.time

import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

/** A frozen clock that tests move forward explicitly, instead of sleeping. */
class SteppableTimeSource(
    start: Instant = Instant.parse("2026-01-01T00:00:00Z"),
) : TimeSource {
    private val current = AtomicReference(start)

    override fun now(): Instant = current.get()

    /** Moves time forward; going backwards is refused, as real clocks do not. */
    fun advance(by: Duration): Instant {
        require(!by.isNegative) { "Time cannot move backwards: $by" }
        return current.updateAndGet { it.plus(by) }
    }

    /** Jumps to [instant], which must not be earlier than now. */
    fun set(instant: Instant) {
        current.updateAndGet {
            require(!instant.isBefore(it)) { "Time cannot move backwards: $instant is before $it" }
            instant
        }
    }
}
