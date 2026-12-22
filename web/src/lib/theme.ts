import { useSyncExternalStore } from 'react'
import { readPreference, savePreference } from './preferences'

export const themes = ['light', 'dark', 'system'] as const
export type Theme = (typeof themes)[number]

const systemDark = window.matchMedia('(prefers-color-scheme: dark)')
const listeners = new Set<() => void>()
let current: Theme = themes.find((theme) => theme === readPreference('theme')) ?? 'system'

function apply() {
  const dark = current === 'dark' || (current === 'system' && systemDark.matches)
  document.documentElement.classList.toggle('dark', dark)
}

export function startTheme() {
  apply()
  systemDark.addEventListener('change', apply)
}

export function changeTheme(theme: Theme) {
  current = theme
  savePreference('theme', theme)
  apply()
  listeners.forEach((listener) => {
    listener()
  })
}

export function useTheme(): Theme {
  return useSyncExternalStore(
    (listener) => {
      listeners.add(listener)
      return () => listeners.delete(listener)
    },
    () => current,
  )
}
