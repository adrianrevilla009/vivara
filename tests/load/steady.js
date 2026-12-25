// People who go on while parts of the system crash. Like the web app, each repeats a request with the same key until it
// is answered. tests/load/crashes.sh starts it, and compares what they were promised with what is there.
import http from 'k6/http'
import { sleep } from 'k6'
import { Counter, Trend } from 'k6/metrics'
import { api, classes, day, food, key, myToken, network } from './people.js'

const [entries, energy, bookings, repeated, lost] = ['entries', 'energy', 'bookings', 'repeated', 'lost'].map(
  (name) => new Counter(name),
)
const waited = new Trend('waited', true)

export const options = {
  ...network,
  scenarios: {
    steady: { executor: 'constant-vus', vus: Number(__ENV.PEOPLE), duration: __ENV.LASTS, gracefulStop: '5m' },
  },
  thresholds: { entries: ['count>100'], bookings: ['count>50'], lost: ['count<1'] },
}

/** True once the service has said yes; false when it refuses or stays silent for four minutes. */
function insist(path, body) {
  const begin = Date.now()
  const idempotencyKey = key()
  while (Date.now() - begin < 240000) {
    const { status } = http.post(`${api}/${path}`, body, {
      headers: {
        authorization: `Bearer ${myToken()}`,
        'content-type': 'application/json',
        'idempotency-key': idempotencyKey,
      },
      timeout: '10s',
    })
    if (status === 201) {
      waited.add(Date.now() - begin)
      return true
    }
    // What the client did wrong does not get better.
    if (status >= 400 && status < 500 && ![401, 408, 409, 429].includes(status)) {
      console.error(`${path} answered ${status}`)
      break
    }
    repeated.add(1)
    sleep(2)
  }
  lost.add(1)
  return false
}

let turn = 0
export default function () {
  const kcal = 100 + Math.floor(Math.random() * 400)
  if (insist(`nutrition/v1/diary/${day(-(turn % 7))}/entries`, food(kcal))) {
    entries.add(1)
    energy.add(kcal)
  }
  // Another class each time; nobody can book one twice.
  if (turn % 2 === 0 && turn / 2 < Math.min(classes.length, 90)) {
    if (insist(`booking/v1/classes/${classes[turn / 2]}/bookings`)) bookings.add(1)
  }
  turn++
  sleep(3)
}

export function handleSummary({ metrics }) {
  const of = (name) => metrics[name]?.values
  const said = {
    entries: of('entries')?.count ?? 0,
    energy: of('energy')?.count ?? 0,
    bookings: of('bookings')?.count ?? 0,
    repeated: of('repeated')?.count ?? 0,
    lost: of('lost')?.count ?? 0,
    longestWaitSeconds: Math.round((of('waited')?.max ?? 0) / 1000),
  }
  const text = JSON.stringify(said)
  return { stdout: `${text}\n`, [__ENV.SAID]: text }
}
