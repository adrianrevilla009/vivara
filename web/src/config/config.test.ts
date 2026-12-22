import { expect, test } from 'vitest'
import { json, stubApi } from '@/test/fakes'
import { loadConfig } from './config'

test('settings are read from the server and checked', async () => {
  stubApi(() => json({ issuer: 'https://id.example/realms/x', clientId: 'web' }))
  await expect(loadConfig()).resolves.toEqual({
    issuer: 'https://id.example/realms/x',
    clientId: 'web',
  })
  stubApi(() => json({ issuer: 'nowhere', clientId: 'web' }))
  await expect(loadConfig()).rejects.toThrow()
  stubApi(() => json({}, 404))
  await expect(loadConfig()).rejects.toThrow('404')
})
