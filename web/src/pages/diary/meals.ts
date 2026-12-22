import type { Meal } from '@/api/client'

export const MEALS = ['BREAKFAST', 'LUNCH', 'DINNER', 'SNACK'] as const satisfies readonly Meal[]

export const isMeal = (text: string | null): text is Meal => MEALS.some((meal) => meal === text)
