package io.github.adrianrevilla009.vivara.chat.application

import io.github.adrianrevilla009.vivara.chat.domain.ConversationId
import io.github.adrianrevilla009.vivara.chat.domain.Report
import io.github.adrianrevilla009.vivara.chat.domain.ReportId
import io.github.adrianrevilla009.vivara.chat.domain.Words
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.kernel.flatMap
import io.github.adrianrevilla009.vivara.platform.kernel.id.UuidV7
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource

/** Members report a message, and somebody of the tenant decides whether it stays. */
@Suppress("LongParameterList") // the ports of the use case
class Moderate(
    private val work: Work,
    private val people: People,
    private val conversations: Conversations,
    private val messages: Messages,
    private val reports: Reports,
    private val log: ModerationLog,
    private val time: TimeSource,
) {
    private val ids = UuidV7(time)

    /** Only what the member can read, and what somebody else wrote. */
    fun report(
        context: RequestContext,
        id: ConversationId,
        number: Long,
        reason: Words,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId) {
            conversations.asMember(people, context, id).flatMap { conversation ->
                val message = messages.find(id, number)?.takeIf { it.text != null && it.author != context.person }
                val from = checkNotNull(conversation.member(context.person)).from
                when {
                    message == null || number < from -> {
                        refused(Refusal.NOT_FOUND)
                    }

                    // Who decides sees the oldest first; nobody may hide a new one behind many others.
                    reports.countOpenOf(context.person) >= MOST_OF_ONE -> {
                        refused(Refusal.TOO_MANY_REPORTS)
                    }

                    else -> {
                        reports.add(NewReport(ReportId(ids.next()), id, number, context.person, reason, time.now()))
                        Outcome.success(Unit)
                    }
                }
            }
        }

    /** Without those about the caller: somebody else has to decide about them. */
    fun open(context: RequestContext): Outcome<Refusal, List<Report>> =
        work.run(context.tenantId) {
            people.ifMayNow(context, Standing.MODERATOR) {
                val found = reports.open(MOST).mapNotNull(::withMessage).filter { it.message.author != context.person }
                if (found.isNotEmpty()) log.read(context, found)
                Outcome.success(found)
            }
        }

    private fun withMessage(report: ReportedMessage): Report? {
        val message = messages.find(report.conversation, report.number)
        val author = message?.let { conversations.find(report.conversation)?.nameOf(it.author) }
        return author?.let { Report(report.id, report.conversation, message, it, report.reasons) }
    }

    fun decide(
        context: RequestContext,
        id: ReportId,
        hide: Boolean,
    ): Outcome<Refusal, Unit> =
        work.run(context.tenantId) {
            people.ifMayNow(context, Standing.MODERATOR) {
                val report = reports.find(id)
                val author = report?.let { messages.find(it.conversation, it.number) }?.author
                when {
                    report == null -> refused(Refusal.NOT_FOUND)
                    author == context.person -> refused(Refusal.NOT_ALLOWED)
                    report.hidden == hide -> Outcome.success(Unit)
                    report.hidden != null -> refused(Refusal.ALREADY_DECIDED)
                    else -> Outcome.success(decide(context, report, hide))
                }
            }
        }

    private fun decide(
        context: RequestContext,
        report: ReportedMessage,
        hide: Boolean,
    ) {
        if (hide) hide(report)
        reports.decide(report.id, hide, context.person, time.now())
        log.decided(context, report.id, hide)
    }

    private fun hide(report: ReportedMessage) {
        messages.hide(report.conversation, report.number)
        conversations.find(report.conversation)?.let { conversations.save(it.copy(moderated = it.moderated + 1)) }
    }

    companion object {
        private const val MOST = 100
        const val MOST_OF_ONE = 20
    }
}
