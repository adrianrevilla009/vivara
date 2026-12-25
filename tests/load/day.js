// An evening in a centre: people look at the timetable, book, log what they ate and look at their trends.
// tests/load/day.sh starts it. The budgets are those of docs/plan/plan.md.
import { check } from 'k6'
import http from 'k6/http'
import { Counter } from 'k6/metrics'
import { any, api, classes, day, food, jsonOf, key, network, signInAll } from './people.js'

const people = Number(__ENV.PEOPLE)
const rate = Number(__ENV.RATE || 40)
const lasts = __ENV.LASTS || '3m'
const logged = new Counter('logged')

const steady = (exec, perSecond, phase, times) => ({
  executor: 'constant-arrival-rate', exec, rate: perSecond, preAllocatedVUs: Math.floor(people / 4),
  tags: { phase }, ...times,
})

export const options = {
  ...network,
  setupTimeout: '2m',
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
  scenarios: {
    warm_booking: steady('booking', 5, 'warmup', { duration: '30s' }),
    warm_diary: steady('diary', 5, 'warmup', { duration: '30s' }),
    booking: steady('booking', rate / 2, 'measured', { duration: lasts, startTime: '30s' }),
    diary: steady('diary', rate / 2, 'measured', { duration: lasts, startTime: '30s' }),
  },
  thresholds: {
    'http_req_duration{phase:measured,kind:read}': ['p(95)<200'],
    'http_req_duration{phase:measured,kind:write}': ['p(95)<400'],
    'http_req_duration{phase:measured,name:timetable}': ['p(95)<200'],
    'http_req_duration{phase:measured,name:my-classes}': ['p(95)<200'],
    'http_req_duration{phase:measured,name:diary-day}': ['p(95)<200'],
    'http_req_duration{phase:measured,name:trends}': ['p(95)<200'],
    'http_req_duration{phase:measured,name:book}': ['p(95)<400'],
    'http_req_duration{phase:measured,name:cancel}': ['p(95)<400'],
    'http_req_duration{phase:measured,name:log-food}': ['p(95)<400'],
    'http_req_failed{phase:measured}': ['rate<0.005'],
    checks: ['rate>0.995'],
    dropped_iterations: ['count<10'], // otherwise the load was lighter than it says
    logged: ['count>0'],
  },
}

export const setup = () => signInAll(people)

function ask(tokens, method, path, name, status, body) {
  const kind = method === 'GET' ? 'read' : 'write'
  const headers = { authorization: `Bearer ${tokens[__VU - 1]}` }
  if (method === 'POST') Object.assign(headers, { 'content-type': 'application/json', 'idempotency-key': key() })
  const answer = http.request(method, `${api}/${path}`, body, { headers, tags: { kind, name } })
  check(answer, { [`${name} answers ${status}`]: (it) => it.status === status })
  return answer
}

let booked
export function booking(tokens) {
  const dice = Math.random()
  if (dice < 0.5) {
    const from = Math.floor(Math.random() * 21)
    const period = `from=${day(from)}T00:00:00Z&to=${day(from + 7)}T00:00:00Z`
    ask(tokens, 'GET', `booking/v1/classes?${period}`, 'timetable', 200)
  } else if (dice < 0.75) {
    ask(tokens, 'GET', 'booking/v1/bookings', 'my-classes', 200)
  } else if (booked) {
    ask(tokens, 'DELETE', `booking/v1/bookings/${booked}`, 'cancel', 204)
    booked = undefined
  } else {
    booked = jsonOf(ask(tokens, 'POST', `booking/v1/classes/${any(classes)}/bookings`, 'book', 201))?.id
  }
}

export function diary(tokens) {
  const dice = Math.random()
  if (dice < 0.4) {
    ask(tokens, 'GET', `nutrition/v1/diary/${day(-Math.floor(Math.random() * 30))}`, 'diary-day', 200)
  } else if (dice < 0.7) {
    const days = Math.random() < 0.5 ? 7 : 90
    ask(tokens, 'GET', `query-service/v1/nutrition/days?from=${day(-days)}&to=${day(0)}`, 'trends', 200)
  } else {
    const date = day(-Math.floor(Math.random() * 10))
    const answer = ask(tokens, 'POST', `nutrition/v1/diary/${date}/entries`, 'log-food', 201, food(250))
    if (answer.status === 201) logged.add(1)
  }
}
