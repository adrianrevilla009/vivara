import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type { UserManager } from 'oidc-client-ts'
import { useEffect, useState, type ReactNode } from 'react'
import { AuthProvider } from 'react-oidc-context'
import { RouterProvider, type createBrowserRouter } from 'react-router'
import { createApis, retryLost } from '@/api/client'
import { ApisContext } from '@/api/context'
import { ME } from '@/api/identity'
import { RequireLogin } from '@/auth/require-login'
import { returnPath } from '@/auth/session'

type Router = ReturnType<typeof createBrowserRouter>

/** What the app and the operator console share: a login, the APIs and pages. */
export function SignedInApp({
  userManager,
  router,
  home,
  signIn,
  offline,
}: {
  userManager: UserManager
  router: Router
  home: string
  signIn: ReactNode
  /** What there is without a connection. */
  offline?: ReactNode
}) {
  const [apis] = useState(() => createApis(userManager))
  const [queries] = useState(
    () =>
      new QueryClient({
        // Requests are made without a connection too: the diary may be on the device.
        defaultOptions: {
          queries: { retry: retryLost, networkMode: 'always', refetchOnReconnect: true },
          mutations: { networkMode: 'always' },
        },
      }),
  )
  // However a session ends, its data goes with it. The same holds for a tenant, which can also
  // change in another tab: then the next renewal of the token brings the news. Consents are the
  // person's own.
  useEffect(() => {
    let tenant: unknown
    const loaded = userManager.events.addUserLoaded(({ profile }) => {
      if (tenant !== undefined && tenant !== profile.tid) {
        void queries.resetQueries({ predicate: ({ queryKey }) => queryKey[0] !== ME[0] })
      }
      tenant = profile.tid ?? null
    })
    const unloaded = userManager.events.addUserUnloaded(() => {
      queries.clear()
    })
    return () => {
      loaded()
      unloaded()
    }
  }, [userManager, queries])
  return (
    <AuthProvider
      userManager={userManager}
      onSigninCallback={(user) =>
        void router.navigate(returnPath(user?.state, home), { replace: true })
      }
    >
      <ApisContext value={apis}>
        <QueryClientProvider client={queries}>
          <RequireLogin signIn={signIn} offline={offline}>
            <RouterProvider router={router} />
          </RequireLogin>
        </QueryClientProvider>
      </ApisContext>
    </AuthProvider>
  )
}
