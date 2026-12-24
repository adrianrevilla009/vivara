package io.github.adrianrevilla009.vivara.chat.domain

import java.time.Duration
import java.time.Instant

/** Whoever has the conversation open reads a message within this time and is not told about it. */
val PATIENCE: Duration = Duration.ofMinutes(1)

/** When somebody has to be told next that messages wait; null when nobody has. */
val Conversation.tellAt: Instant? get() = members.mapNotNull { it.waitingSince }.minOrNull()?.plus(PATIENCE)

/** Who has to be told at [now], and the conversation in which they were. */
fun Conversation.tell(now: Instant): Pair<List<Member>, Conversation> {
    val waiting = members.filter { member -> member.waitingSince?.let { it + PATIENCE <= now } ?: false }
    return waiting to copy(members = members.map { if (it in waiting) it.toldNow() else it })
}
