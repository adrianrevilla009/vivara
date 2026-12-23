import { useMutation } from '@tanstack/react-query'
import { useAuth } from 'react-oidc-context'
import { accepted } from '@/api/client'
import { useApis } from '@/api/context'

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
  return useMutation({
    mutationFn: async (tenantId: string) => {
      accepted(await tenant.PUT('/v1/me/active-tenant', { body: { tenantId } }))
      // It reports a failure in its state and returns nothing.
      const renewed = await auth.signinSilent()
      if (renewed?.profile.tid !== tenantId) throw new Error('The token was not renewed')
    },
  })
}
