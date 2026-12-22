import { ApiError } from './client'

/** Refusals a person can do something about; the rest is our fault. */
const known = {
  'platform.validation-failed': 'problem.validation',
  'platform.forbidden': 'problem.forbidden',
  'platform.not-found': 'problem.gone',
  'platform.unavailable': 'problem.unavailable',
  'tenant.already-member': 'problem.alreadyMember',
  'tenant.limit-reached': 'problem.limitReached',
  'tenant.last-admin': 'problem.lastAdmin',
  'tenant.has-admin': 'problem.hasAdmin',
  'tenant.too-many-invitations': 'problem.tooManyInvitations',
  'tenant.invitation-invalid': 'problem.invitationInvalid',
  'tenant.email-mismatch': 'problem.emailMismatch',
  'nutrition.consent-needed': 'problem.consentNeeded',
  'nutrition.day-full': 'problem.dayFull',
  'nutrition.too-many-recipes': 'problem.tooManyRecipes',
  'food-catalog.limit-reached': 'problem.tooManyFoods',
  'identity.outdated-text': 'problem.outdatedText',
} as const

export type ProblemMessage =
  (typeof known)[keyof typeof known] | 'problem.offline' | 'problem.unknown'

/** The translation key that explains why something did not work. */
export function messageOf(error: Error): ProblemMessage {
  if (!(error instanceof ApiError)) return 'problem.offline'
  const code = error.problem?.code ?? ''
  return code in known ? known[code as keyof typeof known] : 'problem.unknown'
}
