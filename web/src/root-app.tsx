import type { UserManager } from 'oidc-client-ts'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { createBrowserRouter } from 'react-router'
import { ROOT } from '@/auth/session'
import { RootLayout } from '@/components/layout/root-layout'
import { CrashPage } from '@/pages/crash'
import { NotFoundPage } from '@/pages/not-found'
import { TenantsPage } from '@/pages/root/tenants'
import { SignInPage } from '@/pages/sign-in'
import { SignedInApp } from '@/signed-in-app'

const createRootRouter = () =>
  createBrowserRouter([
    {
      path: ROOT,
      element: <RootLayout />,
      errorElement: <CrashPage />,
      children: [
        { index: true, element: <TenantsPage /> },
        { path: '*', element: <NotFoundPage /> },
      ],
    },
  ])

/** The operator console: another realm, so another login and nothing shared with the app. */
export function RootApp({ userManager }: { userManager: UserManager }) {
  const { t } = useTranslation()
  const [router] = useState(createRootRouter)
  const signIn = <SignInPage title={t('root.signIn')} text={t('root.signInText')} />
  return <SignedInApp userManager={userManager} router={router} home={ROOT} signIn={signIn} />
}
