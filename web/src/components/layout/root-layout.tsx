import { useTranslation } from 'react-i18next'
import { Outlet } from 'react-router'
import { AccountMenu } from './account-menu'
import { LanguageMenu, ThemeMenu } from './preference-menus'

export function RootLayout() {
  const { t } = useTranslation()
  return (
    <div className="min-h-svh">
      <header className="flex h-16 items-center gap-1 border-b px-4 sm:px-6">
        <span className="font-semibold">{t('root.brand')}</span>
        <div className="ml-auto flex items-center gap-1">
          <LanguageMenu />
          <ThemeMenu />
          <AccountMenu consents={false} />
        </div>
      </header>
      <main className="mx-auto w-full max-w-5xl px-4 pt-6 pb-10 sm:px-6">
        <Outlet />
      </main>
    </div>
  )
}
