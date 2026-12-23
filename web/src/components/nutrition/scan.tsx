import { IconCamera } from '@tabler/icons-react'
import { useId, useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Meal } from '@/api/client'
import {
  useAllowance,
  useAnalysis,
  useAsk,
  useForgetAnalysis,
  type Question,
} from '@/api/photo-analysis'
import { LoadError, Problem } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { smallPhoto } from '@/lib/photo'
import { CheckGuesses } from './check-guesses'
import { Words } from './words'

/** A photo or a sentence becomes foods that the person checks, corrects and logs. */
export function Scan({
  date,
  meal,
  onLogging,
  onDone,
}: {
  date: string
  meal: Meal
  /** From now on the meal must stay the same. */ onLogging: () => void
  onDone: () => void
}) {
  const { t } = useTranslation()
  const [id, setId] = useState<string>()
  const ask = useAsk()
  const forget = useForgetAnalysis()
  const analysis = useAnalysis(id)
  const send = (question: Question) => {
    ask.mutate(question, { onSuccess: setId })
  }
  const restart = () => {
    setId(undefined)
  }
  const found = analysis.data

  if (id && analysis.isError && !found) {
    return <LoadError error={analysis.error} retry={() => void analysis.refetch()} />
  }
  if (id && found?.state === 'READ' && found.candidates.length > 0) {
    return (
      <CheckGuesses
        key={id}
        analysis={found}
        date={date}
        meal={meal}
        asking={ask.isPending}
        problem={ask.error}
        onCorrect={(text) => {
          send({ text, after: id })
        }}
        onLogging={onLogging}
        onDone={onDone}
        onRestart={restart}
      />
    )
  }
  if (id && (!found || found.state === 'WAITING')) {
    return (
      <div className="grid justify-items-start gap-4">
        <p role="status" className="text-sm">
          {t('scan.reading')}
        </p>
        <Button
          variant="outline"
          onClick={() => {
            forget.mutate(id)
            restart()
          }}
        >
          {t('scan.stop')}
        </Button>
      </div>
    )
  }
  return (
    <div className="grid gap-4">
      {found && (
        <p role="alert" className="text-sm font-medium">
          {t(found.state === 'READ' ? 'scan.nothing' : `scan.${found.why ?? 'NO_ANSWER'}`)}
        </p>
      )}
      <Ask busy={ask.isPending} onAsk={send} />
      <Problem error={ask.error} />
    </div>
  )
}

function Ask({ busy, onAsk }: { busy: boolean; onAsk: (question: Question) => void }) {
  const { t } = useTranslation()
  const id = useId()
  const allowance = useAllowance()
  const [text, setText] = useState('')
  const [bad, setBad] = useState(false)
  const left = allowance.data && Math.min(allowance.data.leftToday, allowance.data.leftThisMonth)
  const take = async (file: File) => {
    try {
      const photo = await smallPhoto(file)
      setBad(false)
      onAsk({ photo })
    } catch {
      setBad(true)
    }
  }
  return (
    <>
      <p className="text-sm">{t('scan.text')}</p>
      <div className="grid justify-items-start gap-2">
        <Button
          asChild
          variant="outline"
          className="has-focus-visible:ring-ring/60 has-focus-visible:ring-[3px]"
        >
          <label htmlFor={id} className="cursor-pointer">
            <IconCamera aria-hidden />
            {t('scan.photo')}
            <input
              id={id}
              type="file"
              accept="image/*"
              className="sr-only"
              disabled={busy}
              aria-describedby={`${id}-privacy`}
              onChange={(event) => {
                const file = event.target.files?.[0]
                // The same file can be chosen again.
                event.target.value = ''
                if (file) void take(file)
              }}
            />
          </label>
        </Button>
        <p id={`${id}-privacy`} className="text-muted-foreground text-sm">
          {t('scan.privacy')}
        </p>
        {bad && (
          <p role="alert" className="text-destructive text-sm">
            {t('scan.badPhoto')}
          </p>
        )}
      </div>
      <Words
        label={t('scan.words')}
        example={t('scan.example')}
        action={t('scan.ask')}
        busy={busy}
        text={text}
        onText={setText}
        onSend={() => {
          onAsk({ text: text.trim() })
        }}
      />
      {left !== undefined && (
        <p className="text-muted-foreground text-sm">{t('scan.left', { count: left })}</p>
      )}
    </>
  )
}
