import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useAttempt } from './attempt'
import {
  accepted,
  answer,
  retryLost,
  type FigureKind,
  type NewBenchmarkResult,
  type NewExercise,
  type NewProgram,
  type NewResult,
  type NewWod,
  type NewWorkout,
} from './client'
import { useApis } from './context'

export const TRAINING = 'training'

/** A workout changes records, progress and programs, so every change shows all of them again. */
function useChange<Input, Result>(change: (input: Input) => Promise<Result>) {
  const queries = useQueryClient()
  return useMutation({
    mutationFn: change,
    retry: retryLost,
    onSettled: () => queries.invalidateQueries({ queryKey: [TRAINING] }),
  })
}

/** For requests that must not happen twice; `send` gets the key for its input. */
function useCreate<Input, Result>(
  send: (input: Input, header: { 'Idempotency-Key': string }) => Promise<Result>,
) {
  const attempt = useAttempt()
  return useChange(async (input: Input) => {
    const result = await send(input, { 'Idempotency-Key': attempt.keyFor(input) })
    attempt.done()
    return result
  })
}

const path = (id: string) => ({ params: { path: { id } } })

export function useExercises() {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'exercises'],
    queryFn: async ({ signal }) => answer(await training.GET('/v1/exercises', { signal })).items,
  })
}

export function useAddExercise() {
  const { training } = useApis()
  return useCreate(async (body: NewExercise, header) =>
    answer(await training.POST('/v1/exercises', { params: { header }, body })),
  )
}

export function useRetireExercise() {
  const { training } = useApis()
  return useChange(async (id: string) => {
    accepted(await training.DELETE('/v1/exercises/{id}', path(id)))
  })
}

export function useWorkouts(from: string, to: string) {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'workouts', from, to],
    queryFn: async ({ signal }) =>
      answer(await training.GET('/v1/workouts', { params: { query: { from, to } }, signal })).items,
  })
}

export function useWorkout(id: string) {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'workout', id],
    queryFn: async ({ signal }) =>
      answer(await training.GET('/v1/workouts/{id}', { ...path(id), signal })),
  })
}

export function useLogWorkout() {
  const { training } = useApis()
  return useCreate(async (body: NewWorkout, header) =>
    answer(await training.POST('/v1/workouts', { params: { header }, body })),
  )
}

export function useChangeWorkout(id: string) {
  const { training } = useApis()
  return useChange(async (body: NewWorkout) => {
    accepted(await training.PUT('/v1/workouts/{id}', { ...path(id), body }))
  })
}

export function useDeleteWorkout(id: string) {
  const { training } = useApis()
  return useChange(async () => {
    accepted(await training.DELETE('/v1/workouts/{id}', path(id)))
  })
}

export function useRecords() {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'records'],
    queryFn: async ({ signal }) => answer(await training.GET('/v1/records', { signal })).items,
  })
}

export function useProgress(exercise: string) {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'progress', exercise],
    queryFn: async ({ signal }) =>
      answer(await training.GET('/v1/exercises/{id}/progress', { ...path(exercise), signal })),
  })
}

export function useStreak(today: string) {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'streak', today],
    queryFn: async ({ signal }) =>
      answer(await training.GET('/v1/streak', { params: { query: { today } }, signal })),
  })
}

export function usePrograms() {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'programs'],
    queryFn: async ({ signal }) => answer(await training.GET('/v1/programs', { signal })).items,
  })
}

export function useProgram(id: string) {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'program', id],
    queryFn: async ({ signal }) =>
      answer(await training.GET('/v1/programs/{id}', { ...path(id), signal })),
  })
}

/** Writes a new program, or changes the one with this id. */
export function useSaveProgram(id?: string) {
  const { training } = useApis()
  return useCreate(async (body: NewProgram, header) => {
    if (id) accepted(await training.PUT('/v1/programs/{id}', { ...path(id), body }))
    else answer(await training.POST('/v1/programs', { params: { header }, body }))
  })
}

export function useRemoveProgram() {
  const { training } = useApis()
  return useChange(async (id: string) => {
    accepted(await training.DELETE('/v1/programs/{id}', path(id)))
  })
}

export function useAssignProgram() {
  const { training } = useApis()
  return useCreate(
    async (
      { id, ...body }: { id: string; personId: string; name: string; startsOn: string },
      header,
    ) => {
      const params = { header, path: { id } }
      answer(await training.POST('/v1/programs/{id}/assignments', { params, body }))
    },
  )
}

export function useAssignments() {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'assignments'],
    queryFn: async ({ signal }) => answer(await training.GET('/v1/assignments', { signal })).items,
  })
}

/** Ends a program of the person themselves, or one that staff gave to somebody. */
export function useEndAssignment() {
  const { training } = useApis()
  return useChange(async (id: string) => {
    accepted(await training.DELETE('/v1/assignments/{id}', path(id)))
  })
}

export function useMyPrograms() {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'my-programs'],
    queryFn: async ({ signal }) => answer(await training.GET('/v1/me/programs', { signal })).items,
  })
}

export function useWods(from: string, to: string) {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'wods', from, to],
    queryFn: async ({ signal }) =>
      answer(await training.GET('/v1/wods', { params: { query: { from, to } }, signal })).items,
  })
}

export function usePublishWod() {
  const { training } = useApis()
  return useCreate(async (body: NewWod, header) => {
    answer(await training.POST('/v1/wods', { params: { header }, body }))
  })
}

export function useWithdrawWod() {
  const { training } = useApis()
  return useChange(async (id: string) => {
    accepted(await training.DELETE('/v1/wods/{id}', path(id)))
  })
}

export function useWodResult(id: string) {
  const { training } = useApis()
  return useChange(async (body: NewResult | null) => {
    accepted(
      body
        ? await training.PUT('/v1/wods/{id}/result', { ...path(id), body })
        : await training.DELETE('/v1/wods/{id}/result', path(id)),
    )
  })
}

export function useBenchmarks() {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'benchmarks'],
    queryFn: async ({ signal }) => answer(await training.GET('/v1/benchmarks', { signal })).items,
    staleTime: Infinity,
  })
}

const coded = (code: string) => ({ params: { path: { code } } })

export function useBenchmarkResults(code: string) {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'benchmark-results', code],
    queryFn: async ({ signal }) =>
      answer(await training.GET('/v1/benchmarks/{code}/results', { ...coded(code), signal })).items,
  })
}

export function useBenchmarkResult(code: string) {
  const { training } = useApis()
  return useCreate(async (body: NewBenchmarkResult, header) => {
    const params = { header, path: { code } }
    answer(await training.POST('/v1/benchmarks/{code}/results', { params, body }))
  })
}

export function useDeleteBenchmarkResult(code: string) {
  const { training } = useApis()
  return useChange(async (id: string) => {
    const params = { path: { code, id } }
    accepted(await training.DELETE('/v1/benchmarks/{code}/results/{id}', { params }))
  })
}

/** Of a workout of the day, or of a benchmark. */
export type Contest = { wod: string } | { benchmark: string }

export function useLeaderboard(of: Contest) {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'leaderboard', of],
    queryFn: async ({ signal }) =>
      answer(
        'wod' in of
          ? await training.GET('/v1/wods/{id}/leaderboard', { ...path(of.wod), signal })
          : await training.GET('/v1/benchmarks/{code}/leaderboard', {
              ...coded(of.benchmark),
              signal,
            }),
      ),
  })
}

export function useVisibility() {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'visibility'],
    queryFn: async ({ signal }) => answer(await training.GET('/v1/me/leaderboards', { signal })),
  })
}

export function useChangeVisibility() {
  const { training } = useApis()
  return useChange(async (body: { shown: boolean; name: string | null }) => {
    accepted(await training.PUT('/v1/me/leaderboards', { body }))
  })
}

export function useFigures(kind: FigureKind, from: string, to: string) {
  const { training } = useApis()
  return useQuery({
    queryKey: [TRAINING, 'figures', kind, from, to],
    queryFn: async ({ signal }) =>
      answer(await training.GET('/v1/figures', { params: { query: { kind, from, to } }, signal }))
        .items,
  })
}

/** Notes a figure of a day; null deletes it. */
export function useNoteFigure(kind: FigureKind) {
  const { training } = useApis()
  return useChange(async ({ on, value }: { on: string; value: number | null }) => {
    const params = { path: { kind, on } }
    accepted(
      value === null
        ? await training.DELETE('/v1/figures/{kind}/{on}', { params })
        : await training.PUT('/v1/figures/{kind}/{on}', { params, body: { value } }),
    )
  })
}

/** Sends a file as it is. Sending it again changes nothing twice, but the person decides about that. */
export function useImportFile() {
  const { training } = useApis()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async (file: File) =>
      answer(
        await training.POST('/v1/imports', {
          params: { query: { timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone } },
          body: file as unknown as string,
          bodySerializer: (body) => body,
          headers: { 'Content-Type': 'application/octet-stream' },
        }),
      ),
    onSettled: () => queries.invalidateQueries({ queryKey: [TRAINING] }),
  })
}
