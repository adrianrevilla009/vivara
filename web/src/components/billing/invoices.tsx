import { useTranslation } from 'react-i18next'
import type { Invoice } from '@/api/client'
import { Card } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatDate } from '@/lib/times'

export function Invoices({ invoices }: { invoices: Invoice[] }) {
  const { t } = useTranslation()
  const { region, money } = useAmounts()
  if (invoices.length === 0) return null
  return (
    <section aria-label={t('invoices.title')} className="grid gap-3">
      <h2 className="font-semibold">{t('invoices.title')}</h2>
      <Card>
        <ul className="divide-y">
          {invoices.map(({ number, cents, status, issuedAt, page, pdf }, i) => {
            const name = number ?? t('invoices.draft')
            return (
              <li key={number ?? i} className="flex flex-wrap items-center gap-3 px-5 py-3 text-sm">
                <span className="grid min-w-40 flex-1">
                  <span className="font-medium wrap-anywhere">{name}</span>
                  <span className="text-muted-foreground">
                    {formatDate(issuedAt, region)} · {t(`invoices.${status}`)}
                  </span>
                </span>
                <span className="tabular-nums">{money(cents)}</span>
                {[
                  { url: page, words: 'invoices.open', what: 'invoices.openName' } as const,
                  { url: pdf, words: 'invoices.pdf', what: 'invoices.pdfName' } as const,
                ].map(
                  ({ url, words, what }) =>
                    url && (
                      <a
                        key={words}
                        href={url}
                        target="_blank"
                        rel="noreferrer"
                        aria-label={t(what, { number: name })}
                        className="focus-visible:ring-ring/60 rounded underline underline-offset-2 outline-none focus-visible:ring-[3px]"
                      >
                        {t(words)}
                      </a>
                    ),
                )}
              </li>
            )
          })}
        </ul>
      </Card>
    </section>
  )
}
