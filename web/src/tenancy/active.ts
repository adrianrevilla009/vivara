import { useMutation } from '@tanstack/react-query'
import { useAuth } from 'react-oidc-context'
import { useNavigate } from 'react-router'
import { accepted } from '@/api/client'
import { useApis } from '@/api/context'

import { somethingWaits, useSend } from '@/offline/use-offline'

/** What the token says about the active tenant. For display only: the services decide. */
export function useActive() {
  const profile = useAuth().user?.profile
  const permissions = Array.isArray(profile?.perms) ? profile.perms : []
  return {
    person: profile?.sub,
    tenantId: typeof profile?.tid === 'string' ? profile.tid : undefined,
    may: (permission: string) => permissions.includes(permission),
  }
}

/** Switches and renews the token, which then names the new tenant. */
export function useSwitchTenant() {
  const { tenant } = useApis()
  const auth = useAuth()
  const sendWaiting = useSend()
  const navigate = useNavigate()
  return useMutation({
    mutationFn: async (tenantId: string) => {
      await sendWaiting().catch(() => undefined)
      if (auth.user?.profile.tid && somethingWaits()) {
        // The other tenant would find nothing of it. The diary says so and offers a way out.
        await navigate('/diary')
        throw new Error('Changes of the diary still wait')
      }
      accepted(await tenant.PUT('/v1/me/active-tenant', { body: { tenantId } }))
      // It reports a failure in its state and returns nothing.
      const renewed = await auth.signinSilent()
      if (renewed?.profile.tid !== tenantId) throw new Error('The token was not renewed')
    },
  })
}
