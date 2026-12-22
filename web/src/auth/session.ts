import { InMemoryWebStorage, UserManager, WebStorageStateStore } from 'oidc-client-ts'
import type { Config } from '@/config/config'

/**
 * Login with the authorization code flow and PKCE. Tokens stay in memory: a
 * script that reads the browser's storage finds none, and a reload asks
 * Keycloak again through a hidden frame.
 */
export function createUserManager({ issuer, clientId }: Config): UserManager {
  const origin = window.location.origin
  return new UserManager({
    authority: issuer,
    client_id: clientId,
    redirect_uri: `${origin}/`,
    silent_redirect_uri: `${origin}/silent.html`,
    post_logout_redirect_uri: `${origin}/`,
    scope: 'openid profile email',
    automaticSilentRenew: true,
    userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
    // Only the one-time state and PKCE verifier, which must survive the redirect to the login page.
    // eslint-disable-next-line no-restricted-globals
    stateStore: new WebStorageStateStore({ store: sessionStorage }),
  })
}

/** The page to show after login. Only paths of this app: the value has been outside. */
export function returnPath(state: unknown): string {
  if (typeof state !== 'string' || !/^\/(?![/\\])/.test(state)) return '/'
  // The address of a failed login answer would only fail again.
  const query = new URL(state, window.location.origin).searchParams
  return query.has('state') && (query.has('code') || query.has('error')) ? '/' : state
}
