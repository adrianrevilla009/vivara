import { IconMenu2 } from '@tabler/icons-react'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Outlet } from 'react-router'
import { Button } from '@/components/ui/button'
import { Sheet, SheetContent, SheetTrigger } from '@/components/ui/sheet'
import { AccountMenu } from './account-menu'
import { Brand } from './brand'
import { MainNav } from './main-nav'
import { LanguageMenu, ThemeMenu } from './preference-menus'
import { TenantMenu } from './tenant-menu'

/** Sidebar and header around every page; on a phone the sidebar becomes a menu. */
export function AppLayout() {
  const { t } = useTranslation()
  const [menuOpen, setMenuOpen] = useState(false)
  return (
    <div className="min-h-svh lg:grid lg:grid-cols-[16rem_1fr]">
      <a
        href="#content"
        className="bg-primary text-primary-foreground sr-only z-50 rounded-full px-4 py-2 focus:not-sr-only focus:fixed focus:top-3 focus:left-3"
      >
        {t('nav.skip')}
      </a>
      <aside className="sticky top-0 hidden h-svh flex-col gap-6 border-r p-4 lg:flex">
        <div className="px-2 pt-1">
          <Brand />
        </div>
        <MainNav />
      </aside>
      <div className="flex min-w-0 flex-col">
        <header className="sticky top-0 z-40 flex h-16 items-center gap-1 px-4 backdrop-blur-md sm:px-6">
          <Sheet open={menuOpen} onOpenChange={setMenuOpen}>
            <SheetTrigger asChild>
              <Button
                variant="ghost"
                size="icon"
                className="-ml-2 lg:hidden"
                aria-label={t('nav.open')}
              >
                <IconMenu2 aria-hidden className="size-5" />
              </Button>
            </SheetTrigger>
            <SheetContent title={t('nav.menu')} closeLabel={t('nav.close')}>
              <Brand />
              <MainNav
                onNavigate={() => {
                  setMenuOpen(false)
                }}
              />
            </SheetContent>
          </Sheet>
          <div className="hidden sm:block lg:hidden">
            <Brand />
          </div>
          <TenantMenu />
          <div className="ml-auto flex items-center gap-1">
            <LanguageMenu />
            <ThemeMenu />
            <AccountMenu />
          </div>
        </header>
        <main
          id="content"
          tabIndex={-1}
          className="mx-auto w-full max-w-5xl flex-1 px-4 pt-4 pb-10 outline-none sm:px-6"
        >
          <Outlet />
        </main>
      </div>
    </div>
  )
}
