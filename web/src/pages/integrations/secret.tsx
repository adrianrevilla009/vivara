import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'

/** What is shown once and never again. */
export function Secret({ title, values }: { title: string; values: Record<string, string> }) {
  const { t } = useTranslation()
  const [copied, setCopied] = useState('')
  return (
    <Card role="region" aria-label={title} className="ring-ring ring-2">
      <CardContent className="grid gap-4">
        <h3 className="font-semibold">{title}</h3>
        <p className="text-sm">{t('integrations.once')}</p>
        <dl className="grid gap-3 text-sm">
          {Object.entries(values).map(([name, value]) => (
            <div key={name} className="grid gap-1">
              <dt className="font-medium">{name}</dt>
              <dd className="flex flex-wrap items-center gap-3">
                <code className="wrap-anywhere">{value}</code>
                <Button
                  variant="outline"
                  aria-label={t('integrations.copyWhat', { what: name })}
                  onClick={() => {
                    void navigator.clipboard.writeText(value).then(() => {
                      setCopied(name)
                    })
                  }}
                >
                  {t('integrations.copy')}
                </Button>
              </dd>
            </div>
          ))}
        </dl>
        <p role="status" className="text-sm empty:hidden">
          {copied && t('integrations.copied', { what: copied })}
        </p>
      </CardContent>
    </Card>
  )
}
