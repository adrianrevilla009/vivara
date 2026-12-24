/** How a workout runs against the clock; all lengths are seconds. */
export type TimerPlan =
  | { kind: 'FOR_TIME'; cap: number | null }
  | { kind: 'AMRAP'; length: number }
  | { kind: 'EMOM'; every: number; rounds: number }
  | { kind: 'INTERVALS'; work: number; rest: number; rounds: number }

export interface Moment {
  phase: 'READY' | 'WORK' | 'REST' | 'DONE'
  /** Counts up without an end to count down to, and down otherwise. */
  shown: number
  down: boolean
  round: number
  rounds: number
  /** Since the workout began, without the time to get ready. */
  spent: number
}

/** Time to put the phone away. */
export const LEAD = 10

/** What the clock says so many seconds after somebody pressed start. */
export function momentOf(plan: TimerPlan, elapsed: number): Moment {
  const at = elapsed - LEAD
  const once = { round: 1, rounds: 1 }
  if (at < 0) return { phase: 'READY', shown: Math.ceil(-at), down: true, spent: 0, ...once }
  const total = lengthOf(plan)
  if (total !== null && at >= total) {
    return { phase: 'DONE', shown: total, down: false, spent: total, ...once }
  }
  const spent = Math.floor(at)
  if (total === null || plan.kind === 'FOR_TIME') {
    return { phase: 'WORK', shown: spent, down: false, spent, ...once }
  }
  const [work, rest, rounds] = shapeOf(plan)
  const inRound = at % (work + rest)
  const working = inRound < work
  return {
    phase: working ? 'WORK' : 'REST',
    shown: Math.ceil((working ? work : work + rest) - inRound),
    down: true,
    round: Math.floor(at / (work + rest)) + 1,
    rounds,
    spent,
  }
}

function shapeOf(plan: Exclude<TimerPlan, { kind: 'FOR_TIME' }>): [number, number, number] {
  if (plan.kind === 'AMRAP') return [plan.length, 0, 1]
  if (plan.kind === 'EMOM') return [plan.every, 0, plan.rounds]
  return [plan.work, plan.rest, plan.rounds]
}

/** Null when only the person ends it. Nobody rests after the last round. */
export function lengthOf(plan: TimerPlan): number | null {
  if (plan.kind === 'FOR_TIME') return plan.cap
  const [work, rest, rounds] = shapeOf(plan)
  return rounds * (work + rest) - rest
}
