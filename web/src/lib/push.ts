import { readPreference, savePreference } from './preferences'
import { WORKER } from './worker'

export const pushSupported = () =>
  'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window

/** What this browser is subscribed with, or null. */
export async function currentSubscription(): Promise<PushSubscription | null> {
  if (!pushSupported()) return null
  const registration = await navigator.serviceWorker.getRegistration()
  return (await registration?.pushManager.getSubscription()) ?? null
}

export const isOwner = (person: string | undefined) => readPreference('push-owner') === person

/**
 * The subscription, if this person made it. One that somebody else left behind, whose session ended
 * without a sign-out, ends here: no service can take it out of the other person's tenants.
 */
export async function ownSubscription(person: string): Promise<PushSubscription | null> {
  const subscription = await currentSubscription()
  if (!subscription || isOwner(person)) return subscription
  await subscription.unsubscribe()
  return null
}

/** Asks the person; null when they say no. Call it from a click, or browsers refuse to ask. */
export async function subscribeBrowser(
  publicKey: string,
  person: string,
): Promise<PushSubscription | null> {
  if ((await Notification.requestPermission()) !== 'granted') return null
  await navigator.serviceWorker.register(WORKER)
  const { pushManager } = await navigator.serviceWorker.ready
  // A subscription with another key, from before the key changed, would be refused.
  await (await pushManager.getSubscription())?.unsubscribe()
  savePreference('push-owner', person)
  return pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: publicKey })
}
