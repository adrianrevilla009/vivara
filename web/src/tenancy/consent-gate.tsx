import { useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useMatch } from 'react-router'
import type { Consent, Purpose } from '@/api/client'
import { useDecide, useMe } from '@/api/identity'
import { messageOf } from '@/api/problem'
import { FullPageSpinner } from '@/components/full-page-spinner'
import { AccountMenu } from '@/components/layout/account-menu'
import { PageHeading } from '@/components/layout/page-heading'
import { LanguageMenu, ThemeMenu } from '@/components/layout/preference-menus'
import { LoadError } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { ConsentText } from './consent-text'

/** Nobody uses the app without having agreed to its current terms. Optional consents start as a no. */
export function ConsentGate({ children }: { children: ReactNode }) {
  const me = useMe()
  // Whoever does not agree must still be able to take their data and leave.
  const leaving = useMatch('/your-data')
  if (me.isPending) return <FullPageSpinner />
  if (!me.data) {
    return (
      <main className="mx-auto max-w-md p-6">
        <LoadError error={me.error} retry={() => void me.refetch()} />
      </main>
    )
  }
  const missing = me.data.consents.some(({ required, inForce }) => required && !inForce)
  return missing && !leaving ? <AskForConsent consents={me.data.consents} /> : children
}

function AskForConsent({ consents }: { consents: Consent[] }) {
  const { t } = useTranslation()
  const decide = useDecide()
  const asked = consents.filter(({ inForce }) => !inForce)
  const [granted, setGranted] = useState<ReadonlySet<Purpose>>(new Set())
  const [incomplete, setIncomplete] = useState(false)

  const submit = () => {
    const open = asked.some(({ required, purpose }) => required && !granted.has(purpose))
    setIncomplete(open)
    if (open) return
    // Optional texts without a yes are simply not agreed to, which needs no record.
    const agreed = asked.filter(({ purpose }) => granted.has(purpose))
    decide.mutate(agreed.map((consent) => ({ consent, granted: true })))
  }
  const error = incomplete ? 'consents.incomplete' : decide.error && messageOf(decide.error)
  return (
    <>
      <header className="flex h-16 items-center justify-end gap-1 px-4 sm:px-6">
        <LanguageMenu />
        <ThemeMenu />
        <AccountMenu consents={false} />
      </header>
      <main className="mx-auto w-full max-w-xl px-4 pb-10">
        <PageHeading title={t('consents.askTitle')} text={t('consents.askText')} />
        <Card>
          <CardContent>
            <form
              noValidate
              className="grid gap-5"
              onSubmit={(event) => {
                event.preventDefault()
                submit()
              }}
            >
              {asked.map((consent) => (
                <ConsentText
                  key={consent.purpose}
                  consent={consent}
                  checked={granted.has(consent.purpose)}
                  onChange={(checked) => {
                    const next = new Set(granted)
                    if (checked) next.add(consent.purpose)
                    else next.delete(consent.purpose)
                    setGranted(next)
                  }}
                />
              ))}
              <p aria-live="polite" className="text-destructive min-h-5 text-sm">
                {error && t(error)}
              </p>
              <Button type="submit" className="justify-self-start" disabled={decide.isPending}>
                {t('consents.continue')}
              </Button>
            </form>
          </CardContent>
        </Card>
        <p className="text-muted-foreground mt-4 text-sm">
          {t('consents.leave')}{' '}
          <Link to="/your-data" className="text-foreground underline underline-offset-4">
            {t('account.yourData')}
          </Link>
        </p>
      </main>
    </>
  )
}
