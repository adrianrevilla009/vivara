import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type { UserManager } from 'oidc-client-ts'
import { useEffect, useState } from 'react'
import { AuthProvider } from 'react-oidc-context'
import { createBrowserRouter, RouterProvider } from 'react-router'
import { ApiError, createReferenceApi } from '@/api/client'
import { ReferenceApiContext } from '@/api/context'
import { RequireLogin } from '@/auth/require-login'
import { returnPath } from '@/auth/session'
import { AppLayout } from '@/components/layout/app-layout'
import { CrashPage } from '@/pages/crash'
import { HomePage } from '@/pages/home'
import { ItemsPage } from '@/pages/items'
import { NotFoundPage } from '@/pages/not-found'

const createRouter = () =>
  createBrowserRouter([
    {
      element: <AppLayout />,
      errorElement: <CrashPage />,
      children: [
        { index: true, element: <HomePage /> },
        { path: 'items', element: <ItemsPage /> },
        { path: '*', element: <NotFoundPage /> },
      ],
    },
  ])

export function App({ userManager }: { userManager: UserManager }) {
  const [router] = useState(createRouter)
  const [api] = useState(() => createReferenceApi(userManager))
  const [queries] = useState(
    () =>
      new QueryClient({
        defaultOptions: {
          // A refusal stays a refusal; only lost connections are worth another try.
          queries: { retry: (count, error) => count < 2 && !(error instanceof ApiError) },
        },
      }),
  )
  // However a session ends, its data goes with it.
  useEffect(
    () =>
      userManager.events.addUserUnloaded(() => {
        queries.clear()
      }),
    [userManager, queries],
  )
  return (
    <AuthProvider
      userManager={userManager}
      onSigninCallback={(user) => void router.navigate(returnPath(user?.state), { replace: true })}
    >
      <RequireLogin>
        <ReferenceApiContext value={api}>
          <QueryClientProvider client={queries}>
            <RouterProvider router={router} />
          </QueryClientProvider>
        </ReferenceApiContext>
      </RequireLogin>
    </AuthProvider>
  )
}
