import { IconLoader2 } from '@tabler/icons-react'
import { useTranslation } from 'react-i18next'

export function FullPageSpinner() {
  const { t } = useTranslation()
  return (
    <main className="grid min-h-svh place-items-center">
      <p role="status" className="text-muted-foreground flex items-center gap-2 text-sm">
        <IconLoader2 aria-hidden className="size-5 motion-safe:animate-spin" />
        {t('common.loading')}
      </p>
    </main>
  )
}
