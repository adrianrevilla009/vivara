import { ErrorResponse, User, type UserManager } from 'oidc-client-ts'
import { vi } from 'vitest'
import { createUserManager } from '@/auth/session'

export const TENANT = '0193e0a0-0000-7000-8000-000000000001'

const realm = { issuer: 'https://id.example', clientId: 'web' }

/** Somebody signed in; the claims say where they work and what they may do. */
export const user = (claims: Record<string, unknown> = { tid: TENANT }) =>
  new User({
    access_token: 'token-1',
    token_type: 'Bearer',
    expires_at: Date.now() / 1000 + 300,
    profile: {
      iss: 'x',
      aud: 'x',
      exp: 0,
      iat: 0,
      sub: '1',
      name: 'Demo Owner',
      given_name: 'Demo',
      email: 'demo@vivara.example',
      ...claims,
    },
  })

/** Opens an address of the app before it starts. */
export function open(path: string, home = '/'): UserManager {
  window.history.replaceState(null, '', path)
  return createUserManager(realm, home)
}

/** Keycloak has a session; every renewal asks again what the token says now. */
export const resumed = (
  manager: UserManager,
  claims: () => Record<string, unknown> = () => ({ tid: TENANT }),
) =>
  vi.spyOn(manager, 'signinSilent').mockImplementation(async () => {
    const renewed = user(claims())
    await manager.storeUser(renewed)
    await manager.events.load(renewed)
    return renewed
  })

export const noSession = (manager: UserManager) =>
  vi
    .spyOn(manager, 'signinSilent')
    .mockRejectedValue(new ErrorResponse({ error: 'login_required' }))
