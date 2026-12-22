import { useRef } from 'react'

/**
 * One idempotency key per thing to send: sending the same again after a lost
 * answer must not do it twice. Call `done` once the answer has arrived.
 */
export function useAttempt() {
  const attempt = useRef<{ what: string; key: string }>(null)
  return {
    keyFor(input: unknown): string {
      const what = JSON.stringify(input)
      if (attempt.current?.what !== what) attempt.current = { what, key: crypto.randomUUID() }
      return attempt.current.key
    },
    done() {
      attempt.current = null
    },
  }
}
