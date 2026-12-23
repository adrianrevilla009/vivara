import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Problem } from '@/components/load-error'
import { focusWrong } from '@/components/nutrition/field'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'

/** A form with its title, one button, and what came of it. */
export function FormCard({
  title,
  action,
  sending,
  onSubmit,
  children,
}: {
  title: string
  action: string
  sending: { isPending: boolean; isSuccess: boolean; error: Error | null }
  onSubmit: () => void
  children: ReactNode
}) {
  const { t } = useTranslation()
  return (
    <Card>
      <CardContent>
        <form
          noValidate
          aria-label={title}
          className="grid gap-4"
          onSubmit={(event) => {
            event.preventDefault()
            focusWrong(event.currentTarget)
            onSubmit()
          }}
        >
          <h2 className="font-semibold">{title}</h2>
          {children}
          <div className="flex flex-wrap items-center gap-3">
            <Button type="submit" disabled={sending.isPending}>
              {sending.isPending ? t('form.saving') : action}
            </Button>
            <p role="status" className="text-sm empty:hidden">
              {sending.isSuccess && t('form.saved')}
            </p>
            <Problem error={sending.error} />
          </div>
        </form>
      </CardContent>
    </Card>
  )
}
