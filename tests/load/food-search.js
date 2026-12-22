// People search foods while they type, by name and by barcode.
// tests/load/food-search.sh starts it with a token and a sample of real foods.
import { check } from 'k6'
import exec from 'k6/execution'
import http from 'k6/http'

const sample = JSON.parse(open(__ENV.SAMPLE)) // { names: [...], barcodes: [...] }
const authorization = open(__ENV.AUTH).trim().replace(/^Authorization: /, '')
const rate = Number(__ENV.RATE || 40)

// What people look for, in both languages, with typing errors and unfinished words.
const usual = [
  'leche', 'leche entera', 'pan integral', 'arroz', 'pollo', 'pechuga de pollo', 'yogur natural',
  'huevo', 'aceite de oliva', 'tomate', 'manzana', 'plátano', 'atún', 'queso fresco', 'garbanzos',
  'milk', 'whole milk', 'bread', 'chicken breast', 'rice', 'greek yogurt', 'eggs', 'olive oil',
  'apple', 'banana', 'peanut butter', 'cheddar cheese', 'oat', 'coca cola', 'chocolate',
  'lech', 'poll', 'yogu', 'chick', 'choc', 'mantekilla', 'brocoly', 'ga', 'pa',
]

export const options = {
  hosts: { 'app.vivara.localhost': '127.0.0.1' },
  insecureSkipTLSVerify: true, // the local certificate is self-signed in CI
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
  scenarios: {
    warmup: {
      executor: 'constant-arrival-rate', rate: 10, duration: '20s', preAllocatedVUs: 20,
      tags: { phase: 'warmup' },
    },
    search: {
      executor: 'constant-arrival-rate', rate, duration: '3m', startTime: '20s',
      preAllocatedVUs: 50, maxVUs: 200, tags: { phase: 'measured' },
    },
  },
  thresholds: {
    'http_req_duration{phase:measured}': ['p(95)<200'],
    'http_req_duration{phase:measured,kind:name}': ['p(95)<200'],
    'http_req_duration{phase:measured,kind:barcode}': ['p(95)<200'],
    'http_req_failed{phase:measured}': ['rate<0.005'],
    checks: ['rate>0.995'],
    dropped_iterations: ['count<10'], // otherwise the load was lighter than it says
  },
}

const any = (list) => list[Math.floor(Math.random() * list.length)]

export default function () {
  const base = 'https://app.vivara.localhost/api/food-catalog/v1'
  const dice = exec.scenario.iterationInTest % 10
  const barcode = dice === 0
  const text = dice < 6 ? any(usual) : any(sample.names)
  const url = barcode
    ? `${base}/barcodes/${any(sample.barcodes)}`
    : `${base}/foods?q=${encodeURIComponent(text)}`
  const answer = http.get(url, {
    headers: { authorization },
    tags: { kind: barcode ? 'barcode' : 'name', name: barcode ? 'barcode' : 'search' },
  })
  check(answer, {
    'answers': ({ status }) => status === 200,
    // A name or barcode taken from the catalog has to lead to something.
    'finds what is there': ({ body }) => (!barcode && dice < 6) || (body ?? '').includes('"nutrition"'),
  })
}
