package io.github.adrianrevilla009.vivara.platform.kernel.time

import java.time.Clock
import java.time.Instant

/**
 * Where code reads the current instant. Inject it instead of calling
 * `Instant.now()`, so tests can freeze time (a steppable test clock lives
 * in platform-testing). Instants are UTC.
 */
fun interface TimeSource {
    fun now(): Instant

    companion object {
        /** The system clock in UTC. */
        fun system(): TimeSource = of(Clock.systemUTC())

        /** Adapts a `java.time.Clock`, for code that already has one. */
        fun of(clock: Clock): TimeSource = TimeSource { clock.instant() }

        /** Always returns [instant]; for tests and replays. */
        fun fixed(instant: Instant): TimeSource = TimeSource { instant }
    }
}
