import { skipToken, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import i18next from 'i18next'
import { useAttempt } from './attempt'
import {
  accepted,
  answer,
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
}

/** Logs every food, then says what became of the guesses. Sending the same again after a failure is safe. */
export function useConfirm(date: string, meal: Meal, onLogged: (key: string) => void) {
  const { nutrition, photos } = useApis()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async ({ id, foods }: { id: string; foods: Confirmed[] }) => {
      for (const { key, food, grams } of foods) {
        const params = { path: { date }, header: { 'Idempotency-Key': key } }
        const body: LogFood = { meal, food: { id: food.id, amount: grams } }
        answer(await nutrition.POST('/v1/diary/{date}/entries', { params, body }))
        onLogged(key)
      }
      const eaten = foods.map(({ candidate, name, food, grams }): Eaten => ({
        candidate,
        name,
        grams,
        foodId: food.id,
      }))
      // The meal is in the diary; that nobody hears how good the guess was is no reason to fail.
      await photos
        .PUT('/v1/analyses/{id}/verdict', { params: { path: { id } }, body: { eaten } })
        .catch(() => undefined)
    },
    retry: retryLost,
    onSettled: () => queries.invalidateQueries({ queryKey: [DIARY] }),
  })
}
