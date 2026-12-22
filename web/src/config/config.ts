import { z } from 'zod'

const realm = z.object({
  /** Address of the Keycloak realm. */
  issuer: z.url(),
  clientId: z.string().min(1),
})

/** Operators sign in to a realm of their own. */
const schema = realm.extend({ root: realm })

export type Realm = z.infer<typeof realm>
export type Config = z.infer<typeof schema>

/** Settings come from the server at start, so one image serves every environment. */
export async function loadConfig(): Promise<Config> {
  const response = await fetch('/config.json', { cache: 'no-store' })
  if (!response.ok) throw new Error(`config.json answered ${response.status}`)
  return schema.parse(await response.json())
}
