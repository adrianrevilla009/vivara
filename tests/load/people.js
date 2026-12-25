// What the load tests share: people who sign in, and what they ask for.
import http from 'k6/http'
import { sleep } from 'k6'

export const password = open(__ENV.PASSWORD)
export const classes = JSON.parse(open(__ENV.CLASSES))
export const network = {
  hosts: { 'app.vivara.localhost': '127.0.0.1', 'auth.vivara.localhost': '127.0.0.1' },
  insecureSkipTLSVerify: true, // the local certificate is self-signed in CI
}
export const api = 'https://app.vivara.localhost/api'
export const any = (list) => list[Math.floor(Math.random() * list.length)]
/** A date near today, as the services write it. */
export const day = (ahead) => new Date(Date.now() + ahead * 86400000).toISOString().slice(0, 10)
export const key = () => `load-${Date.now()}-${__VU}-${Math.floor(Math.random() * 1e9)}`
export const jsonOf = (answer) => {
  try {
    return answer.json()
  } catch {
    return undefined
  }
}

const login = (person) => ({
  method: 'POST',
  url: 'https://auth.vivara.localhost/realms/vivara/protocol/openid-connect/token',
  body: { grant_type: 'password', client_id: 'vivara-e2e', username: `load-${person}`, password },
  params: { tags: { name: 'login' } },
})

/** Tokens for everybody; they live five minutes. */
export function signInAll(people) {
  const tokens = []
  for (let first = 1; first <= people; first += 10) {
    const some = Array.from({ length: Math.min(10, people - first + 1) }, (_, i) => login(first + i))
    for (const answer of http.batch(some)) tokens.push(jsonOf(answer)?.access_token)
  }
  if (tokens.some((token) => !token)) throw new Error('somebody cannot sign in')
  return tokens
}

let mine
/** The token of this virtual user, a new one every three minutes. Waits while nobody can sign in. */
export function myToken() {
  while (!mine || Date.now() - mine.at > 180000) {
    const { method, url, body, params } = login(__VU)
    const token = jsonOf(http.request(method, url, body, params))?.access_token
    if (token) mine = { token, at: Date.now() }
    else sleep(2)
  }
  return mine.token
}

export const food = (kcal) =>
  JSON.stringify({ meal: 'LUNCH', quick: { name: 'Load', energyKcal: kcal } })
