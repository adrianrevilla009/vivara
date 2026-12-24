import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { AmountField, Choice, Field, focusWrong } from '@/components/nutrition/field'
import { TrainingPage } from '@/components/training/training-page'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { formatTime, parseTime } from '@/lib/clock'
import { momentOf, type Moment, type TimerPlan } from '@/lib/timer'
import { cn } from '@/lib/utils'
import { wholeNumber } from '@/lib/whole'

const KINDS = ['FOR_TIME', 'AMRAP', 'EMOM', 'INTERVALS'] as const
type Kind = (typeof KINDS)[number]

export function TimerPage() {
  const { t } = useTranslation()
  const [plan, setPlan] = useState<TimerPlan>()
  return (
    <TrainingPage title={t('timer.title')} text={t('timer.text')}>
      {/* The form stays, so that its values are there for the next time. */}
      <div hidden={plan !== undefined}>
        <Settings onStart={setPlan} />
      </div>
      {plan && (
        <Running
          plan={plan}
          onLeave={() => {
            setPlan(undefined)
          }}
        />
      )}
    </TrainingPage>
  )
}

function Settings({ onStart }: { onStart: (plan: TimerPlan) => void }) {
  const { t } = useTranslation()
  const [kind, setKind] = useState<Kind>('FOR_TIME')
  const [texts, setTexts] = useState({
    cap: '',
    length: '12:00',
    every: '1:00',
    work: '0:20',
    rest: '0:10',
    rounds: '8',
  })
  const [checked, setChecked] = useState(false)
  const time = (key: 'cap' | 'length' | 'every' | 'work' | 'rest') => (
    <Field
      label={t(`timer.${key}`)}
      placeholder="1:30"
      value={texts[key]}
      error={checked && isWrong(key) ? t('training.wrongTime') : undefined}
      onChange={(event) => {
        setTexts({ ...texts, [key]: event.target.value })
      }}
    />
  )
  const isWrong = (key: 'cap' | 'length' | 'every' | 'work' | 'rest') =>
    parseTime(texts[key]) === undefined && !(key === 'cap' && !texts.cap.trim())
  const rounds = wholeNumber(texts.rounds, 1, 100)
  const read = (): TimerPlan | undefined => {
    const [length, every] = [parseTime(texts.length), parseTime(texts.every)]
    const [work, rest] = [parseTime(texts.work), parseTime(texts.rest)]
    if (kind === 'FOR_TIME') {
      return isWrong('cap') ? undefined : { kind, cap: parseTime(texts.cap) ?? null }
    }
    if (kind === 'AMRAP') return length ? { kind, length } : undefined
    if (!rounds) return undefined
    if (kind === 'EMOM') return every ? { kind, every, rounds } : undefined
    return work && rest ? { kind, work, rest, rounds } : undefined
  }
  return (
    <Card>
      <CardContent>
        <form
          noValidate
          aria-label={t('timer.title')}
          className="grid gap-4"
          onSubmit={(event) => {
            event.preventDefault()
            setChecked(true)
            focusWrong(event.currentTarget)
            const plan = read()
            if (plan) onStart(plan)
          }}
        >
          <Choice
            label={t('timer.kind')}
            value={kind}
            onChange={(event) => {
              setKind(KINDS.find((one) => one === event.target.value) ?? 'FOR_TIME')
            }}
          >
            {KINDS.map((one) => (
              <option key={one} value={one}>
                {t(`timer.kinds.${one}`)}
              </option>
            ))}
          </Choice>
          <p className="text-muted-foreground text-sm">{t(`timer.explained.${kind}`)}</p>
          <div className="grid gap-4 sm:grid-cols-3">
            {kind === 'FOR_TIME' && time('cap')}
            {kind === 'AMRAP' && time('length')}
            {kind === 'EMOM' && time('every')}
            {kind === 'INTERVALS' && time('work')}
            {kind === 'INTERVALS' && time('rest')}
            {(kind === 'EMOM' || kind === 'INTERVALS') && (
              <AmountField
                label={t('timer.rounds')}
                value={texts.rounds}
                error={checked && !rounds ? t('form.number') : undefined}
                onChange={(event) => {
                  setTexts({ ...texts, rounds: event.target.value })
                }}
              />
            )}
          </div>
          <Button type="submit" className="justify-self-start">
            {t('timer.start')}
          </Button>
        </form>
      </CardContent>
    </Card>
  )
}

function Running({ plan, onLeave }: { plan: TimerPlan; onLeave: () => void }) {
  const { t } = useTranslation()
  const { moment, paused, stopped, pause, resume, stop } = useClock(plan)
  const over = stopped || moment.phase === 'DONE'
  useBeeps(moment, paused || stopped)
  useAwake(!over)
  const phase = over ? 'DONE' : paused ? 'PAUSED' : moment.phase
  return (
    <Card>
      <CardContent className="grid justify-items-center gap-6 py-10 text-center">
        <p role="status" className="text-lg font-semibold">
          {t(`timer.phases.${phase}`)}
          {!over && moment.rounds > 1 && moment.phase !== 'READY' && (
            <> · {t('timer.round', { round: moment.round, rounds: moment.rounds })}</>
          )}
        </p>
        <p
          role="timer"
          className={cn(
            'text-7xl font-bold tracking-tight tabular-nums sm:text-9xl',
            phase === 'REST' && 'text-muted-foreground',
          )}
        >
          {formatTime(over ? moment.spent : moment.shown)}
        </p>
        <div className="flex flex-wrap justify-center gap-3">
          {over ? (
            <>
              <Button asChild>
                <Link to={`/training/log?seconds=${moment.spent}`}>{t('timer.log')}</Link>
              </Button>
              <Button variant="outline" onClick={onLeave}>
                {t('timer.again')}
              </Button>
            </>
          ) : (
            <>
              <Button onClick={paused ? resume : pause}>
                {t(paused ? 'timer.resume' : 'timer.pause')}
              </Button>
              <Button variant="outline" onClick={stop}>
                {t('timer.finish')}
              </Button>
            </>
          )}
        </div>
      </CardContent>
    </Card>
  )
}

/** Asks the clock of the device again and again; counting ticks would drift in a background tab. */
function useClock(plan: TimerPlan) {
  const [begun, setBegun] = useState(() => Date.now())
  const [now, setNow] = useState(begun)
  const [halted, setHalted] = useState<'paused' | 'stopped'>()
  const moment = momentOf(plan, (now - begun) / 1000)
  const runs = !halted && moment.phase !== 'DONE'
  useEffect(() => {
    if (!runs) return
    const timer = setInterval(() => {
      setNow(Date.now())
    }, 100)
    return () => {
      clearInterval(timer)
    }
  }, [runs])
  return {
    moment,
    paused: halted === 'paused',
    stopped: halted === 'stopped',
    pause: () => {
      setNow(Date.now())
      setHalted('paused')
    },
    resume: () => {
      // The pause did not count.
      const back = Date.now()
      setBegun(begun + (back - now))
      setNow(back)
      setHalted(undefined)
    },
    stop: () => {
      if (!halted) setNow(Date.now())
      setHalted('stopped')
    },
  }
}

const SHORT = 0.12
const LONG = 0.5

/** Three short tones before something changes, and a long one when it does. */
function useBeeps({ phase, round, shown, down }: Moment, silent: boolean) {
  const audio = useRef<AudioContext>(null)
  const last = useRef('READY 1')
  useEffect(
    () => () => {
      void audio.current?.close()
    },
    [],
  )
  const part = `${phase} ${round}`
  const soon = down && shown <= 3
  useEffect(() => {
    if (silent || !('AudioContext' in window)) return
    const changed = last.current !== part
    last.current = part
    if (!changed && !soon) return
    const context = (audio.current ??= new AudioContext())
    const tone = context.createOscillator()
    const volume = context.createGain()
    volume.gain.value = 0.3
    tone.frequency.value = changed ? 1040 : 780
    tone.connect(volume).connect(context.destination)
    tone.start()
    tone.stop(context.currentTime + (changed ? LONG : SHORT))
  }, [part, soon, shown, silent])
}

/** Keeps the screen on, where the browser can. It lets go by itself when the page is hidden. */
function useAwake(wanted: boolean) {
  useEffect(() => {
    if (!wanted || !('wakeLock' in navigator)) return
    let lock: WakeLockSentinel | undefined
    let left = false
    const hold = () => {
      if (document.visibilityState !== 'visible') return
      navigator.wakeLock.request('screen').then(
        (granted) => {
          lock = granted
          if (left) void granted.release()
        },
        () => undefined, // a low battery: the timer works without it
      )
    }
    hold()
    document.addEventListener('visibilitychange', hold)
    return () => {
      left = true
      document.removeEventListener('visibilitychange', hold)
      void lock?.release()
    }
  }, [wanted])
}
