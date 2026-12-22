import { createContext, use } from 'react'
import type { ReferenceApi } from './client'

export const ReferenceApiContext = createContext<ReferenceApi | null>(null)

export function useReferenceApi(): ReferenceApi {
  const api = use(ReferenceApiContext)
  if (!api) throw new Error('ReferenceApiContext is missing')
  return api
}
