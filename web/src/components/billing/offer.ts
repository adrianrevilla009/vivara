import { useTranslation } from 'react-i18next'
import type { Product } from '@/api/client'
import { useAmounts } from '@/lib/amounts'

/** Says in words what a product gives and what it costs. */
export function useOffer() {
  const { t } = useTranslation()
  const { money } = useAmounts()
  return {
    gives: ({ kind, credits, validDays }: Product['offer']) =>
      kind === 'PACK'
        ? t('offer.pack', { count: credits ?? 0, days: validDays })
        : credits === null
          ? t('offer.unlimited')
          : t('offer.monthly', { count: credits }),
    costs: (cents: number, { kind }: Product['offer']) =>
      kind === 'PACK' ? money(cents) : t('offer.perMonth', { price: money(cents) }),
  }
}
