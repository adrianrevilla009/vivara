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
  'photo-analysis.consent-needed': 'problem.consentNeeded',
  'photo-analysis.spent-today': 'problem.spentToday',
  'photo-analysis.spent-this-month': 'problem.spentThisMonth',
  'food-catalog.limit-reached': 'problem.tooManyFoods',
  'booking.clash': 'problem.bookingClash',
  'booking.day-closed': 'problem.bookingDayClosed',
  'booking.limit-reached': 'problem.bookingLimitReached',
  'booking.not-open-yet': 'problem.bookingNotOpenYet',
  'booking.started': 'problem.bookingStarted',
  'booking.class-cancelled': 'problem.bookingClassCancelled',
  'booking.already-booked': 'problem.bookingAlreadyBooked',
  'booking.full': 'problem.bookingFull',
  'booking.too-many-bookings': 'problem.bookingTooManyBookings',
  'booking.barred': 'problem.bookingBarred',
  'booking.too-early': 'problem.bookingTooEarly',
  'booking.already-checked-in': 'problem.bookingAlreadyCheckedIn',
  'booking.wrong-state': 'problem.bookingWrongState',
  'notification.too-many-browsers': 'problem.tooManyBrowsers',
  'billing.limit-reached': 'problem.billingLimitReached',
  'billing.cannot-sell': 'problem.billingCannotSell',
  'billing.archived': 'problem.billingArchived',
  'billing.already-member': 'problem.billingAlreadyMember',
  'billing.same-plan': 'problem.billingSamePlan',
  'billing.not-refundable': 'problem.billingNotRefundable',
  'billing.provider-away': 'problem.billingProviderAway',
  'video-sessions.slot-taken': 'problem.slotTaken',
  'video-sessions.too-many': 'problem.tooManyAppointments',
  'video-sessions.too-early': 'problem.sessionTooEarly',
  'video-sessions.too-late': 'problem.sessionTooLate',
  'video-sessions.wrong-state': 'problem.sessionOver',
  'video-sessions.consent-needed': 'problem.clientConsent',
  'video-sessions.rooms-away': 'problem.roomsAway',
  'chat.too-fast': 'problem.chatTooFast',
  'chat.too-many-reports': 'problem.chatTooManyReports',
  'chat.full': 'problem.chatFull',
  'chat.nobody-there': 'problem.chatNobodyThere',
  'training.consent-needed': 'problem.consentNeeded',
  'training.too-many': 'problem.trainingTooMany',
  'training.unreadable-file': 'problem.unreadableFile',
  'integration.webhook-off': 'problem.integrationOff',
  'integration.too-many': 'problem.integrationTooMany',
  'offline.on-its-way': 'problem.onItsWay',
  'platform.too-large': 'problem.tooLarge',
  'identity.login-too-old': 'problem.loginTooOld',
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
