const TWO_DAYS = 172_800

/**
 * Reads 4:31 and 1:04:31 as seconds. A number alone could be minutes or seconds, so it is not
 * accepted. Undefined when it is no time.
 */
export function parseTime(text: string): number | undefined {
  const typed = text.trim()
  if (!/^(\d{1,2}:[0-5]\d|\d{1,3}):[0-5]\d$/.test(typed)) return undefined
  const seconds = typed.split(':').reduce((sum, part) => sum * 60 + Number(part), 0)
  return seconds > 0 && seconds <= TWO_DAYS ? seconds : undefined
}

const two = (n: number) => String(n).padStart(2, '0')

/** Writes seconds so that `parseTime` reads the same again. */
export function formatTime(seconds: number): string {
  const whole = Math.max(0, Math.round(seconds))
  const hours = Math.floor(whole / 3600)
  const minutes = Math.floor(whole / 60) % 60
  const rest = two(whole % 60)
  return hours > 0 ? `${hours}:${two(minutes)}:${rest}` : `${minutes}:${rest}`
}
