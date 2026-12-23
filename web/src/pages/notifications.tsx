import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Preferences } from '@/api/client'
import {
  useBrowser,
  usePreferences,
  useSetPreferences,
  useStartPush,
  useStopPush,
} from '@/api/notification'
import { FormCard } from '@/components/booking/form-card'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Choice, Field } from '@/components/nutrition/field'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'

export function NotificationsPage() {
  const { t } = useTranslation()
  const preferences = usePreferences()
  return (
    <>
      <PageHeading title={t('notifications.title')} text={t('notifications.text')} />
      <div className="grid max-w-2xl gap-6">
        <ThisBrowser />
        {preferences.isPending && <Loading />}
        {preferences.isError && !preferences.data && (
          <LoadError error={preferences.error} retry={() => void preferences.refetch()} />
        )}
        {preferences.data && <PreferencesForm preferences={preferences.data} />}
      </div>
    </>
  )
}

function ThisBrowser() {
  const { t } = useTranslation()
  const browser = useBrowser()
  const start = useStartPush()
  const stop = useStopPush()
  if (!browser.data) return <Loading />
  return (
    <Card>
      <CardContent className="grid justify-items-start gap-3">
        <h2 className="font-semibold">{t('notifications.browser')}</h2>
        <p role="status" className="text-muted-foreground text-sm">
          {t(`notifications.state.${browser.data}`)}
        </p>
        {browser.data === 'off' && (
          <Button
            disabled={start.isPending}
            onClick={() => {
              start.mutate()
            }}
          >
            {t('notifications.start')}
          </Button>
        )}
        {browser.data === 'on' && (
          <Button variant="outline" onClick={() => void stop()}>
            {t('notifications.stop')}
          </Button>
        )}
        <Problem error={start.error} />
      </CardContent>
    </Card>
  )
}

const HOURS = [1, 2, 3, 6, 12, 24, 48, 72]
const NIGHT = { from: '22:00', to: '08:00' }

function PreferencesForm({ preferences }: { preferences: Preferences }) {
  const { t } = useTranslation()
  const set = useSetPreferences()
  const [wanted, setWanted] = useState(preferences)
  const quiet = wanted.quietHours
  const change = (part: Partial<Preferences>) => {
    set.reset()
    setWanted({ ...wanted, ...part })
  }
  const same = quiet !== null && quiet.from === quiet.to
  const complete = quiet === null || (quiet.from !== '' && quiet.to !== '' && !same)
  const hours = [...new Set([...HOURS, preferences.remindHoursBefore])].sort((a, b) => a - b)
  return (
    <FormCard
      title={t('notifications.which')}
      action={t('setup.save')}
      sending={set}
      onSubmit={() => {
        if (complete) set.mutate(wanted)
      }}
    >
      <Check
        label={t('notifications.email')}
        checked={wanted.email}
        onChange={(email) => {
          change({ email })
        }}
      />
      <Check
        label={t('notifications.push')}
        checked={wanted.push}
        onChange={(push) => {
          change({ push })
        }}
      />
      <Choice
        label={t('notifications.remind')}
        className="max-w-60"
        value={wanted.remindHoursBefore}
        onChange={(event) => {
          change({ remindHoursBefore: Number(event.target.value) })
        }}
      >
        {hours.map((count) => (
          <option key={count} value={count}>
            {t('notifications.hours', { count })}
          </option>
        ))}
      </Choice>
      <Check
        label={t('notifications.quiet')}
        checked={quiet !== null}
        onChange={(on) => {
          change({ quietHours: on ? NIGHT : null })
        }}
      />
      {quiet && (
        <div className="grid max-w-80 grid-cols-2 gap-4">
          <Field
            type="time"
            label={t('notifications.from')}
            value={quiet.from}
            error={quiet.from ? undefined : t('form.required')}
            onChange={(event) => {
              change({ quietHours: { ...quiet, from: event.target.value } })
            }}
          />
          <Field
            type="time"
            label={t('notifications.to')}
            value={quiet.to}
            error={same ? t('notifications.same') : quiet.to ? undefined : t('form.required')}
            onChange={(event) => {
              change({ quietHours: { ...quiet, to: event.target.value } })
            }}
          />
        </div>
      )}
    </FormCard>
  )
}

function Check({
  label,
  checked,
  onChange,
}: {
  label: string
  checked: boolean
  onChange: (checked: boolean) => void
}) {
  return (
    <label className="flex min-h-6 items-center gap-3 text-sm">
      <input
        type="checkbox"
        className="accent-primary size-5 shrink-0"
        checked={checked}
        onChange={(event) => {
          onChange(event.target.checked)
        }}
      />
      {label}
    </label>
  )
}
