import { useTranslation } from 'react-i18next'
import { Button } from '@/components/ui/button'

/** Shown when a page throws while it renders. */
export function CrashPage() {
  const { t } = useTranslation()
  return (
    <main role="alert" className="grid min-h-svh place-content-center gap-4 p-6 text-center">
      <h1 className="text-2xl font-semibold tracking-tight">{t('crash.title')}</h1>
      <p className="text-muted-foreground">{t('crash.text')}</p>
      <Button
        className="justify-self-center"
        onClick={() => {
          window.location.reload()
        }}
      >
        {t('crash.reload')}
      </Button>
    </main>
  )
}
