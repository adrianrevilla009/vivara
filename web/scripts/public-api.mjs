// Writes public/openapi.json: what a program with a key may call, and the webhooks. It takes from the contracts
// of the services the operations with `x-api-key: true`, with the addresses they have behind the gateway.
import { readFileSync, writeFileSync } from 'node:fs'
import { load } from 'js-yaml'

const SERVICES = ['tenant', 'booking', 'billing', 'integration']
const APP = 'https://app.vivara.localhost'
const AUTH = 'https://auth.vivara.localhost/realms/vivara/protocol/openid-connect/token'
const contracts = new URL('../../contracts/openapi/', import.meta.url)

const isObject = (it) => typeof it === 'object' && it !== null
const paths = {}
const webhooks = {}
const components = { securitySchemes: {} }
components.securitySchemes.key = {
  type: 'oauth2',
  description: 'The client id and the secret of a key. A token lives five minutes.',
  flows: { clientCredentials: { tokenUrl: AUTH, scopes: {} } },
}
const tags = []

for (const service of SERVICES) {
  const contract = load(readFileSync(new URL(`${service}/v1.yaml`, contracts), 'utf8'))
  const prefix = service.replace(/^./, (letter) => letter.toUpperCase())

  /** The same with references to this service's own components, which come along. */
  const taken = (it) => {
    if (Array.isArray(it)) return it.map(taken)
    if (!isObject(it)) return it
    if (typeof it.$ref !== 'string') {
      return Object.fromEntries(Object.entries(it).map(([key, value]) => [key, taken(value)]))
    }
    const [, , kind, name] = it.$ref.split('/')
    const known = (components[kind] ??= {})
    const own = `${prefix}${name}`
    if (!(own in known)) {
      known[own] = {} // before its content, which may lead back to it
      known[own] = taken(contract.components[kind][name])
    }
    return { ...it, $ref: `#/components/${kind}/${own}` }
  }
  const operation = ({ tags: named = [], ...rest }) => {
    delete rest['x-api-key']
    return { ...taken(rest), tags: named.map((tag) => `${service}: ${tag}`) }
  }

  for (const [path, methods] of Object.entries(contract.paths)) {
    const open = Object.entries(methods).filter(([, it]) => it['x-api-key'] === true)
    if (open.length === 0) continue
    const shared = methods.parameters && { parameters: taken(methods.parameters) }
    const operations = open.map(([method, it]) => [method, operation(it)])
    paths[`/api/${service}${path}`] = { ...shared, ...Object.fromEntries(operations) }
  }
  for (const [name, { post }] of Object.entries(contract.webhooks ?? {})) {
    webhooks[name] = { post: operation(post) }
  }
}
const used = [...Object.values(paths), ...Object.values(webhooks)].flatMap((methods) =>
  Object.values(methods).flatMap((it) => it.tags ?? []),
)
for (const name of new Set(used)) tags.push({ name })

const description =
  'What a program may do for a centre. An administrator makes a key under "Other tools"; its permissions decide ' +
  'which operations it opens. The keys of a centre may make 120 requests a minute to each service, then the ' +
  'answer is 429 with `Retry-After`. Errors are `application/problem+json`. Writes take an `Idempotency-Key`.'
const document = {
  openapi: '3.1.0',
  info: {
    title: 'Vivara public API',
    version: '1.0.0',
    description,
    license: { name: 'MIT', identifier: 'MIT' },
  },
  servers: [{ url: APP }],
  security: [{ key: [] }],
  tags,
  paths,
  webhooks,
  components,
}
writeFileSync(new URL('../public/openapi.json', import.meta.url), JSON.stringify(document))
