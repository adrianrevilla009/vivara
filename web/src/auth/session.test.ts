import { User } from 'oidc-client-ts'
import { expect, test } from 'vitest'
import { createUserManager, returnPath } from './session'

test.each([
  ['/items?x=1', '/items?x=1'],
  ['/join#secret', '/join#secret'],
  ['//evil.example', '/'],
  ['/\\evil.example', '/'],
  ['https://evil.example', '/'],
  ['/?code=used&state=old', '/'],
  ['/?error=login_required&state=old', '/'],
  [undefined, '/'],
])('after login %s leads to %s', (state, path) => {
  expect(returnPath(state)).toBe(path)
})

test('tokens never reach the storage of the browser', async () => {
  const manager = createUserManager({ issuer: 'https://id.example', clientId: 'web' })
  await manager.storeUser(
    new User({ access_token: 'secret', token_type: 'Bearer', profile: {} as User['profile'] }),
  )
  expect((await manager.getUser())?.access_token).toBe('secret')
  const stored = [window.localStorage, window.sessionStorage].flatMap((store) =>
    Array.from({ length: store.length }, (_, i) => store.getItem(store.key(i) ?? '')),
  )
  expect(stored.join()).not.toContain('secret')
})
