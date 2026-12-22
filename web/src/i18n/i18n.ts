import i18next from 'i18next'
import { initReactI18next } from 'react-i18next'
import { readPreference, savePreference } from '@/lib/preferences'
import en from './en.json'
import es from './es.json'

export const languages = ['en', 'es'] as const
export type Language = (typeof languages)[number]

export function initialLanguage(): Language {
  const wanted = [readPreference('language'), ...navigator.languages]
  for (const tag of wanted) {
    const match = languages.find((language) => tag?.toLowerCase().split('-')[0] === language)
    if (match) return match
  }
  return 'en'
}

/** The browser's regional form of the language, so British English gets British dates. */
export function regionOf(language: string): string {
  return navigator.languages.find((tag) => tag.split('-')[0] === language) ?? language
}

export async function startI18n(language: Language = initialLanguage()) {
  i18next.on('languageChanged', (tag) => {
    document.documentElement.lang = tag
  })
  await i18next.use(initReactI18next).init({
    resources: { en: { translation: en }, es: { translation: es } },
    lng: language,
    fallbackLng: 'en',
    interpolation: { escapeValue: false }, // React escapes
  })
}

export async function changeLanguage(language: Language) {
  savePreference('language', language)
  await i18next.changeLanguage(language)
}
