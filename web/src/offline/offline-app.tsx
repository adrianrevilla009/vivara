import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useAuth } from 'react-oidc-context'
import { createBrowserRouter, Navigate, Outlet, RouterProvider } from 'react-router'
import { Brand } from '@/components/layout/brand'
import { LanguageMenu, ThemeMenu } from '@/components/layout/preference-menus'
import { Button } from '@/components/ui/button'
import { AddEntryPage } from '@/pages/diary/add-entry'
import { DiaryPage } from '@/pages/diary/diary'

const createRouter = () =>
  createBrowserRouter([
    {
      element: <Layout />,
      children: [
        { path: 'diary', element: <DiaryPage /> },
        { path: 'diary/:date', element: <DiaryPage /> },
        { path: 'diary/:date/add', element: <AddEntryPage /> },
        { path: '*', element: <Navigate to="/diary" replace /> },
      ],
    },
  ])

/** The diary for somebody who cannot sign in, because there is no connection. */
export function OfflineApp({ onLeave }: { onLeave: (path: string) => void }) {
  const [router] = useState(createRouter)
  // The other pages go on where this one ends.
  useEffect(
    () => () => {
      onLeave(router.state.location.pathname)
    },
    [router, onLeave],
  )
  return <RouterProvider router={router} />
}

function Layout() {
  const { t } = useTranslation()
  const auth = useAuth()
  const connect = () => void auth.signinSilent()

  // Not while somebody fills in a form, which would go.
  useEffect(() => {
    const back = () => {
      if (!window.location.pathname.endsWith('/add')) void auth.signinSilent()
    }
    window.addEventListener('online', back)
    return () => {
      window.removeEventListener('online', back)
    }
  }, [auth])
  return (
    <div className="min-h-svh">
      <header className="flex h-16 items-center gap-1 px-4 sm:px-6">
        <Brand />
        <div className="ml-auto flex items-center gap-1">
          <LanguageMenu />
          <ThemeMenu />
          <Button variant="outline" disabled={auth.isLoading} onClick={connect}>
            {t('offline.connect')}
          </Button>
        </div>
      </header>
      <main className="mx-auto w-full max-w-5xl px-4 pt-4 pb-10 sm:px-6">
        <Outlet />
      </main>
    </div>
  )
}
