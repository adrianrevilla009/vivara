import { useDeferredValue, useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Exercise } from '@/api/client'
import { useAddExercise, useExercises, useRetireExercise } from '@/api/training'
import { FormCard } from '@/components/booking/form-card'
import { ConfirmButton } from '@/components/confirm-button'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Choice, Field } from '@/components/nutrition/field'
import { MUSCLES } from '@/components/training/set-fields'
import { TrainingPage } from '@/components/training/training-page'
import { useTrainingWords } from '@/components/training/words'
import { Card } from '@/components/ui/card'
import { useActive } from '@/tenancy/active'

const MEASURES = ['WEIGHT', 'REPS', 'TIME', 'DISTANCE'] as const
const EQUIPMENT = [
  'NONE',
  'BARBELL',
  'DUMBBELL',
  'KETTLEBELL',
  'MACHINE',
  'CABLE',
  'BAND',
  'ROPE',
  'BOX',
  'BALL',
  'SLED',
  'ROWER',
  'SKI_ERG',
  'BIKE',
  'TREADMILL',
  'BAR',
] as const
const MOST_MUSCLES = 5

/** Without accents and capitals, so that "biceps" finds "Curl de bíceps". */
const bare = (text: string) => text.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase()

export function ExercisesPage() {
  const { t } = useTranslation()
  const { may } = useActive()
  const exercises = useExercises()
  return (
    <TrainingPage title={t('exercises.title')} text={t('exercises.text')}>
      {exercises.isPending && <Loading />}
      {exercises.isError && !exercises.data && (
        <LoadError error={exercises.error} retry={() => void exercises.refetch()} />
      )}
      {exercises.data && <Library exercises={exercises.data} />}
      {may('training:manage') && <AddExercise />}
    </TrainingPage>
  )
}

function Library({ exercises }: { exercises: Exercise[] }) {
  const { t, i18n } = useTranslation()
  const { may } = useActive()
  const { nameOf } = useTrainingWords()
  const [text, setText] = useState('')
  const [muscle, setMuscle] = useState('')
  const wanted = bare(useDeferredValue(text.trim()))
  const found = exercises
    .filter(({ retired, muscles }) => !retired && (!muscle || muscles.some((m) => m === muscle)))
    .map((exercise) => ({ exercise, name: nameOf(exercise) }))
    .filter(({ name }) => bare(name).includes(wanted))
    .sort((a, b) => a.name.localeCompare(b.name, i18n.language))
  return (
    <section aria-label={t('exercises.title')} className="grid gap-4">
      <div className="grid gap-4 sm:grid-cols-2">
        <Field
          type="search"
          label={t('exercises.search')}
          value={text}
          onChange={(event) => {
            setText(event.target.value)
          }}
        />
        <Choice
          label={t('exercises.muscle')}
          value={muscle}
          onChange={(event) => {
            setMuscle(event.target.value)
          }}
        >
          <option value="">{t('exercises.anyMuscle')}</option>
          {MUSCLES.map((one) => (
            <option key={one} value={one}>
              {t(`exercises.muscles.${one}`)}
            </option>
          ))}
        </Choice>
      </div>
      <p role="status" className="text-muted-foreground text-sm">
        {t('exercises.found', { count: found.length })}
      </p>
      {found.length > 0 && (
        <Card>
          <ul className="divide-y">
            {found.map(({ exercise, name }) => (
              <li
                key={exercise.id}
                className="flex flex-wrap items-center gap-x-4 gap-y-2 px-6 py-3"
              >
                <div className="grid">
                  <span className="font-medium">{name}</span>
                  <span className="text-muted-foreground text-sm">
                    {[
                      ...exercise.muscles.map((one) => t(`exercises.muscles.${one}`)),
                      t(`exercises.equipments.${exercise.equipment}`),
                    ].join(' · ')}
                  </span>
                </div>
                {exercise.own && may('training:manage') && <Retire id={exercise.id} name={name} />}
              </li>
            ))}
          </ul>
        </Card>
      )}
    </section>
  )
}

function Retire({ id, name }: { id: string; name: string }) {
  const { t } = useTranslation()
  const retire = useRetireExercise()
  return (
    <div className="ml-auto grid justify-items-end gap-1">
      <ConfirmButton
        label={t('exercises.retire', { name })}
        question={t('exercises.retireQuestion', { name })}
        disabled={retire.isPending}
        onConfirm={() => {
          retire.mutate(id)
        }}
      >
        {t('form.remove')}
      </ConfirmButton>
      <Problem error={retire.error} />
    </div>
  )
}

function AddExercise() {
  const { t } = useTranslation()
  const add = useAddExercise()
  const [name, setName] = useState('')
  const [measure, setMeasure] = useState<Exercise['measure']>('WEIGHT')
  const [equipment, setEquipment] = useState<Exercise['equipment']>('NONE')
  const [muscles, setMuscles] = useState<Exercise['muscles']>([])
  const [checked, setChecked] = useState(false)
  return (
    <FormCard
      title={t('exercises.add')}
      action={t('exercises.addIt')}
      sending={add}
      onSubmit={() => {
        setChecked(true)
        if (!name.trim() || muscles.length === 0) return
        add.mutate(
          { name: name.trim(), measure, muscles, equipment },
          {
            onSuccess: () => {
              setName('')
              setMuscles([])
              setChecked(false)
            },
          },
        )
      }}
    >
      <Field
        label={t('form.name')}
        maxLength={80}
        value={name}
        error={checked && !name.trim() ? t('form.required') : undefined}
        onChange={(event) => {
          setName(event.target.value)
        }}
      />
      <div className="grid gap-4 sm:grid-cols-2">
        <Choice
          label={t('exercises.measure')}
          value={measure}
          onChange={(event) => {
            setMeasure(MEASURES.find((one) => one === event.target.value) ?? 'WEIGHT')
          }}
        >
          {MEASURES.map((one) => (
            <option key={one} value={one}>
              {t(`exercises.measures.${one}`)}
            </option>
          ))}
        </Choice>
        <Choice
          label={t('exercises.equipment')}
          value={equipment}
          onChange={(event) => {
            setEquipment(EQUIPMENT.find((one) => one === event.target.value) ?? 'NONE')
          }}
        >
          {EQUIPMENT.map((one) => (
            <option key={one} value={one}>
              {t(`exercises.equipments.${one}`)}
            </option>
          ))}
        </Choice>
      </div>
      <fieldset>
        <legend className="mb-2 text-sm font-medium">{t('exercises.chooseMuscles')}</legend>
        <div className="flex flex-wrap gap-x-5 gap-y-2">
          {MUSCLES.map((one) => (
            <label key={one} className="flex min-h-8 items-center gap-2 text-sm">
              <input
                type="checkbox"
                className="accent-primary size-4"
                checked={muscles.includes(one)}
                disabled={!muscles.includes(one) && muscles.length >= MOST_MUSCLES}
                onChange={(event) => {
                  setMuscles(
                    event.target.checked ? [...muscles, one] : muscles.filter((m) => m !== one),
                  )
                }}
              />
              {t(`exercises.muscles.${one}`)}
            </label>
          ))}
        </div>
        {checked && muscles.length === 0 && (
          <p role="alert" className="text-destructive mt-2 text-sm">
            {t('exercises.noMuscle')}
          </p>
        )}
      </fieldset>
    </FormCard>
  )
}
