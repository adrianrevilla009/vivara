import { useEffect, useRef, useState, type ReactNode } from 'react'
import { useAuth } from 'react-oidc-context'
import { FullPageSpinner } from '@/components/full-page-spinner'
import { hasNoConnection, useKept } from '@/offline/device'

/** Keycloak answered, and the answer was no. Everything else is a connection that is lost. */
const isRefused = (error: Error | undefined) => error?.name === 'ErrorResponse'

/**
 * Shows its children to signed-in people only, after trying to resume their Keycloak session. Without a
 * connection nobody can sign in; whoever keeps the diary on this device gets `offline` then.
 */
export function RequireLogin({
  signIn,
  offline,
  children,
}: {
  signIn: ReactNode
  offline?: ReactNode
  children: ReactNode
}) {
  const auth = useAuth()
  const kept = useKept()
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
  const isAway = hasNoConnection() || (auth.error && !isRefused(auth.error))
  return offline && kept && isAway ? offline : signIn
}
