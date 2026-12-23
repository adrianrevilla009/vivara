import { skipToken, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import i18next from 'i18next'
import { useAttempt } from './attempt'
import {
  accepted,
  answer,
  ApiError,
  retryLost,
  type Eaten,
  type Food,
  type LogFood,
  type Meal,
} from './client'
import { useApis } from './context'
import { DIARY } from './nutrition'

const ANALYSES = 'analyses'
const ALLOWANCE = 'allowance'

export type Question = { photo: Blob } | { text: string; after?: string }

/** The language in which foods are named; the catalog has both. */
const language = () => (i18next.language.startsWith('es') ? 'es' : 'en')

export function useAsk() {
  const { photos } = useApis()
  const attempt = useAttempt()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async (question: Question) => {
      const about = 'photo' in question ? [question.photo.size, question.photo.type] : question
      const header = { 'Idempotency-Key': attempt.keyFor(about) }
      const params = { header, query: { language: language() } as const }
      const asked =
        'photo' in question
          ? await photos.POST('/v1/photos', {
              params,
              // The generated type of a binary body is a string.
              body: question.photo as unknown as string,
              bodySerializer: (photo) => photo,
              headers: { 'Content-Type': 'image/jpeg' },
            })
          : await photos.POST('/v1/sentences', { params, body: question })
      const { id } = answer(asked)
      attempt.done()
      return id
    },
    retry: retryLost,
    onSettled: () => queries.invalidateQueries({ queryKey: [ALLOWANCE] }),
  })
}

/** Looks again every second until a model has answered. */
export function useAnalysis(id: string | undefined) {
  const { photos } = useApis()
  return useQuery({
    queryKey: [ANALYSES, id],
    queryFn: id
      ? async ({ signal }) =>
          answer(await photos.GET('/v1/analyses/{id}', { params: { path: { id } }, signal }))
      : skipToken,
    // An answer never changes.
    staleTime: ({ state }) => (state.data && state.data.state !== 'WAITING' ? Infinity : 0),
    refetchInterval: ({ state }) => (state.data?.state === 'WAITING' ? 1000 : false),
  })
}

export function useAllowance() {
  const { photos } = useApis()
  return useQuery({
    queryKey: [ALLOWANCE],
    queryFn: async ({ signal }) => answer(await photos.GET('/v1/allowance', { signal })),
  })
}

/** Nobody waits for the answer: old analyses go by themselves. */
export function useForgetAnalysis() {
  const { photos } = useApis()
  return useMutation({
    mutationFn: async (id: string) => {
      accepted(await photos.DELETE('/v1/analyses/{id}', { params: { path: { id } } }))
    },
    retry: retryLost,
  })
}

/** A food of an analysis as the person confirms it. */
export interface Confirmed {
  /** Names this helping: sending it twice logs it once. */
  key: string
  candidate: number
  /** As the model called it, unless the person chose another food. */
  name: string
  food: Food
  grams: number
  /** It is in the diary already. */
  isLogged: boolean
}

/** What is known about a helping that is sent to the diary. */
export type Fate = 'sent' | 'logged' | 'refused'

/** Says what became of the guesses; that nobody hears how good they were is no reason to fail. */
export function useJudge() {
  const { photos } = useApis()
  return (id: string, eaten: Eaten[]) =>
    photos
      .PUT('/v1/analyses/{id}/verdict', { params: { path: { id } }, body: { eaten } })
      .catch(() => undefined)
}

/**
 * Logs every food, then judges the guesses. When a connection is lost a helping stays "sent": it may
 * be in the diary, so only the very same may be sent again.
 */
export function useConfirm(date: string, meal: Meal, onFate: (key: string, fate: Fate) => void) {
  const { nutrition } = useApis()
  const judge = useJudge()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async ({ id, foods }: { id: string; foods: Confirmed[] }) => {
      for (const { key, food, grams, isLogged } of foods) {
        if (isLogged) continue
        onFate(key, 'sent')
        const params = { path: { date }, header: { 'Idempotency-Key': key } }
        const body: LogFood = { meal, food: { id: food.id, amount: grams } }
        try {
          answer(await nutrition.POST('/v1/diary/{date}/entries', { params, body }))
          onFate(key, 'logged')
        } catch (error) {
          if (error instanceof ApiError && error.status < 500) onFate(key, 'refused')
          throw error
        }
      }
      const eaten = foods.map(({ candidate, name, food, grams }): Eaten => ({
        candidate,
        name,
        grams,
        foodId: food.id,
      }))
      await judge(id, eaten)
    },
    retry: retryLost,
    onSettled: () => queries.invalidateQueries({ queryKey: [DIARY] }),
  })
}
