import { expect, test } from 'vitest'
import { json, stubApi } from '@/test/fakes'
import { loadConfig } from './config'

test('settings are read from the server and checked', async () => {
  const root = { issuer: 'https://id.example/realms/root', clientId: 'root-web' }
  const config = { issuer: 'https://id.example/realms/x', clientId: 'web', root }
  stubApi(() => json(config))
  await expect(loadConfig()).resolves.toEqual(config)
  stubApi(() => json({ ...config, issuer: 'nowhere' }))
  await expect(loadConfig()).rejects.toThrow()
  stubApi(() => json({}, 404))
  await expect(loadConfig()).rejects.toThrow('404')
})
