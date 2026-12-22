import { useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { useAuth } from 'react-oidc-context'
import { Brand } from '@/components/layout/brand'
import { LanguageMenu, ThemeMenu } from '@/components/layout/preference-menus'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'

export function SignInPage({ title, text }: { title?: string; text?: string }) {
  const { t, i18n } = useTranslation()
  const auth = useAuth()
  // Finding no session to resume is the normal case, not a failure.
  const failed = auth.error && auth.error.source !== 'signinSilent'

  useEffect(() => {
    document.title = `${t('signIn.action')} · Vivara`
  }, [t])

  const signIn = () =>
    auth.signinRedirect({
      // With the hash: an invitation's secret is in it. The state stays in this browser.
      state: `${window.location.pathname}${window.location.search}${window.location.hash}`,
      ui_locales: i18n.language,
    })

  return (
    <div className="flex min-h-svh flex-col">
      <header className="flex h-16 items-center justify-end gap-1 px-4 sm:px-6">
        <LanguageMenu />
        <ThemeMenu />
      </header>
      <main className="grid flex-1 place-items-center px-4 pb-24">
        <Card className="w-full max-w-md">
          <CardContent className="grid gap-6 p-8 sm:p-10">
            <Brand />
            <div className="grid gap-2">
              <h1 className="text-3xl font-bold tracking-tight">{title ?? t('signIn.title')}</h1>
              <p className="text-muted-foreground">{text ?? t('signIn.text')}</p>
            </div>
            {failed && (
              <p role="alert" className="text-destructive text-sm">
                {t('signIn.failed')}
              </p>
            )}
            <Button size="lg" className="w-full" onClick={() => void signIn()}>
              {t('signIn.action')}
            </Button>
          </CardContent>
        </Card>
      </main>
    </div>
  )
}
