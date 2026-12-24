import { useTranslation } from 'react-i18next'
import type { BestSet, Exercise, Scoring, WorkSet } from '@/api/client'
import { useExercises } from '@/api/training'
import { useAmounts } from '@/lib/amounts'
import { formatTime } from '@/lib/clock'

const REPS_OF_A_ROUND = 1000

export const roundsOf = (value: number) => ({
  rounds: Math.floor(value / REPS_OF_A_ROUND),
  reps: value % REPS_OF_A_ROUND,
})
export const roundsValue = (rounds: number, reps: number) => rounds * REPS_OF_A_ROUND + reps

/** Says weights, sets, records and scores in the words of the person. */
export function useTrainingWords() {
  const { t, i18n } = useTranslation()
  const { plain } = useAmounts()
  const weight = (grams: number) => `${plain(grams / 1000, 2)} kg`
  const distance = (metres: number) =>
    metres >= 1000 ? `${plain(metres / 1000, 2)} km` : `${plain(metres, 0)} m`
  const reps = (count: number) => t('training.reps', { count, shown: plain(count, 0) })
  return {
    weight,
    distance,
    nameOf: ({ name, names }: Pick<Exercise, 'name' | 'names'>) =>
      name ?? names?.[i18n.language.startsWith('es') ? 'es' : 'en'] ?? '',
    /** For example 5 × 100 kg, or 500 m in 1:45. */
    set: (set: Omit<WorkSet, 'exerciseId'>) => {
      const amounts = [
        set.reps && set.grams ? `${set.reps} × ${weight(set.grams)}` : set.reps && reps(set.reps),
        set.metres && distance(set.metres),
        set.seconds && formatTime(set.seconds),
        !set.reps && set.grams && weight(set.grams),
        set.rpe && t('training.rpeOf', { rpe: set.rpe }),
      ]
      return amounts.filter(Boolean).join(' · ')
    },
    record: ({ kind, size, value }: Pick<BestSet, 'kind' | 'size' | 'value'>) => {
      if (kind === 'WEIGHT') return `${size} × ${weight(value)}`
      if (kind === 'REPS') return reps(value)
      if (kind === 'TIME') return formatTime(value)
      return `${distance(size)} · ${formatTime(value)}`
    },
    score: (scoring: Scoring, value: number, finished: boolean) => {
      if (!finished) return t('training.outOfTime', { reps: reps(value) })
      if (scoring === 'TIME') return formatTime(value)
      if (scoring === 'LOAD') return weight(value)
      if (scoring === 'REPS') return reps(value)
      const { rounds, reps: rest } = roundsOf(value)
      const full = t('training.rounds', { count: rounds })
      return rest > 0 ? `${full} + ${reps(rest)}` : full
    },
  }
}

/** The exercises by their id, retired ones too, because old workouts name them. */
export function useExerciseNames() {
  const exercises = useExercises()
  const { nameOf } = useTrainingWords()
  const known = new Map(exercises.data?.map((exercise) => [exercise.id, exercise]))
  return {
    exercises,
    known,
    named: (id: string) => {
      const exercise = known.get(id)
      return exercise ? nameOf(exercise) : '…'
    },
  }
}
