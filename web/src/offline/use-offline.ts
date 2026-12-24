import { useQueryClient } from '@tanstack/react-query'
import { useCallback, useEffect } from 'react'
import { useAuth } from 'react-oidc-context'
import { useApis } from '@/api/context'
import { forgetPages, keepPages } from '@/lib/worker'
import { waitingOf } from './changes'
import { current, useKept, useNoConnection } from './device'
import { fetchDays, forget, forgetOthers, keepFor, ownerOf, sendWaiting } from './diary'

const DIARY = ['diary']
const AGAIN = 30_000
const SOON = 500

/** Nothing of the diary stays on this device: neither days nor what waited. */
export async function forgetHere() {
  await forget()
  await forgetPages().catch(() => undefined)
}

/** Refused changes count too: somebody has to decide about them. */
export const somethingWaits = () => (current()?.changes.length ?? 0) > 0

function useOwner() {
  const profile = useAuth().user?.profile
  return profile && ownerOf(profile)
}

/** Sends what waits, and shows the days as they are then. */
export function useSend() {
  const { nutrition, nutritionNow } = useApis()
  const queries = useQueryClient()
  const owner = useOwner()
  return useCallback(async () => {
    if (!owner || waitingOf(current()).length === 0) return
    const decided = await sendWaiting(nutritionNow, owner)
    if (decided.length === 0) return
    // Also the days that no page shows now.
    await fetchDays(nutrition, decided).catch(() => undefined)
    await queries.invalidateQueries({ queryKey: DIARY })
  }, [nutrition, nutritionNow, queries, owner])
}

/** Keeps the diary of whoever is signed in on this device, and begins at once. */
export function useKeep() {
  const { nutrition } = useApis()
  const owner = useOwner()
  return async () => {
    if (!owner) return
    await keepFor(owner)
    await keepPages()
    await fetchDays(nutrition)
  }
}

/**
 * While somebody is signed in: another person's diary goes, theirs is brought up to date, and what waits is sent as
 * soon as there is a connection.
 */
export function useSendWaiting() {
  const { nutrition } = useApis()
  const send = useSend()
  const owner = useOwner()
  const hasTenant = useAuth().user?.profile.tid !== undefined
  const isLost = useNoConnection()
  const kept = useKept()
  const isKept = kept !== undefined && kept.owner === owner
  const waiting = waitingOf(kept).length

  useEffect(() => {
    // Before a tenant is chosen nobody knows whether the diary is of another one.
    if (owner && hasTenant) void forgetOthers(owner)
  }, [owner, hasTenant])
  useEffect(() => {
    if (!isKept || isLost) return
    // Not at once: a connection that comes and goes would start this again and again.
    const timer = setTimeout(() => {
      // Whatever fails here is tried again with the next visit.
      void Promise.allSettled([keepPages(), fetchDays(nutrition)])
    }, SOON)
    return () => {
      clearTimeout(timer)
    }
  }, [isKept, isLost, nutrition])
  useEffect(() => {
    if (!isKept || waiting === 0) return
    const attempt = () => {
      if (navigator.onLine) void send().catch(() => undefined)
    }
    attempt()
    const timer = setInterval(attempt, AGAIN)
    window.addEventListener('online', attempt)
    return () => {
      clearInterval(timer)
      window.removeEventListener('online', attempt)
    }
  }, [isKept, waiting, send])
}
