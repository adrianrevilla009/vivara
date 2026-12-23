package io.github.adrianrevilla009.vivara.booking.adapters.outbound

import org.springframework.jdbc.core.simple.JdbcClient

/** Waits for others with the same [name]; held until the transaction ends. */
internal fun JdbcClient.lock(name: String) {
    sql("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(:name, 0))")
        .param("name", name)
        .query(Int::class.java)
        .single()
}
