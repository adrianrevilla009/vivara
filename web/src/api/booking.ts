import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useAttempt } from './attempt'
import {
  accepted,
  answer,
  retryLost,
  type GymClass,
  type NewClassType,
  type PlanClass,
  type PlanWeeklyClass,
  type Policy,
} from './client'
import { useApis } from './context'

const BOOKING = 'booking'

/** Seats change under everybody's hands, so every change shows the state of all lists again. */
function useChange<Input, Result>(change: (input: Input) => Promise<Result>) {
  const queries = useQueryClient()
  return useMutation({
    mutationFn: change,
    retry: retryLost,
    onSettled: () => queries.invalidateQueries({ queryKey: [BOOKING] }),
  })
}

/** For requests that must not happen twice; `send` gets the key for its input. */
function useCreate<Input>(
  send: (input: Input, key: { 'Idempotency-Key': string }) => Promise<void>,
) {
  const attempt = useAttempt()
  return useChange(async (input: Input) => {
    await send(input, { 'Idempotency-Key': attempt.keyFor(input) })
    attempt.done()
  })
}

/** A place that is being paid for is settled within moments. */
const soonIfPaying = (classes: GymClass[] | undefined, otherwise: number | false) =>
  classes?.some(({ booking }) => booking?.status === 'PAYING') ? 1500 : otherwise

const path = (id: string) => ({ params: { path: { id } } })

export function useClasses(from: string, to: string) {
  const { booking } = useApis()
  return useQuery({
    queryKey: [BOOKING, 'classes', from, to],
    queryFn: async ({ signal }) =>
      answer(await booking.GET('/v1/classes', { params: { query: { from, to } }, signal })).items,
    // Others book too.
    refetchInterval: ({ state }) => soonIfPaying(state.data, 30_000),
  })
}

export function useClass(id: string) {
  const { booking } = useApis()
  return useQuery({
    queryKey: [BOOKING, 'class', id],
    queryFn: async ({ signal }) =>
      answer(await booking.GET('/v1/classes/{id}', { ...path(id), signal })),
  })
}

export function useMyBookings() {
  const { booking } = useApis()
  return useQuery({
    queryKey: [BOOKING, 'mine'],
    queryFn: async ({ signal }) => answer(await booking.GET('/v1/bookings', { signal })).items,
    refetchInterval: ({ state }) => soonIfPaying(state.data, false),
  })
}

export function useBook() {
  const { booking } = useApis()
  return useCreate(async (id: string, header) => {
    answer(await booking.POST('/v1/classes/{id}/bookings', { params: { path: { id }, header } }))
  })
}

export function useCancelBooking() {
  const { booking } = useApis()
  return useChange(async (id: string) => {
    accepted(await booking.DELETE('/v1/bookings/{id}', path(id)))
  })
}

/** The file for the calendar of a phone or computer. */
export function useCalendarFile() {
  const { booking } = useApis()
  return useMutation({
    mutationFn: async () => answer(await booking.GET('/v1/bookings/calendar', { parseAs: 'blob' })),
    retry: retryLost,
  })
}

export function useClassList(id: string) {
  const { booking } = useApis()
  return useQuery({
    queryKey: [BOOKING, 'list', id],
    queryFn: async ({ signal }) =>
      answer(await booking.GET('/v1/classes/{id}/list', { ...path(id), signal })).items,
    refetchInterval: 15_000,
  })
}

export function useAddPerson(id: string) {
  const { booking } = useApis()
  return useCreate(async (personId: string, header) => {
    const params = { path: { id }, header }
    answer(await booking.POST('/v1/classes/{id}/list', { params, body: { personId } }))
  })
}

export function useRemovePerson() {
  const { booking } = useApis()
  return useChange(async (id: string) => {
    accepted(await booking.DELETE('/v1/list-entries/{id}', path(id)))
  })
}

export function useAttended() {
  const { booking } = useApis()
  return useChange(async (id: string) => {
    accepted(await booking.POST('/v1/list-entries/{id}/attendance', path(id)))
  })
}

export function useCheckIn() {
  const { booking } = useApis()
  return useChange(async (code: string) =>
    answer(await booking.POST('/v1/check-ins', { body: { code } })),
  )
}

export function useCompleteClass() {
  const { booking } = useApis()
  return useChange(async (id: string) => {
    accepted(await booking.POST('/v1/classes/{id}/completion', path(id)))
  })
}

export function useCallOff() {
  const { booking } = useApis()
  return useChange(async (id: string) => {
    accepted(await booking.POST('/v1/classes/{id}/cancellation', path(id)))
  })
}

export function usePlaces() {
  const { booking } = useApis()
  return useQuery({
    queryKey: [BOOKING, 'places'],
    queryFn: async ({ signal }) => answer(await booking.GET('/v1/locations', { signal })).items,
  })
}

export function useAddPlace() {
  const { booking } = useApis()
  return useCreate(async (body: { name: string; timeZone: string }, header) => {
    answer(await booking.POST('/v1/locations', { params: { header }, body }))
  })
}

export function useAddRoom(id: string) {
  const { booking } = useApis()
  return useCreate(async (body: { name: string; capacity: number }, header) => {
    const params = { path: { id }, header }
    answer(await booking.POST('/v1/locations/{id}/rooms', { params, body }))
  })
}

export function useCloseDay(id: string) {
  const { booking } = useApis()
  return useChange(async (date: string) => {
    const params = { path: { id, date } }
    accepted(await booking.PUT('/v1/locations/{id}/closed-days/{date}', { params }))
  })
}

export function useOpenDay(id: string) {
  const { booking } = useApis()
  return useChange(async (date: string) => {
    const params = { path: { id, date } }
    accepted(await booking.DELETE('/v1/locations/{id}/closed-days/{date}', { params }))
  })
}

export function useClassTypes() {
  const { booking } = useApis()
  return useQuery({
    queryKey: [BOOKING, 'types'],
    queryFn: async ({ signal }) => answer(await booking.GET('/v1/class-types', { signal })).items,
  })
}

export function useAddClassType() {
  const { booking } = useApis()
  return useCreate(async (body: NewClassType, header) => {
    answer(await booking.POST('/v1/class-types', { params: { header }, body }))
  })
}

export function useWeeklyClasses() {
  const { booking } = useApis()
  return useQuery({
    queryKey: [BOOKING, 'weekly'],
    queryFn: async ({ signal }) =>
      answer(await booking.GET('/v1/weekly-classes', { signal })).items,
  })
}

export type Plan = { once: PlanClass } | { weekly: PlanWeeklyClass }

export function usePlan() {
  const { booking } = useApis()
  return useCreate(async (plan: Plan, header) => {
    const params = { header }
    answer(
      'once' in plan
        ? await booking.POST('/v1/classes', { params, body: plan.once })
        : await booking.POST('/v1/weekly-classes', { params, body: plan.weekly }),
    )
  })
}

export function useEndWeeklyClass() {
  const { booking } = useApis()
  return useChange(async (id: string) => {
    accepted(await booking.DELETE('/v1/weekly-classes/{id}', path(id)))
  })
}

export function usePolicy() {
  const { booking } = useApis()
  return useQuery({
    queryKey: [BOOKING, 'policy'],
    queryFn: async ({ signal }) => answer(await booking.GET('/v1/policy', { signal })),
  })
}

export function useSetPolicy() {
  const { booking } = useApis()
  return useChange(async (body: Policy) => {
    accepted(await booking.PUT('/v1/policy', { body }))
  })
}
