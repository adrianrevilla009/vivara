import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import { json, noContent } from '@/test/fakes'
import { day, GOAL, start } from '@/test/nutrition'

const today = new Date().toLocaleDateString('sv')
const DAY = `GET /nutrition/v1/diary/${today}`
const click = async (name: string) => {
  await userEvent.click(await screen.findByRole('button', { name }))
}

test('a target is calculated, changed and saved', async () => {
  const sent = start('/targets', {
    [DAY]: () => json(day()),
    'POST /nutrition/v1/target-proposals': () => json(GOAL),
    [`PUT /nutrition/v1/targets/2026-12-24`]: noContent,
  })

  await click('Calculate')
  expect(await screen.findAllByText('Enter a number that makes sense.')).toHaveLength(3)
  await userEvent.type(screen.getByLabelText('Age'), '30')
  await userEvent.type(screen.getByLabelText('Height (cm)'), '165')
  await userEvent.type(screen.getByLabelText('Weight (kg)'), '60,5')
  await userEvent.selectOptions(screen.getByLabelText('Aim'), 'Lose weight')
  await click('Calculate')
  expect(await screen.findByText(/The proposal is in the fields above/)).toBeVisible()

  await userEvent.clear(screen.getByLabelText('Fat (g)'))
  await click('Save target')
  expect(await screen.findByText('Fill this in.')).toBeVisible()
  await userEvent.type(screen.getByLabelText('Fat (g)'), '70')
  await userEvent.clear(screen.getByLabelText('From'))
  await userEvent.type(screen.getByLabelText('From'), '2026-12-24')
  await click('Save target')
  expect(await screen.findByText('Saved.')).toBeVisible()
  expect(sent().map(({ body }) => body)).toEqual([
    { sex: 'FEMALE', age: 30, heightCm: 165, weightKg: 60.5, activity: 'LIGHT', aim: 'LOSE' },
    { ...GOAL, fatG: 70 },
  ])
})

test('the current target can be removed, also without the consent', async () => {
  const sent = start(
    '/targets',
    {
      [DAY]: () => json(day({ canLog: false, target: { from: '2026-11-01', goal: GOAL } })),
      'DELETE /nutrition/v1/targets/2026-11-01': noContent,
    },
    { agreed: false },
  )

  expect(await screen.findByRole('heading', { name: /^Since .*2026/ })).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Save target' })).toBeNull()
  await click('Remove this target')
  await userEvent.click(
    within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'Remove' }),
  )
  expect(sent()[0]?.to).toBe('DELETE /nutrition/v1/targets/2026-11-01')
})
