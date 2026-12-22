import { useEffect, useRef, useState, type ReactNode } from 'react'
import { useAuth } from 'react-oidc-context'
import { SignInPage } from '@/pages/sign-in'
import { FullPageSpinner } from '@/components/full-page-spinner'

/** Shows its children to signed-in people only, after trying to resume their Keycloak session. */
export function RequireLogin({ children }: { children: ReactNode }) {
  const auth = useAuth()
  const started = useRef(false)
  const [tried, setTried] = useState(false)
  const settled = !auth.isLoading && !auth.activeNavigator
  const resume = settled && !auth.isAuthenticated && !auth.error && !tried

  useEffect(() => {
    if (!resume || started.current) return
    started.current = true
    void auth.signinSilent().finally(() => {
      setTried(true)
    })
  }, [resume, auth])

  if (auth.isAuthenticated) return children
  if (!settled || resume) return <FullPageSpinner />
  return <SignInPage />
}
