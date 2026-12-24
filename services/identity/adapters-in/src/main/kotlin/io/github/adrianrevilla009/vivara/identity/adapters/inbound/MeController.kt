package io.github.adrianrevilla009.vivara.identity.adapters.inbound

import io.github.adrianrevilla009.vivara.identity.application.EraseAccounts
import io.github.adrianrevilla009.vivara.identity.application.ManagePeople
import io.github.adrianrevilla009.vivara.identity.application.Refusal
import io.github.adrianrevilla009.vivara.identity.domain.Consent
import io.github.adrianrevilla009.vivara.identity.domain.Purpose
import io.github.adrianrevilla009.vivara.identity.domain.TextVersion
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCategory
import io.github.adrianrevilla009.vivara.platform.errors.ErrorCode
import io.github.adrianrevilla009.vivara.platform.errors.FieldViolation
import io.github.adrianrevilla009.vivara.platform.errors.PlatformErrors
import io.github.adrianrevilla009.vivara.platform.errors.PlatformException
import io.github.adrianrevilla009.vivara.platform.errors.ValidationException
import io.github.adrianrevilla009.vivara.platform.kernel.Outcome
import io.github.adrianrevilla009.vivara.platform.kernel.time.TimeSource
import io.github.adrianrevilla009.vivara.platform.security.SignedInPerson
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Duration
import java.time.Instant
import java.util.UUID

data class ConsentResponse(
    val purpose: String,
    val required: Boolean,
    val currentVersion: Int,
    val inForce: Boolean,
    val decidedAt: Instant?,
)

data class MeResponse(
    val id: UUID,
    val consents: List<ConsentResponse>,
)

data class DecisionRequest(
    val version: Int?,
    val granted: Boolean?,
)

private fun Consent.toResponse() =
    ConsentResponse(purpose.name, purpose.isRequired, purpose.currentVersion.value, isInForce, last?.at)

/** Implements `contracts/openapi/identity/v1.yaml`. Works without an active tenant. */
@RestController
@RequestMapping("/v1/me")
class MeController(
    private val people: ManagePeople,
    private val accounts: EraseAccounts,
    private val time: TimeSource,
) {
    /** A PUT because the first call registers the person; repeating it changes nothing. */
    @PutMapping
    fun arrive(person: SignedInPerson) =
        MeResponse(person.id.value, people.arrive(person.id).orRefuse().map { it.toResponse() })

    @PutMapping("/consents/{purpose}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun decide(
        person: SignedInPerson,
        @PathVariable purpose: String,
        @RequestBody request: DecisionRequest,
    ) {
        val about =
            Purpose.entries.find { it.name == purpose }
                ?: throw PlatformException(PlatformErrors.NOT_FOUND, "There is no such purpose.")
        val version = request.version?.takeIf { it > 0 } ?: missing("/version")
        val granted = request.granted ?: missing("/granted")
        people.decide(person.id, about, TextVersion(version), granted).orRefuse()
    }

    /**
     * Deletes the account and everything that belongs to it, in every service. It cannot be undone, so
     * whoever finds a computer that is signed in must not be able to do it.
     */
    @PostMapping("/erasure")
    @ResponseStatus(HttpStatus.ACCEPTED)
    fun erase(
        person: SignedInPerson,
        @AuthenticationPrincipal token: Jwt,
    ) {
        val signedInAt = token.getClaimAsInstant("auth_time")
        if (signedInAt == null || signedInAt + FRESH < time.now()) {
            throw PlatformException(LOGIN_TOO_OLD, "Sign in again to delete your account.")
        }
        accounts.request(person.id)
    }

    private fun <T> Outcome<Refusal, T>.orRefuse(): T =
        when (this) {
            is Outcome.Success -> value

            is Outcome.Failure -> throw when (error) {
                Refusal.OUTDATED_TEXT -> {
                    PlatformException(OUTDATED_TEXT, "The text has changed. Read the current version first.")
                }

                Refusal.ERASED -> {
                    PlatformException(ERASED, "This account is being deleted.")
                }
            }
        }

    private fun missing(pointer: String): Nothing =
        throw ValidationException(listOf(FieldViolation(pointer, "is missing or not valid")))

    private companion object {
        val OUTDATED_TEXT = ErrorCode("identity", "outdated-text", ErrorCategory.CONFLICT)
        val ERASED = ErrorCode("identity", "erased", ErrorCategory.FORBIDDEN)
        val LOGIN_TOO_OLD = ErrorCode("identity", "login-too-old", ErrorCategory.FORBIDDEN)
        val FRESH: Duration = Duration.ofMinutes(10)
    }
}
