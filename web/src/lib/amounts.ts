import { useTranslation } from 'react-i18next'
import { regionOf } from '@/i18n/i18n'

/** Reads what people type: 1.5 and 1,5 are the same. Undefined when it is no number. */
export function parseAmount(text: string): number | undefined {
  const plain = text.trim().replace(',', '.')
  return /^\d+(\.\d+)?$/.test(plain) ? Number(plain) : undefined
}

export const MACROS = ['proteinG', 'carbohydrateG', 'fatG'] as const
export const GOAL_KEYS = ['energyKcal', ...MACROS] as const
export type GoalKey = (typeof GOAL_KEYS)[number]

const unitOf = (key: string) => (key.endsWith('Kcal') ? 'kcal' : key.endsWith('Mg') ? 'mg' : 'g')

/** Writes amounts the way the person's region does. */
export function useAmounts() {
  const { i18n } = useTranslation()
  const region = regionOf(i18n.language)
  const plain = (value: number, digits = 1) =>
    new Intl.NumberFormat(region, { maximumFractionDigits: digits }).format(value)
  return {
    region,
    plain,
    nutrient: (key: string, value: number) =>
      `${plain(value, key === 'energyKcal' ? 0 : 1)} ${unitOf(key)}`,
  }
}
