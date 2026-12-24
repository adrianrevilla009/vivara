import { useSyncExternalStore } from 'react'

const listen = (tell: () => void) => {
  document.addEventListener('visibilitychange', tell)
  return () => {
    document.removeEventListener('visibilitychange', tell)
  }
}

/** Whether the person can see the page: a tab in the background is not read. */
export const useVisible = () =>
  useSyncExternalStore(listen, () => document.visibilityState === 'visible')
