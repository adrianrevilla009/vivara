import { InMemoryWebStorage, UserManager, WebStorageStateStore } from 'oidc-client-ts'
import type { Realm } from '@/config/config'

/** Everything below it belongs to the operator console. */
export const ROOT = '/root/'

/**
 * Login with the authorization code flow and PKCE. Tokens stay in memory: a
 * script that reads the browser's storage finds none, and a reload asks
 * Keycloak again through a hidden frame.
 */
export function createUserManager({ issuer, clientId }: Realm, home = '/'): UserManager {
  const origin = window.location.origin
  return new UserManager({
    authority: issuer,
    client_id: clientId,
    redirect_uri: `${origin}${home}`,
    silent_redirect_uri: `${origin}/silent.html`,
    post_logout_redirect_uri: `${origin}${home}`,
    scope: 'openid profile email',
    automaticSilentRenew: true,
    userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
    // Only the one-time state and PKCE verifier. They must survive the redirect to the login page,
    // and reach the tab that the link in a "verify your email" message opens.
    // eslint-disable-next-line no-restricted-globals
    stateStore: new WebStorageStateStore({ store: localStorage }),
  })
}

/** The page to show after login. Only paths of this app: the value has been outside. */
export function returnPath(state: unknown, home = '/'): string {
  if (typeof state !== 'string' || !/^\/(?![/\\])/.test(state)) return home
  // The address of a failed login answer would only fail again.
  const query = new URL(state, window.location.origin).searchParams
  return query.has('state') && (query.has('code') || query.has('error')) ? home : state
}
