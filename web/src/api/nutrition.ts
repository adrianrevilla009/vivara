import {
  skipToken,
  useInfiniteQuery,
  useMutation,
  useQueries,
  useQuery,
  useQueryClient,
} from '@tanstack/react-query'
import { useAttempt } from './attempt'
import {
  accepted,
  answer,
  ApiError,
  retryLost,
  type AddFood,
  type ChangeEntry,
  type Food,
  type Goal,
  type LogFood,
  type Meal,
  type Measures,
  type NewRecipe,
} from './client'
import { useApis } from './context'

export const DIARY = 'diary'
export const OVERVIEW = 'nutrition-days'
const RECIPES = 'recipes'
const FOODS = 'foods'

/** With `waiting`, looks again every second until a consent has reached the diary. */
export function useDay(date: string, waiting = false) {
  const { nutrition } = useApis()
  return useQuery({
    queryKey: [DIARY, date],
    queryFn: async ({ signal }) =>
      answer(await nutrition.GET('/v1/diary/{date}', { params: { path: { date } }, signal })),
    refetchInterval: ({ state }) => (waiting && !state.data?.canLog ? 1000 : false),
  })
}

/** Everything that changes a day shows its new state at once. */
function useDiaryChange<Input, Result>(change: (input: Input) => Promise<Result>) {
  const queries = useQueryClient()
  return useMutation({
    mutationFn: change,
    retry: retryLost,
    onSettled: () => queries.invalidateQueries({ queryKey: [DIARY] }),
  })
}

export function useLogFood(date: string) {
  const { nutrition } = useApis()
  const attempt = useAttempt()
  return useDiaryChange(async (body: LogFood) => {
    const header = { 'Idempotency-Key': attempt.keyFor([date, body]) }
    const params = { path: { date }, header }
    const logged = answer(await nutrition.POST('/v1/diary/{date}/entries', { params, body }))
    attempt.done()
    return logged
  })
}

export function useRepeatMeal(date: string) {
  const { nutrition } = useApis()
  const attempt = useAttempt()
  return useDiaryChange(async (body: { from: string; meal: Meal }) => {
    const header = { 'Idempotency-Key': attempt.keyFor([date, body]) }
    const params = { path: { date }, header }
    const copied = answer(await nutrition.POST('/v1/diary/{date}/copies', { params, body }))
    attempt.done()
    return copied.entries
  })
}

export function useChangeEntry() {
  const { nutrition } = useApis()
  return useDiaryChange(async ({ id, change }: { id: string; change: ChangeEntry }) => {
    accepted(await nutrition.PUT('/v1/entries/{id}', { params: { path: { id } }, body: change }))
  })
}

export function useRemoveEntry() {
  const { nutrition } = useApis()
  return useDiaryChange(async (id: string) => {
    accepted(await nutrition.DELETE('/v1/entries/{id}', { params: { path: { id } } }))
  })
}

export function useSetTarget() {
  const { nutrition } = useApis()
  return useDiaryChange(async ({ from, goal }: { from: string; goal: Goal }) => {
    accepted(await nutrition.PUT('/v1/targets/{from}', { params: { path: { from } }, body: goal }))
  })
}

export function useRemoveTarget() {
  const { nutrition } = useApis()
  return useDiaryChange(async (from: string) => {
    accepted(await nutrition.DELETE('/v1/targets/{from}', { params: { path: { from } } }))
  })
}

export function useProposeTarget() {
  const { nutrition } = useApis()
  return useMutation({
    mutationFn: async (body: Measures) =>
      answer(await nutrition.POST('/v1/target-proposals', { body })),
    retry: retryLost,
  })
}

export function useOverview(from: string, to: string) {
  const { query } = useApis()
  return useQuery({
    queryKey: [OVERVIEW, from, to],
    queryFn: async ({ signal }) =>
      answer(await query.GET('/v1/nutrition/days', { params: { query: { from, to } }, signal })),
  })
}

export function useRecipes() {
  const { nutrition } = useApis()
  return useInfiniteQuery({
    queryKey: [RECIPES, 'list'],
    initialPageParam: null as string | null,
    queryFn: async ({ pageParam, signal }) =>
      answer(
        await nutrition.GET('/v1/recipes', {
          params: { query: pageParam ? { cursor: pageParam } : {} },
          signal,
        }),
      ),
    getNextPageParam: (page) => page.nextCursor,
  })
}

/** For its own number of portions unless `portions` says another. */
export function useRecipe(id: string, portions?: number) {
  const { nutrition } = useApis()
  return useQuery({
    queryKey: [RECIPES, id, portions],
    queryFn: async ({ signal }) =>
      answer(
        await nutrition.GET('/v1/recipes/{id}', {
          params: { path: { id }, query: portions ? { portions } : {} },
          signal,
        }),
      ),
  })
}

export function useAddRecipe() {
  const { nutrition } = useApis()
  const attempt = useAttempt()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async (body: NewRecipe) => {
      const params = { header: { 'Idempotency-Key': attempt.keyFor(body) } }
      const { id } = answer(await nutrition.POST('/v1/recipes', { params, body }))
      attempt.done()
      return id
    },
    retry: retryLost,
    onSuccess: () => queries.invalidateQueries({ queryKey: [RECIPES] }),
  })
}

export function useRemoveRecipe() {
  const { nutrition } = useApis()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async (id: string) => {
      const removed = await nutrition.DELETE('/v1/recipes/{id}', { params: { path: { id } } })
      // It is gone, perhaps by an attempt whose answer was lost.
      if (removed.response.status !== 404) accepted(removed)
    },
    retry: retryLost,
    onSuccess: () => queries.invalidateQueries({ queryKey: [RECIPES, 'list'] }),
  })
}

export const isBarcode = (text: string) => /^\d{8,14}$/.test(text)

/** Finds foods by name, or the one with a barcode. */
export function useFoods(text: string) {
  const { foods } = useApis()
  const find = async (signal: AbortSignal): Promise<Food[]> => {
    if (!isBarcode(text)) {
      const params = { query: { q: text } }
      return answer(await foods.GET('/v1/foods', { params, signal })).items
    }
    const params = { path: { code: text } }
    const found = await foods.GET('/v1/barcodes/{code}', { params, signal })
    // 400 is a check digit that does not fit: a typing error, or no code of a product.
    return found.response.status === 404 || found.response.status === 400 ? [] : [answer(found)]
  }
  return useQuery({
    queryKey: [FOODS, text],
    queryFn: text.length < 2 ? skipToken : ({ signal }) => find(signal),
    // While somebody types, the list stays; for a barcode it would be the wrong food.
    placeholderData: (before) => (isBarcode(text) ? undefined : before),
  })
}

/** The best match for each name; null when there is none, undefined while it is looked for. */
export function useFoodsNamed(names: string[]) {
  const { foods } = useApis()
  return useQueries({
    queries: names.map((name) => ({
      queryKey: [FOODS, name],
      queryFn: async ({ signal }: { signal: AbortSignal }) =>
        answer(await foods.GET('/v1/foods', { params: { query: { q: name } }, signal })).items,
    })),
    combine: (results) =>
      results.map(({ data, isError }) => (data ? (data[0] ?? null) : isError ? null : undefined)),
  })
}

/** Adds a food of one's own and reads it back as the catalog has it. */
export function useAddFood() {
  const { foods } = useApis()
  const attempt = useAttempt()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async (body: AddFood) => {
      const params = { header: { 'Idempotency-Key': attempt.keyFor(body) } }
      const { id } = answer(await foods.POST('/v1/foods', { params, body }))
      return answer(await foods.GET('/v1/foods/{id}', { params: { path: { id } } }))
    },
    retry: retryLost,
    onSuccess: () => {
      attempt.done()
      return queries.invalidateQueries({ queryKey: [FOODS] })
    },
  })
}

export const isGone = (error: Error | null) => error instanceof ApiError && error.status === 404
