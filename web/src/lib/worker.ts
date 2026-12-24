/** Shows messages, and opens the app without a connection when somebody keeps the diary here. */
export const WORKER = '/worker.js'

/** The worker keeps the pages of the app from now on, or the newest ones if it did already. */
export async function keepPages() {
  await navigator.serviceWorker.register(WORKER)
  const { active } = await navigator.serviceWorker.ready
  active?.postMessage('keep')
}

export async function forgetPages() {
  if (!('serviceWorker' in navigator)) return
  const registration = await navigator.serviceWorker.getRegistration()
  registration?.active?.postMessage('forget')
}
