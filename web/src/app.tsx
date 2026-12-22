import type { UserManager } from 'oidc-client-ts'
import { useState } from 'react'
import { createBrowserRouter } from 'react-router'
import { AppLayout } from '@/components/layout/app-layout'
import { ConsentsPage } from '@/pages/consents'
import { CrashPage } from '@/pages/crash'
import { HomePage } from '@/pages/home'
import { ItemsPage } from '@/pages/items'
import { JoinPage } from '@/pages/join'
import { MembersPage } from '@/pages/members'
import { NotFoundPage } from '@/pages/not-found'
import { SignInPage } from '@/pages/sign-in'
import { SignedInApp } from '@/signed-in-app'
import { ConsentGate } from '@/tenancy/consent-gate'
import { TenantGate } from '@/tenancy/tenant-gate'

const createRouter = () =>
  createBrowserRouter([
    {
      element: (
        <ConsentGate>
          <AppLayout />
        </ConsentGate>
      ),
      errorElement: <CrashPage />,
      children: [
        {
          element: <TenantGate />,
          children: [
            { index: true, element: <HomePage /> },
            { path: 'items', element: <ItemsPage /> },
            { path: 'members', element: <MembersPage /> },
          ],
        },
        { path: 'join', element: <JoinPage /> },
        { path: 'consents', element: <ConsentsPage /> },
        { path: '*', element: <NotFoundPage /> },
      ],
    },
  ])

/** For everybody but operators. */
export function App({ userManager }: { userManager: UserManager }) {
  const [router] = useState(createRouter)
  return <SignedInApp userManager={userManager} router={router} home="/" signIn={<SignInPage />} />
}
