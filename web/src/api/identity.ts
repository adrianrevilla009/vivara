import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { accepted, answer, retryLost, type Consent, type Purpose } from './client'
import { forgetHere } from '@/offline/use-offline'
import { useApis } from './context'
import { DIARY, OVERVIEW } from './nutrition'
import { TRAINING } from './training'

export const ME = ['me']

/** Registers the person on their first visit and tells what they have agreed to. */
export function useMe() {
  const { identity } = useApis()
  return useQuery({
    queryKey: ME,
    queryFn: async ({ signal }) => answer(await identity.PUT('/v1/me', { signal })),
    staleTime: Infinity,
  })
}

/**
 * The versions of the texts under `consents` in the translations. Change them together: the
 * service keeps the version as evidence of what the person has read.
 */
const TEXTS: Record<Purpose, number> = {
  TERMS: 1,
  PRIVACY_POLICY: 1,
  HEALTH_DATA: 1,
  MARKETING: 1,
}

export interface Choice {
  consent: Consent
  granted: boolean
}

export function useDecide() {
  const { identity } = useApis()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async (choices: Choice[]) => {
      for (const { consent, granted } of choices) {
        accepted(
          await identity.PUT('/v1/me/consents/{purpose}', {
            params: { path: { purpose: consent.purpose } },
            body: { version: TEXTS[consent.purpose], granted },
          }),
        )
      }
    },
    retry: retryLost,
    onSettled: (_, __, choices) => {
      // Without the consent nothing of the diary and the workouts stays on the device.
      if (choices.some(({ consent, granted }) => consent.purpose === 'HEALTH_DATA' && !granted)) {
        void forgetHere()
        for (const kept of [DIARY, OVERVIEW, TRAINING]) queries.removeQueries({ queryKey: [kept] })
      }
      return queries.invalidateQueries({ queryKey: ME })
    },
  })
}
