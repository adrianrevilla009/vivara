import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useAuth } from 'react-oidc-context'
import { useChangeVisibility, useLeaderboard, useVisibility, type Contest } from '@/api/training'
import { FormCard } from '@/components/booking/form-card'
import { LoadError, Loading } from '@/components/load-error'
import { Field } from '@/components/nutrition/field'
import { cn } from '@/lib/utils'
import { Check } from './score-fields'
import { useTrainingWords } from './words'

export function Leaderboard({ of }: { of: Contest }) {
  const { t } = useTranslation()
  const board = useLeaderboard(of)
  const { score } = useTrainingWords()
  if (board.isPending) return <Loading />
  if (!board.data) return <LoadError error={board.error} retry={() => void board.refetch()} />
  const { scoring, items } = board.data
  if (items.length === 0) {
    return <p className="text-muted-foreground text-sm">{t('leaderboard.empty')}</p>
  }
  return (
    <ol aria-label={t('leaderboard.title')} className="divide-y text-sm">
      {items.map(({ rank, name, value, finished, scaled, me }, index) => (
        <li key={index} className={cn('flex items-baseline gap-3 py-2', me && 'font-semibold')}>
          <span className="text-muted-foreground w-8 text-right tabular-nums">{rank}</span>
          <span className="min-w-0 wrap-anywhere">
            {name} {me && t('leaderboard.me')}
          </span>
          <span className="ml-auto text-right tabular-nums">
            {score(scoring, value, finished)} {scaled && `(${t('training.scaled')})`}
          </span>
        </li>
      ))}
    </ol>
  )
}

/** Nobody is on a leaderboard who did not say so here. */
export function VisibilityForm() {
  const visibility = useVisibility()
  if (!visibility.data) return null
  return <ChooseVisibility {...visibility.data} />
}

function ChooseVisibility({ shown, name }: { shown: boolean; name: string | null }) {
  const { t } = useTranslation()
  const { user } = useAuth()
  const change = useChangeVisibility()
  const [wanted, setWanted] = useState(shown)
  const [text, setText] = useState(name ?? user?.profile.given_name ?? '')
  const [checked, setChecked] = useState(false)
  return (
    <FormCard
      title={t('leaderboard.mine')}
      action={t('form.save')}
      sending={change}
      onSubmit={() => {
        setChecked(true)
        if (wanted && !text.trim()) return
        change.mutate({ shown: wanted, name: wanted ? text.trim() : null })
      }}
    >
      <p className="text-muted-foreground text-sm">{t('leaderboard.explained')}</p>
      <Check label={t('leaderboard.show')} checked={wanted} onChange={setWanted} />
      {wanted && (
        <Field
          label={t('leaderboard.name')}
          maxLength={80}
          value={text}
          error={checked && !text.trim() ? t('form.required') : undefined}
          onChange={(event) => {
            setText(event.target.value)
          }}
        />
      )}
    </FormCard>
  )
}
