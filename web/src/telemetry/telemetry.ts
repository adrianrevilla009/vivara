import {
  context,
  propagation,
  SpanKind,
  SpanStatusCode,
  trace,
  type Span,
} from '@opentelemetry/api'
import { W3CTraceContextPropagator } from '@opentelemetry/core'
import { OTLPTraceExporter } from '@opentelemetry/exporter-trace-otlp-http'
import { resourceFromAttributes } from '@opentelemetry/resources'
import { BatchSpanProcessor, TracerProvider, type SpanExporter } from '@opentelemetry/sdk-trace'
import type { Middleware } from 'openapi-fetch'

/** Spans go to the gateway on the same origin, which accepts them from signed-in people only. */
export function otlpExporter(token: () => Promise<string | undefined>): SpanExporter {
  return new OTLPTraceExporter({
    url: '/otlp/v1/traces',
    headers: async () => {
      const value = await token()
      return value ? { Authorization: `Bearer ${value}` } : {}
    },
  })
}

export function startTelemetry(exporter: SpanExporter): TracerProvider {
  const provider = new TracerProvider({
    resource: resourceFromAttributes({ 'service.name': 'web' }),
    spanProcessors: [new BatchSpanProcessor({ exporter, scheduledDelayMillis: 2000 })],
  })
  trace.setGlobalTracerProvider(provider)
  propagation.setGlobalPropagator(new W3CTraceContextPropagator())
  return provider
}

/**
 * One client span per API call. Its context travels in the `traceparent`
 * header, so the browser and the services share a trace. Names use the path
 * template of the contract, never an id.
 */
export function tracingMiddleware(): Middleware {
  const spans = new Map<string, Span>()
  const take = (id: string) => {
    const span = spans.get(id)
    spans.delete(id)
    return span
  }
  return {
    onRequest({ id, request, schemaPath }) {
      const span = trace.getTracer('vivara-web').startSpan(`${request.method} ${schemaPath}`, {
        kind: SpanKind.CLIENT,
        attributes: { 'http.request.method': request.method, 'url.template': schemaPath },
      })
      spans.set(id, span)
      propagation.inject(trace.setSpan(context.active(), span), request.headers, {
        set: (headers, key, value) => {
          headers.set(key, value)
        },
      })
      return request
    },
    onResponse({ id, response }) {
      const span = take(id)
      span?.setAttribute('http.response.status_code', response.status)
      if (!response.ok) span?.setStatus({ code: SpanStatusCode.ERROR })
      span?.end()
    },
    onError({ id }) {
      const span = take(id)
      span?.setStatus({ code: SpanStatusCode.ERROR, message: 'network error' })
      span?.end()
    },
  }
}
