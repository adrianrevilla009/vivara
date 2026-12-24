import type { Appointment } from '@/api/client'
import { inHours, PERSON, uuid } from './booking'

export const EVA = { personId: uuid(20), name: 'Eva' }
export const ME = { personId: PERSON, name: 'Demo Owner' }

/** Of the person as the client, unless changed. */
export const appointment = (change: Partial<Appointment> = {}): Appointment => ({
  id: uuid(1),
  title: 'Nutrition',
  professional: EVA,
  client: ME,
  startsAt: inHours(0.1),
  endsAt: inHours(0.6),
  timeZone: 'Europe/Madrid',
  opensAt: inHours(-0.1),
  status: 'BOOKED',
  questions: 0,
  ...change,
})

export const API = '/video-sessions/v1'
export const ONE = `${API}/appointments/${uuid(1)}`
