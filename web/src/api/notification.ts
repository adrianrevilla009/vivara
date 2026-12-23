import { skipToken, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import {
  currentSubscription,
  isOwner,
  ownSubscription,
  pushSupported,
  subscribeBrowser,
} from '@/lib/push'
import { useActive } from '@/tenancy/active'
import { accepted, answer, retryLost, type Apis, type Preferences } from './client'
import { useApis } from './context'

const PREFERENCES = ['notifications', 'preferences']
const BROWSER = ['notifications', 'browser']

async function register(
  { notification }: Apis,
  subscription: PushSubscription,
  signal?: AbortSignal,
) {
  const { endpoint, keys } = subscription.toJSON()
  const { p256dh = '', auth = '' } = keys ?? {}
  const body = { endpoint: endpoint ?? '', keys: { p256dh, auth } }
  return answer(
    await notification.PUT('/v1/me/push-subscriptions', { body, signal: signal ?? null }),
  ).id
}

/**
 * Tells the tenant's messages which language and clock the person has. A browser on which they
 * turned messages on shows those of this tenant too.
 */
export function useIntroduction(tenantId: string | undefined) {
  const apis = useApis()
  const { person } = useActive()
  const { i18n } = useTranslation()
  const language = i18n.language === 'es' ? 'es' : 'en'
  const queries = useQueryClient()
  useQuery({
    queryKey: ['notifications', 'introduction', tenantId, person, language],
    staleTime: Infinity,
    queryFn:
      !tenantId || !person
        ? skipToken
        : async () => {
            const { timeZone } = Intl.DateTimeFormat().resolvedOptions()
            const subscription = await ownSubscription(person)
            await queries.invalidateQueries({ queryKey: BROWSER })
            accepted(
              await apis.notification.PUT('/v1/me/contact', { body: { language, timeZone } }),
            )
            if (subscription) await register(apis, subscription)
            return true
          },
  })
}

export function usePreferences() {
  const { notification } = useApis()
  return useQuery({
    queryKey: PREFERENCES,
    queryFn: async ({ signal }) => answer(await notification.GET('/v1/me/preferences', { signal })),
  })
}

export function useSetPreferences() {
  const { notification } = useApis()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async (body: Preferences) => {
      accepted(await notification.PUT('/v1/me/preferences', { body }))
    },
    retry: retryLost,
    onSettled: () => queries.invalidateQueries({ queryKey: PREFERENCES }),
  })
}

export type Browser = 'on' | 'off' | 'refused' | 'unsupported'

/** Whether this browser shows messages. */
export function useBrowser() {
  return useQuery({
    queryKey: BROWSER,
    queryFn: async (): Promise<Browser> => {
      if (!pushSupported()) return 'unsupported'
      if (Notification.permission === 'denied') return 'refused'
      return (await currentSubscription()) ? 'on' : 'off'
    },
  })
}

export function useStartPush() {
  const apis = useApis()
  const { person = '' } = useActive()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async () => {
      const { publicKey } = answer(await apis.notification.GET('/v1/push-key'))
      const subscription = await subscribeBrowser(publicKey, person)
      if (!subscription) return
      try {
        await register(apis, subscription)
      } catch (failure) {
        await subscription.unsubscribe()
        throw failure
      }
    },
    onSettled: () => queries.invalidateQueries({ queryKey: BROWSER }),
  })
}

async function forget(apis: Apis, subscription: PushSubscription) {
  const signal = AbortSignal.timeout(3000)
  const id = await register(apis, subscription, signal)
  await apis.notification.DELETE('/v1/me/push-subscriptions/{id}', {
    params: { path: { id } },
    signal,
  })
}

/**
 * Takes this browser off. What counts is that the browser itself lets go, which works offline
 * too: the service forgets a browser that its push service no longer knows.
 */
export function useStopPush() {
  const apis = useApis()
  const queries = useQueryClient()
  const { person, tenantId } = useActive()
  return async () => {
    // The operator console shares the browser with the app, and its people have no messages.
    if (!isOwner(person)) return
    try {
      const subscription = await currentSubscription()
      if (!subscription) return
      if (tenantId) await forget(apis, subscription).catch(() => undefined)
      await subscription.unsubscribe()
    } catch (failure) {
      console.warn('This browser could not be taken off the messages', failure)
    }
    await queries.invalidateQueries({ queryKey: BROWSER })
  }
}
