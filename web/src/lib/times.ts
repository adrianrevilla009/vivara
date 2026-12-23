export const isPast = (instant: string, now = Date.now()) => Date.parse(instant) <= now

/** Midnight here, `date` being a local day. */
export const startOf = (date: string) => new Date(`${date}T00:00`).toISOString()

const parts = (instant: string, timeZone: string) =>
  new Intl.DateTimeFormat('sv', { timeZone, dateStyle: 'short', timeStyle: 'short' }).format(
    new Date(instant),
  )

/** Whether clocks at the place show another time than those of the person. */
export const elsewhere = (instant: string, timeZone: string) =>
  parts(instant, timeZone) !== parts(instant, Intl.DateTimeFormat().resolvedOptions().timeZone)

/** The hours of a class on the clocks of its place; the zone is named when it is not the person's. */
export function formatHours(from: string, to: string, timeZone: string, region: string): string {
  const time = { hour: 'numeric', minute: '2-digit', timeZone } as const
  const zone = elsewhere(from, timeZone) ? ({ timeZoneName: 'short' } as const) : {}
  return new Intl.DateTimeFormat(region, { ...time, ...zone }).formatRange(
    new Date(from),
    new Date(to),
  )
}

export function formatInstant(
  instant: string,
  timeZone: string,
  region: string,
  options: Intl.DateTimeFormatOptions = { dateStyle: 'medium', timeStyle: 'short' },
): string {
  return new Intl.DateTimeFormat(region, { ...options, timeZone }).format(new Date(instant))
}

/** A day on the person's own clocks. */
export const formatDate = (instant: string, region: string) =>
  new Intl.DateTimeFormat(region, { dateStyle: 'medium' }).format(new Date(instant))
