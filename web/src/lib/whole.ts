import { parseAmount } from './amounts'

/** Reads a whole number between two limits; undefined when it is none. */
export function wholeNumber(text: string, least: number, most: number): number | undefined {
  const value = parseAmount(text)
  if (value === undefined || !Number.isInteger(value)) return undefined
  return value >= least && value <= most ? value : undefined
}
