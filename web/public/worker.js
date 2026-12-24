// Shows the messages that the notification service sends while the app is closed. When somebody keeps the
// diary on this device, it also keeps the files of the app, so that it opens without a connection. It never
// touches the answers of the services.
const FILES = 'vivara-files'
/** Written by the build: what the diary needs. */
const LIST = '/files.json'
const PATIENCE = 4000

/** Loads what is new and drops what no list names any more. */
async function keep() {
  const list = await fetch(LIST, { cache: 'no-store' })
  if (!list.ok) return
  const files = await list.json()
  const cache = await caches.open(FILES)
  const known = (await cache.keys()).map(({ url }) => new URL(url).pathname)
  const missing = files.filter((path) => !path.startsWith('/assets/') || !known.includes(path))
  await cache.addAll(missing.map((path) => new Request(path, { cache: 'no-cache' })))
  await Promise.all(known.filter((path) => !files.includes(path)).map((path) => cache.delete(path)))
}

/** The page from the network, or the kept one when there is no answer in time. */
async function freshOrKept(request, path) {
  const kept = await caches.match(path, { cacheName: FILES })
  if (!kept) return fetch(request)
  const tooLate = new Promise((_, reject) => setTimeout(reject, PATIENCE, new Error('No answer')))
  return Promise.race([fetch(request), tooLate]).catch(() => kept)
}

self.addEventListener('message', (event) => {
  if (event.data === 'keep') event.waitUntil(keep())
  if (event.data === 'forget') event.waitUntil(caches.delete(FILES))
})

self.addEventListener('fetch', (event) => {
  const { request } = event
  const { origin, pathname } = new URL(request.url)
  if (request.method !== 'GET' || origin !== self.location.origin) return
  if (request.mode === 'navigate') {
    // The end of a hidden login and the console of the operators need the network anyway.
    if (pathname === '/silent.html' || pathname.startsWith('/root')) return
    event.respondWith(freshOrKept(request, '/'))
  } else if (pathname.startsWith('/assets/')) {
    event.respondWith(
      caches.match(pathname, { cacheName: FILES }).then((kept) => kept ?? fetch(request)),
    )
  } else if (['/config.json', '/favicon.svg', '/manifest.json'].includes(pathname)) {
    event.respondWith(freshOrKept(request, pathname))
  }
})

self.addEventListener('push', (event) => {
  const { title, body, tag, url } = event.data.json()
  event.waitUntil(
    self.registration.showNotification(title, {
      body,
      tag,
      icon: '/favicon.svg',
      data: { url },
    }),
  )
})

self.addEventListener('notificationclick', (event) => {
  event.notification.close()
  const url = new URL(event.notification.data.url, self.location.origin)
  // Only pages of this app, whatever the message says.
  if (url.origin !== self.location.origin) return
  event.waitUntil(self.clients.openWindow(url.href))
})
