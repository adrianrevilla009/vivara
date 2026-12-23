import { useTranslation } from 'react-i18next'
import type { Credits } from '@/api/client'
import { Card, CardContent } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatDate } from '@/lib/times'

/** What somebody has, until when, and how it came to that. */
export function CreditsCard({ title, credits }: { title: string; credits: Credits }) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const { balance, unlimited, lots, lines } = credits
  return (
    <Card>
      <CardContent className="grid gap-4">
        <h2 className="font-semibold">{title}</h2>
        <p role="status" className="text-3xl font-bold tabular-nums">
          {unlimited ? t('credits.unlimited') : t('credits.count', { count: balance })}
        </p>
        {lots.length > 0 && (
          <ul aria-label={t('credits.lots')} className="grid gap-1 text-sm">
            {lots.map(({ left, expiresAt }, i) => (
              <li key={i}>
                {expiresAt
                  ? t('credits.until', { count: left, date: formatDate(expiresAt, region) })
                  : t('credits.count', { count: left })}
              </li>
            ))}
          </ul>
        )}
        {lines.length > 0 && (
          <details className="text-sm">
            <summary className="focus-visible:ring-ring/60 min-h-6 cursor-pointer rounded outline-none focus-visible:ring-[3px]">
              {t('credits.history')}
            </summary>
            <ul className="mt-2 grid gap-1">
              {lines.map(({ kind, credits: change, at }, i) => (
                <li key={i} className="flex justify-between gap-3">
                  <span>
                    {t(`credits.kind.${kind}`)}
                    <span className="text-muted-foreground"> · {formatDate(at, region)}</span>
                  </span>
                  <span className="tabular-nums">
                    {new Intl.NumberFormat(region, { signDisplay: 'exceptZero' }).format(change)}
                  </span>
                </li>
              ))}
            </ul>
          </details>
        )}
      </CardContent>
    </Card>
  )
}
