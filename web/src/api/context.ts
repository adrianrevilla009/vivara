import { createContext, use } from 'react'
import type { Apis } from './client'

export const ApisContext = createContext<Apis | null>(null)

export function useApis(): Apis {
  const apis = use(ApisContext)
  if (!apis) throw new Error('ApisContext is missing')
  return apis
}
