import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useReportMessage } from '@/api/chat'
import { Problem } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { WordsField } from '@/components/words-field'

export function ReportForm({
  id,
  number,
  onCancel,
}: {
  id: string
  number: number
  onCancel: () => void
}) {
  const { t } = useTranslation()
  const [reason, setReason] = useState('')
  const report = useReportMessage(id)
  if (report.isSuccess) return <p role="status">{t('conversation.reported')}</p>
  return (
    <form
      className="grid gap-3 border-t pt-3"
      onSubmit={(event) => {
        event.preventDefault()
        report.mutate({ number, reason: reason.trim() })
      }}
    >
      <WordsField
        label={t('conversation.reason')}
        autoFocus
        maxLength={500}
        value={reason}
        onChange={(event) => {
          setReason(event.target.value)
        }}
      />
      <p className="text-muted-foreground text-xs">{t('conversation.reportText')}</p>
      <Problem error={report.error} />
      <div className="flex flex-wrap gap-2">
        <Button type="submit" disabled={!reason.trim() || report.isPending}>
          {t('conversation.sendReport')}
        </Button>
        <Button type="button" variant="ghost" onClick={onCancel}>
          {t('common.cancel')}
        </Button>
      </div>
    </form>
  )
}
