import i18next from 'i18next'
import { expect, test, vi } from 'vitest'
import en from './en.json'
import es from './es.json'
import { changeLanguage, initialLanguage, regionOf } from './i18n'

const keys = (value: object, prefix = ''): string[] =>
  Object.entries(value).flatMap(([key, child]) =>
    typeof child === 'object' && child !== null
      ? keys(child as object, `${prefix}${key}.`)
      : `${prefix}${key}`,
  )

test('both languages have the same texts', () => {
  expect(keys(es)).toEqual(keys(en))
})

test('the first supported language of the browser is used, a choice wins', async () => {
  vi.stubGlobal('navigator', { languages: ['fr-FR', 'es-ES', 'en'] })
  expect(initialLanguage()).toBe('es')
  expect(regionOf('es')).toBe('es-ES')
  expect(regionOf('it')).toBe('it')
  await changeLanguage('en')
  expect(initialLanguage()).toBe('en')
  expect(i18next.t('nav.items')).toBe('Items')
  expect(document.documentElement.lang).toBe('en')
})
