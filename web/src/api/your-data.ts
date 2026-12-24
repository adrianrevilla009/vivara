import { useMutation } from '@tanstack/react-query'
import { accepted, answer, retryLost, type Apis, type PersonalData } from './client'
import { useApis } from './context'
import { forgetHere } from '@/offline/use-offline'

const MINE = '/v1/me/data'

/** Every service that can hold something about a person. */
const PARTS = {
  identity: ({ identity }) => identity.GET(MINE),
  tenant: ({ tenant }) => tenant.GET(MINE),
  audit: ({ audit }) => audit.GET(MINE),
  'food-catalog': ({ foods }) => foods.GET(MINE),
  nutrition: ({ nutrition }) => nutrition.GET(MINE),
  'photo-analysis': ({ photos }) => photos.GET(MINE),
  'query-service': ({ query }) => query.GET(MINE),
  billing: ({ billing }) => billing.GET(MINE),
  booking: ({ booking }) => booking.GET(MINE),
  notification: ({ notification }) => notification.GET(MINE),
  'video-sessions': ({ sessions }) => sessions.GET(MINE),
  chat: ({ chat }) => chat.GET(MINE),
  training: ({ training }) => training.GET(MINE),
  integration: ({ integration }) => integration.GET(MINE),
} satisfies Record<string, (apis: Apis) => Promise<Answer>>

interface Answer {
  data?: PersonalData
  error?: unknown
  response: Response
}
export type Part = keyof typeof PARTS

export interface Everything {
  exportedAt: string
  parts: Partial<Record<Part, PersonalData['sections']>>
  /** The parts that did not answer. They are in the file too, so nobody takes it for complete. */
  missing: Part[]
}

/** Joins what all services hold to one file. One that is away does not cost the rest. */
export function useCollect() {
  const apis = useApis()
  return useMutation({
    mutationFn: async (): Promise<Everything> => {
      const all: Everything = { exportedAt: new Date().toISOString(), parts: {}, missing: [] }
      const asked = Object.keys(PARTS) as Part[]
      const answers = await Promise.allSettled(asked.map((part) => collect(apis, part)))
      asked.forEach((part, i) => {
        const one = answers[i]
        if (one?.status === 'fulfilled') all.parts[part] = one.value
        else all.missing.push(part)
      })
      return all
    },
  })
}

async function collect(apis: Apis, part: Part) {
  const ask: (apis: Apis) => Promise<Answer> = PARTS[part]
  return answer(await ask(apis)).sections
}

export function useDeleteAccount() {
  const { identity } = useApis()
  return useMutation({
    mutationFn: async () => {
      accepted(await identity.POST('/v1/me/erasure'))
    },
    retry: retryLost,
    onSuccess: forgetHere,
  })
}
