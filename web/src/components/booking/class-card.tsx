import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { useBook, useCancelBooking } from '@/api/booking'
import type { GymClass } from '@/api/client'
import { ConfirmButton } from '@/components/confirm-button'
import { Problem } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { useAmounts } from '@/lib/amounts'
import { formatHours, formatInstant, isPast } from '@/lib/times'
import { useActive } from '@/tenancy/active'

const HOLDS = ['PAYING', 'BOOKED', 'WAITING'] as const
type Hold = (typeof HOLDS)[number]

/** Whether the person has a seat or waits for one. */
export const holds = ({ booking }: GymClass) => HOLDS.includes(booking?.status as Hold)

/** Whether it is still ahead of the person. */
export const isUpcoming = (gymClass: GymClass) =>
  gymClass.status === 'SCHEDULED' && !isPast(gymClass.endsAt)

/** One class, with what the person can do about it. */
export function ClassCard({ gymClass, day }: { gymClass: GymClass; day?: ReactNode }) {
  const { region } = useAmounts()
  const { may } = useActive()
  const book = useBook()
  const cancel = useCancelBooking()
  const { id, name, place, instructor, startsAt, endsAt, timeZone } = gymClass
  const hours = formatHours(startsAt, endsAt, timeZone, region)
  return (
    <li className="grid gap-3 px-5 py-4 sm:grid-cols-[1fr_auto] sm:items-center">
      <div className="grid min-w-0 gap-1">
        <h3 className="font-medium wrap-anywhere">
          {may('bookings:manage') ? (
            <Link
              to={`/classes/${id}`}
              className="focus-visible:ring-ring/60 rounded underline underline-offset-2 outline-none focus-visible:ring-[3px]"
            >
              {name}
            </Link>
          ) : (
            name
          )}
        </h3>
        <p className="text-sm tabular-nums">
          {day}
          {hours}
        </p>
        <p className="text-muted-foreground text-sm wrap-anywhere">
          {[place, instructor].filter(Boolean).join(' · ')}
        </p>
        <State gymClass={gymClass} />
        <Problem error={book.error ?? cancel.error} />
      </div>
      <Action
        gymClass={gymClass}
        busy={book.isPending || cancel.isPending}
        onBook={() => {
          cancel.reset()
          book.mutate(id)
        }}
        onCancel={(booking) => {
          book.reset()
          cancel.mutate(booking)
        }}
      />
    </li>
  )
}

function State({ gymClass }: { gymClass: GymClass }) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const { status, booking, capacity, taken, waiting, waitlist, startsAt, opensAt, timeZone } =
    gymClass
  const { credits } = gymClass
  const words = () => {
    if (status === 'CANCELLED') return t('classes.calledOff')
    if (booking && (holds(gymClass) || isPast(startsAt))) {
      return t(`classes.booking.${booking.status}`)
    }
    if (status === 'COMPLETED' || isPast(startsAt)) return t('classes.started')
    if (!isPast(opensAt)) {
      return t('classes.opens', { date: formatInstant(opensAt, timeZone, region) })
    }
    if (taken < capacity) return t('classes.free', { count: capacity - taken })
    return waitlist > 0 ? t('classes.fullWaiting', { count: waiting }) : t('classes.full')
  }
  const declined = booking?.status === 'DECLINED' && status === 'SCHEDULED' && !isPast(startsAt)
  const mine = booking && holds(gymClass) && status === 'SCHEDULED'
  return (
    <p className="flex flex-wrap gap-x-3 text-sm" aria-live="polite">
      <span className={mine ? 'font-semibold' : 'text-muted-foreground'}>{words()}</span>
      {mine && booking.status === 'BOOKED' && (
        <span>
          {t('classes.code')} <strong className="font-mono">{booking.code}</strong>
        </span>
      )}
      {credits > 0 && status === 'SCHEDULED' && !isPast(startsAt) && (
        <span className="text-muted-foreground">{t('classes.cost', { count: credits })}</span>
      )}
      {declined && (
        <span className="text-destructive basis-full">
          {t('classes.declined')}{' '}
          <Link
            to="/shop"
            className="focus-visible:ring-ring/60 rounded underline underline-offset-2 outline-none focus-visible:ring-[3px]"
          >
            {t('classes.toShop')}
          </Link>
        </span>
      )}
    </p>
  )
}

function Action({
  gymClass,
  busy,
  onBook,
  onCancel,
}: {
  gymClass: GymClass
  busy: boolean
  onBook: () => void
  onCancel: (booking: string) => void
}) {
  const { t } = useTranslation()
  const { name, status, booking, startsAt, opensAt, capacity, taken, waiting, waitlist } = gymClass
  if (status !== 'SCHEDULED' || isPast(startsAt)) return null
  if (booking?.status === 'PAYING') return null
  if (booking && holds(gymClass)) {
    const waits = booking.status === 'WAITING'
    const late = !waits && isPast(booking.freeUntil)
    return (
      <ConfirmButton
        label={t(waits ? 'classes.leaveName' : 'classes.cancelName', { name })}
        question={t(
          waits
            ? 'classes.leaveQuestion'
            : late
              ? 'classes.lateQuestion'
              : 'classes.cancelQuestion',
          { name },
        )}
        disabled={busy}
        onConfirm={() => {
          onCancel(booking.id)
        }}
      >
        {t(waits ? 'classes.leave' : 'classes.cancel')}
      </ConfirmButton>
    )
  }
  const full = taken >= capacity
  if (!isPast(opensAt) || (full && waiting >= waitlist)) return null
  return (
    <Button
      variant={full ? 'outline' : 'default'}
      disabled={busy}
      aria-label={t(full ? 'classes.waitName' : 'classes.bookName', { name })}
      onClick={onBook}
    >
      {t(full ? 'classes.wait' : 'classes.book')}
    </Button>
  )
}
