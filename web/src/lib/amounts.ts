import i18next from 'i18next'
import { useTranslation } from 'react-i18next'
import { regionOf } from '@/i18n/i18n'

/**
 * Reads what people type: 1.5 and 1,5 are the same, and thousands may be grouped the way the
 * person's region does, so 2,000 is not 2 in English. Undefined when it is no number.
 */
export function parseAmount(text: string, region = regionOf(i18next.language)): number | undefined {
  const parts = new Intl.NumberFormat(region).formatToParts(12_345.6)
  const mark = parts.find(({ type }) => type === 'group')?.value === '.' ? '.' : ','
  const typed = text.trim()
  const grouped = new RegExp(`^[1-9]\\d{0,2}(\\${mark}\\d{3})+([.,]\\d+)?$`).test(typed)
  const plain = (grouped ? typed.replaceAll(mark, '') : typed).replace(',', '.')
  return /^\d+(\.\d+)?$/.test(plain) ? Number(plain) : undefined
}

/** Writes a number into a field so that `parseAmount` reads the same again. */
export const typedAmount = (value: number, region = regionOf(i18next.language)) =>
  new Intl.NumberFormat(region, { useGrouping: false, maximumFractionDigits: 3 }).format(value)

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
    money: (cents: number) =>
      new Intl.NumberFormat(region, { style: 'currency', currency: 'EUR' }).format(cents / 100),
    nutrient: (key: string, value: number) =>
      `${plain(value, key === 'energyKcal' ? 0 : 1)} ${unitOf(key)}`,
  }
}
