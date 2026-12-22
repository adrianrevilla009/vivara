/* eslint-disable no-restricted-globals -- the one place that uses storage, for display choices only */

type Preference = 'language' | 'theme'

const key = (name: Preference) => `vivara.${name}`

export function readPreference(name: Preference): string | null {
  try {
    return localStorage.getItem(key(name))
  } catch {
    return null // storage is blocked: the defaults apply
  }
}

export function savePreference(name: Preference, value: string) {
  try {
    localStorage.setItem(key(name), value)
  } catch {
    // Storage is blocked: the choice lasts until the page closes.
  }
}
