import { SpanStatusCode } from '@opentelemetry/api'
import { InMemorySpanExporter } from '@opentelemetry/sdk-trace'
import { beforeEach, expect, test } from 'vitest'
import { startTelemetry } from '@/telemetry/telemetry'
import { json, session, stubApi } from '@/test/fakes'
import { createReferenceApi } from './client'

const exporter = new InMemorySpanExporter()
const provider = startTelemetry(exporter)
const id = '0194d3f0-0000-7000-8000-000000000001'
const spans = async () => {
  await provider.forceFlush()
  return exporter.getFinishedSpans()
}

beforeEach(() => {
  exporter.reset()
})

test('a request carries the token and the context of its span', async () => {
  const api = stubApi(() => json({ id }))
  await createReferenceApi(session()).GET('/v1/items/{id}', { params: { path: { id } } })

  const request = api.mock.calls[0]?.[0]
  const [span] = await spans()
  expect(request?.headers.get('Authorization')).toBe('Bearer token-1')
  expect(span?.name).toBe('GET /v1/items/{id}')
  expect(request?.headers.get('traceparent')).toBe(
    `00-${span?.spanContext().traceId}-${span?.spanContext().spanId}-01`,
  )
})

test('failed requests are marked in the trace', async () => {
  const client = createReferenceApi(session())
  stubApi(() => json({}, 500))
  await client.GET('/v1/items')
  stubApi(() => {
    throw new TypeError('network')
  })
  await expect(client.GET('/v1/items')).rejects.toThrow('network')

  expect((await spans()).map((span) => span.status.code)).toEqual([
    SpanStatusCode.ERROR,
    SpanStatusCode.ERROR,
  ])
})

test('an ended session is forgotten, other refusals keep it', async () => {
  const current = session()
  const client = createReferenceApi(current)
  stubApi(() => json({}, 403))
  await client.GET('/v1/items')
  expect(current.removeUser).not.toHaveBeenCalled()
  stubApi(() => json({}, 401))
  await client.GET('/v1/items')
  expect(current.removeUser).toHaveBeenCalledOnce()
})
