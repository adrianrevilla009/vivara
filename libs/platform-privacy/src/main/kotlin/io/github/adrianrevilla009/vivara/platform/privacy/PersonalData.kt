package io.github.adrianrevilla009.vivara.platform.privacy

import io.github.adrianrevilla009.vivara.platform.kernel.id.ActorId

/** What one service holds about people. A service with personal data declares one bean of it. */
interface PersonalData {
    /** Hands every row about [person] to [row], as a JSON value; rows of one section follow each other. */
    fun export(
        person: ActorId,
        row: (section: String, json: String) -> Unit,
    )
}

/** Personal data that goes when the person does. Only what a law keeps, such as invoices, may stay. */
interface ErasableData : PersonalData {
    /**
     * Removes what is held about [person] and publishes [answer] in the same transaction.
     * It comes at least twice, so it has to work when nothing is left.
     */
    fun erase(
        person: ActorId,
        answer: PrivacyMessage,
    )
}
