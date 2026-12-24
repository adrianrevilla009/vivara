import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import {
  useAnswers,
  useGiveAnswers,
  useNote,
  useSummary,
  useWriteNote,
  useWriteSummary,
} from '@/api/appointments'
import type { Appointment, Summary } from '@/api/client'
import { FormCard } from '@/components/booking/form-card'
import { LoadError, Loading } from '@/components/load-error'
import { HealthConsent, useHealthConsent } from '@/components/nutrition/health-consent'
import { Card, CardContent } from '@/components/ui/card'
import { WordsField } from '@/components/words-field'

const LONGEST_ANSWER = 1000
const LONGEST_NOTE = 10_000

/** The questions of the professional; the client answers them before the session. */
export function Answers({
  appointment: { id },
  readOnly,
}: {
  appointment: Appointment
  readOnly: boolean
}) {
  const { t } = useTranslation()
  const answers = useAnswers(id)
  const { agreed } = useHealthConsent()
  if (answers.isPending) return <Loading />
  if (!answers.data) return <LoadError error={answers.error} retry={() => void answers.refetch()} />
  if (!readOnly) {
    return agreed ? (
      <GiveAnswers id={id} questions={answers.data} />
    ) : (
      <HealthConsent before="session" />
    )
  }
  return (
    <Card>
      <CardContent className="grid gap-4">
        <h2 className="font-semibold">{t('session.answers')}</h2>
        <dl className="grid gap-3 text-sm">
          {answers.data.map(({ question, answer }, index) => (
            <div key={index} className="wrap-anywhere">
              <dt className="font-medium">{question}</dt>
              <dd className="whitespace-pre-line">
                {answer || <span className="text-muted-foreground">{t('session.noAnswer')}</span>}
              </dd>
            </div>
          ))}
        </dl>
      </CardContent>
    </Card>
  )
}

function GiveAnswers({
  id,
  questions,
}: {
  id: string
  questions: { question: string; answer: string }[]
}) {
  const { t } = useTranslation()
  const give = useGiveAnswers(id)
  const [texts, setTexts] = useState(questions.map(({ answer }) => answer))
  return (
    <FormCard
      title={t('session.yourAnswers')}
      action={t('session.save')}
      sending={give}
      onSubmit={() => {
        give.mutate(texts)
      }}
    >
      <p className="text-muted-foreground text-sm">{t('session.answersText')}</p>
      {questions.map(({ question }, index) => (
        <WordsField
          key={index}
          label={question}
          maxLength={LONGEST_ANSWER}
          value={texts[index]}
          onChange={(event) => {
            setTexts(texts.map((one, i) => (i === index ? event.target.value : one)))
          }}
        />
      ))}
    </FormCard>
  )
}

export function Note({ id }: { id: string }) {
  const note = useNote(id)
  if (note.isPending) return <Loading />
  if (note.data === undefined) {
    return <LoadError error={note.error} retry={() => void note.refetch()} />
  }
  return <NoteForm id={id} note={note.data} />
}

function NoteForm({ id, note }: { id: string; note: string }) {
  const { t } = useTranslation()
  const write = useWriteNote(id)
  const [text, setText] = useState(note)
  return (
    <FormCard
      title={t('session.note')}
      action={t('session.save')}
      sending={write}
      onSubmit={() => {
        write.mutate(text)
      }}
    >
      <WordsField
        label={t('session.noteText')}
        rows={6}
        maxLength={LONGEST_NOTE}
        value={text}
        onChange={(event) => {
          setText(event.target.value)
        }}
      />
    </FormCard>
  )
}

export function WriteSummary({ id }: { id: string }) {
  const summary = useSummary(id)
  if (summary.isPending) return <Loading />
  if (!summary.data)
    return (
      <LoadError
        error={summary.error ?? new Error('No summary')}
        retry={() => void summary.refetch()}
      />
    )
  return <SummaryForm id={id} summary={summary.data} />
}

function SummaryForm({ id, summary }: { id: string; summary: Summary }) {
  const { t } = useTranslation()
  const write = useWriteSummary(id)
  const [text, setText] = useState(summary.text)
  const [share, setShare] = useState(summary.shared)
  return (
    <FormCard
      title={t('session.summary')}
      action={t('session.save')}
      sending={write}
      onSubmit={() => {
        write.mutate({ text, shared: share })
      }}
    >
      <WordsField
        label={t('session.summaryText')}
        rows={6}
        maxLength={LONGEST_NOTE}
        value={text}
        onChange={(event) => {
          setText(event.target.value)
        }}
      />
      <label className="flex min-h-10 items-center gap-3 text-sm">
        <input
          type="checkbox"
          className="accent-primary size-5"
          checked={share}
          // What the client has seen cannot be taken back.
          disabled={summary.shared}
          onChange={(event) => {
            setShare(event.target.checked)
          }}
        />
        {summary.shared ? t('session.isShared') : t('session.share')}
      </label>
    </FormCard>
  )
}

/** For the client, once there is one. */
export function SharedSummary({ id }: { id: string }) {
  const { t } = useTranslation()
  const summary = useSummary(id)
  if (!summary.data?.text) return null
  return (
    <Card>
      <CardContent className="grid gap-3">
        <h2 className="font-semibold">{t('session.summary')}</h2>
        <p className="text-sm wrap-anywhere whitespace-pre-line">{summary.data.text}</p>
      </CardContent>
    </Card>
  )
}
