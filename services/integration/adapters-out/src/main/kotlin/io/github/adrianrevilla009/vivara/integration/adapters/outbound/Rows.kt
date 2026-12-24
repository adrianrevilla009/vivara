package io.github.adrianrevilla009.vivara.integration.adapters.outbound

import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

/** The tenant of the transaction, which the policies of the tables compare with too. */
internal const val TENANT = "current_setting('app.tenant_id')::uuid"

internal fun ResultSet.uuid(column: String): UUID = getObject(column, UUID::class.java)

internal fun ResultSet.instant(column: String): Instant = getTimestamp(column).toInstant()

internal fun ResultSet.words(column: String): List<String> = (getArray(column).array as Array<*>).map { "$it" }

internal fun Instant.sql(): Timestamp = Timestamp.from(this)
