import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { useDecide, useReports } from '@/api/chat'
import type { Report } from '@/api/client'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatInstant } from '@/lib/times'
import { useActive } from '@/tenancy/active'

/** Messages that members reported, for whoever decides about them. */
export function ReportsPage() {
  const { t } = useTranslation()
  const { may } = useActive()
  if (!may('chat:moderate')) {
    return <PageHeading title={t('reports.title')} text={t('problem.forbidden')} />
  }
  return (
    <>
      <PageHeading title={t('reports.title')} text={t('reports.text')} />
      <div className="grid max-w-3xl gap-6">
        <Button asChild variant="outline" className="justify-self-start">
          <Link to="/messages">{t('conversation.back')}</Link>
        </Button>
        <Reports />
      </div>
    </>
  )
}

function Reports() {
  const { t } = useTranslation()
  const reports = useReports()
  const decide = useDecide()
  if (reports.isPending) return <Loading />
  if (!reports.data) {
    return <LoadError error={reports.error} retry={() => void reports.refetch()} />
  }
  return (
    <>
      <Problem error={decide.error} />
      {reports.data.length === 0 && (
        <Card>
          <p className="text-muted-foreground p-10 text-center">{t('reports.empty')}</p>
        </Card>
      )}
      <ul className="grid gap-4">
        {reports.data.map((report) => (
          <li key={report.id}>
            <Reported
              report={report}
              disabled={decide.isPending}
              onDecide={(hide) => {
                decide.mutate({ id: report.id, hide })
              }}
            />
          </li>
        ))}
      </ul>
    </>
  )
}

function Reported({
  report: { author, text, writtenAt, reasons },
  disabled,
  onDecide,
}: {
  report: Report
  disabled: boolean
  onDecide: (hide: boolean) => void
}) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const time = formatInstant(writtenAt, Intl.DateTimeFormat().resolvedOptions().timeZone, region)
  return (
    <Card>
      <CardContent className="grid gap-3 text-sm">
        <h2 className="font-semibold">{t('reports.by', { name: author, time })}</h2>
        <blockquote className="border-l-2 pl-4 wrap-anywhere whitespace-pre-wrap">
          {text}
        </blockquote>
        <h3 className="font-medium">{t('reports.reasons')}</h3>
        <ul className="list-disc pl-5">
          {reasons.map((reason, index) => (
            <li key={index} className="wrap-anywhere">
              {reason}
            </li>
          ))}
        </ul>
        <div className="flex flex-wrap gap-2">
          <Button
            disabled={disabled}
            aria-label={t('reports.hideOf', { name: author })}
            onClick={() => {
              onDecide(true)
            }}
          >
            {t('reports.hide')}
          </Button>
          <Button
            variant="outline"
            disabled={disabled}
            aria-label={t('reports.leaveOf', { name: author })}
            onClick={() => {
              onDecide(false)
            }}
          >
            {t('reports.leave')}
          </Button>
        </div>
      </CardContent>
    </Card>
  )
}
