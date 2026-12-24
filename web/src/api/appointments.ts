import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useAttempt } from './attempt'
import { accepted, answer, retryLost, type Appointment, type Offer, type Summary } from './client'
import { useApis } from './context'

const APPOINTMENTS = 'appointments'

function useChange<Input, Result>(change: (input: Input) => Promise<Result>) {
  const queries = useQueryClient()
  return useMutation({
    mutationFn: change,
    retry: retryLost,
    onSettled: () => queries.invalidateQueries({ queryKey: [APPOINTMENTS] }),
  })
}

const path = (id: string) => ({ params: { path: { id } } })

export function useProfessionals() {
  const { sessions } = useApis()
  return useQuery({
    queryKey: [APPOINTMENTS, 'professionals'],
    queryFn: async ({ signal }) =>
      answer(await sessions.GET('/v1/professionals', { signal })).items,
  })
}

export function useSlots(professional: string) {
  const { sessions } = useApis()
  return useQuery({
    queryKey: [APPOINTMENTS, 'slots', professional],
    queryFn: async ({ signal }) =>
      answer(await sessions.GET('/v1/professionals/{id}/slots', { ...path(professional), signal })),
  })
}

export function useAppointments() {
  const { sessions } = useApis()
  return useQuery({
    queryKey: [APPOINTMENTS, 'mine'],
    queryFn: async ({ signal }) => answer(await sessions.GET('/v1/appointments', { signal })).items,
  })
}

export function useAppointment(id: string) {
  const { sessions } = useApis()
  return useQuery({
    queryKey: [APPOINTMENTS, 'one', id],
    queryFn: async ({ signal }) =>
      answer(await sessions.GET('/v1/appointments/{id}', { ...path(id), signal })),
    // The other person opens it, ends it or calls it off.
    refetchInterval: ({ state }) => (state.data && isOver(state.data) ? false : 15_000),
  })
}

export const isOver = ({ status }: Appointment) => status === 'ENDED' || status === 'CANCELLED'

/** Books for the person themselves, or as a professional for a client. */
export type Booking = { startsAt: string } & (
  { professional: string } | { client: string; name: string }
)

export function useBookAppointment() {
  const { sessions } = useApis()
  const attempt = useAttempt()
  return useChange(async (booking: Booking) => {
    const header = { 'Idempotency-Key': attempt.keyFor(booking) }
    const { startsAt } = booking
    const { id } = answer(
      'client' in booking
        ? await sessions.POST('/v1/me/clients/{id}/appointments', {
            params: { header, path: { id: booking.client } },
            body: { name: booking.name, startsAt },
          })
        : await sessions.POST('/v1/appointments', {
            params: { header },
            body: { professionalId: booking.professional, startsAt },
          }),
    )
    attempt.done()
    return id
  })
}

export function useCancelAppointment(id: string) {
  const { sessions } = useApis()
  return useChange(async () => {
    accepted(await sessions.DELETE('/v1/appointments/{id}', path(id)))
  })
}

/** The professional opens the room, which can be repeated after the video server was away. */
export function useOpenSession(id: string) {
  const { sessions } = useApis()
  return useChange(async () => {
    accepted(await sessions.POST('/v1/appointments/{id}/opening', path(id)))
  })
}

export function useEndSession(id: string) {
  const { sessions } = useApis()
  return useChange(async () => {
    accepted(await sessions.POST('/v1/appointments/{id}/end', path(id)))
  })
}

/** Asks again until the professional has opened the room. Each visit gets its own ticket. */
export function useTicket(id: string, visit: number, wanted: boolean) {
  const { sessions } = useApis()
  return useQuery({
    queryKey: ['session-ticket', id, visit],
    queryFn: async () => answer(await sessions.POST('/v1/appointments/{id}/ticket', path(id))),
    enabled: wanted,
    refetchInterval: ({ state }) => (state.data?.ticket || state.error ? false : 3000),
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
    gcTime: 0,
    retry: retryLost,
  })
}

/** What the professional offers; null when they offer nothing yet. */
export function useOffer() {
  const { sessions } = useApis()
  return useQuery({
    queryKey: [APPOINTMENTS, 'offer'],
    queryFn: async ({ signal }) => {
      const result = await sessions.GET('/v1/me/offer', { signal })
      return result.response.status === 404 ? null : answer(result)
    },
  })
}

export function useChangeOffer() {
  const { sessions } = useApis()
  return useChange(async (body: Offer) => {
    accepted(await sessions.PUT('/v1/me/offer', { body }))
  })
}

export function useWithdrawOffer() {
  const { sessions } = useApis()
  return useChange(async () => {
    accepted(await sessions.DELETE('/v1/me/offer'))
  })
}

export function useAnswers(id: string) {
  const { sessions } = useApis()
  return useQuery({
    queryKey: [APPOINTMENTS, 'answers', id],
    queryFn: async ({ signal }) =>
      answer(await sessions.GET('/v1/appointments/{id}/answers', { ...path(id), signal })).items,
  })
}

export function useGiveAnswers(id: string) {
  const { sessions } = useApis()
  return useChange(async (answers: string[]) => {
    accepted(
      await sessions.PUT('/v1/appointments/{id}/answers', { ...path(id), body: { answers } }),
    )
  })
}

export function useNote(id: string) {
  const { sessions } = useApis()
  return useQuery({
    queryKey: [APPOINTMENTS, 'note', id],
    queryFn: async ({ signal }) =>
      answer(await sessions.GET('/v1/appointments/{id}/note', { ...path(id), signal })).text,
  })
}

export function useWriteNote(id: string) {
  const { sessions } = useApis()
  return useChange(async (text: string) => {
    accepted(await sessions.PUT('/v1/appointments/{id}/note', { ...path(id), body: { text } }))
  })
}

/** Null for a client while nothing is shared with them. */
export function useSummary(id: string) {
  const { sessions } = useApis()
  return useQuery({
    queryKey: [APPOINTMENTS, 'summary', id],
    queryFn: async ({ signal }) => {
      const result = await sessions.GET('/v1/appointments/{id}/summary', { ...path(id), signal })
      return result.response.status === 404 ? null : answer(result)
    },
    // It is shared during the session or after it, while the client looks at the page.
    refetchInterval: ({ state }) => (state.data === null ? 15_000 : false),
  })
}

export function useWriteSummary(id: string) {
  const { sessions } = useApis()
  return useChange(async (body: Summary) => {
    accepted(await sessions.PUT('/v1/appointments/{id}/summary', { ...path(id), body }))
  })
}
