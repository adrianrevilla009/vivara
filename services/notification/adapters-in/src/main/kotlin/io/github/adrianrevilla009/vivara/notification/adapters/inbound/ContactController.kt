package io.github.adrianrevilla009.vivara.notification.adapters.inbound

import io.github.adrianrevilla009.vivara.notification.application.KeepContacts
import io.github.adrianrevilla009.vivara.notification.domain.EmailAddress
import io.github.adrianrevilla009.vivara.notification.domain.Language
import io.github.adrianrevilla009.vivara.notification.domain.Preferences
import io.github.adrianrevilla009.vivara.notification.domain.QuietHours
import io.github.adrianrevilla009.vivara.notification.domain.Reader
import io.github.adrianrevilla009.vivara.notification.domain.Subscription
import io.github.adrianrevilla009.vivara.platform.kernel.context.Actor
import io.github.adrianrevilla009.vivara.platform.kernel.context.RequestContext
import io.github.adrianrevilla009.vivara.platform.security.SignedInPerson
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

data class ContactRequest(
    val language: String?,
    val timeZone: String?,
)

data class QuietHoursBody(
    val from: String?,
    val to: String?,
)

data class PreferencesBody(
    val email: Boolean?,
    val push: Boolean?,
    val quietHours: QuietHoursBody?,
    val remindHoursBefore: Long?,
)

data class SubscriptionKeys(
    val p256dh: String?,
    val auth: String?,
)

data class SubscriptionRequest(
    val endpoint: String?,
    val keys: SubscriptionKeys?,
)

data class SubscriptionResponse(
    val id: UUID,
)

data class PushKeyResponse(
    val publicKey: String,
)

/** What the web app needs to subscribe a browser. */
data class PushSettings(
    val publicKey: String,
    val hosts: Set<String>,
)

private fun Preferences.toBody() =
    PreferencesBody(email, push, quiet?.let { QuietHoursBody("${it.from}", "${it.to}") }, remindBefore.toHours())

/** Messages are for people; a token of a service never gets here. */
private val RequestContext.reader: Reader
    get() = Reader(tenantId, checkNotNull((actor as? Actor.User)?.id) { "Only people get messages" })

/** Implements `contracts/openapi/notification/v1.yaml`: what people decide about their messages. */
@RestController
@RequestMapping("/v1")
class ContactController(
    private val keep: KeepContacts,
    private val push: PushSettings,
) {
    /** The address comes from the token, never from the request. */
    @PutMapping("/me/contact")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun introduce(
        context: RequestContext,
        person: SignedInPerson,
        @RequestBody request: ContactRequest,
    ) {
        val email = person.email?.takeIf { person.emailVerified }?.let(EmailAddress::of)
        val language = request.language.field("/language", Language::of)
        val zone =
            request.timeZone.field(
                "/timeZone",
            ) { it.takeIf(ZoneId.getAvailableZoneIds()::contains)?.let(ZoneId::of) }
        keep.introduce(context.reader, email, language, zone)
    }

    @GetMapping("/me/preferences")
    fun preferences(context: RequestContext): PreferencesBody = keep.preferences(context.reader).toBody()

    @PutMapping("/me/preferences")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun prefer(
        context: RequestContext,
        @RequestBody request: PreferencesBody,
    ) {
        val quiet =
            request.quietHours?.let { hours ->
                val from = hours.from.field("/quietHours/from", LocalTime::parse)
                val to = hours.to.field("/quietHours/to", LocalTime::parse)
                if (from == to) throw violation("/quietHours/to", "is the same as the beginning")
                QuietHours(from, to)
            }
        val hours = request.remindHoursBefore.field("/remindHoursBefore") { it.takeIf(REMINDERS::contains) }
        val email = request.email.field("/email") { it }
        val byPush = request.push.field("/push") { it }
        keep.prefer(context.reader, Preferences(email, byPush, quiet, Duration.ofHours(hours))).orRefuse()
    }

    @GetMapping("/push-key")
    fun pushKey() = PushKeyResponse(push.publicKey)

    @PutMapping("/me/push-subscriptions")
    fun subscribe(
        context: RequestContext,
        @RequestBody request: SubscriptionRequest,
    ): SubscriptionResponse {
        val endpoint = request.endpoint.field("/endpoint") { it }
        val key = request.keys?.p256dh.field("/keys/p256dh") { it }
        val secret = request.keys?.auth.field("/keys/auth") { it }
        val subscription =
            Subscription.of(endpoint, key, secret, push.hosts)
                ?: throw violation("/endpoint", "is no subscription with a known push service")
        return SubscriptionResponse(keep.subscribe(context.reader, subscription).orRefuse())
    }

    @DeleteMapping("/me/push-subscriptions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun unsubscribe(
        context: RequestContext,
        @PathVariable id: UUID,
    ) = keep.unsubscribe(context.reader, id)

    private companion object {
        val REMINDERS = 1L..72L
    }
}
