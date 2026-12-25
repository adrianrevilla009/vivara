import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import { member, PERSON, start, uuid } from '@/test/booking'
import { API, conversation, EVA, message, ONE, page, stream } from '@/test/chat'
import { json, noContent, problem } from '@/test/fakes'

const click = async (name: string | RegExp) => {
  await userEvent.click(await screen.findByRole('button', { name }))
}
const items = (...all: unknown[]) => json({ items: all })
const staff = ['members:read']
const MESSAGES = `${ONE}/messages`

/** What is shown, from top to bottom. */
const texts = () =>
  within(screen.getByRole('log'))
    .getAllByRole('article')
    .map((one) => one.querySelector('p:nth-child(2)')?.textContent)

/** A service that keeps what is written, as the real one does. */
function service(...texts: string[]) {
  const written = texts.map((text, index) => message(index + 1, text))
  let read = 0
  const news = stream()
  const now = () => conversation({ last: written.length, unread: written.length - read })
  const routes = {
    [`PUT ${API}/me/profile`]: noContent,
    [`GET ${API}/stream`]: news.open,
    [`GET ${API}/conversations`]: () => page(now()),
    [`GET ${ONE}`]: () => json(now()),
    [`GET ${MESSAGES}`]: (_: unknown, query: URLSearchParams) => {
      const limit = Number(query.get('limit') ?? 100)
      const after = query.get('after')
      if (after) return items(...written.filter(({ number }) => number > +after).slice(0, limit))
      const before = Number(query.get('before') ?? Infinity)
      return items(...written.filter(({ number }) => number < before).slice(-limit))
    },
    [`PUT ${ONE}/read`]: (body: unknown) => {
      read = (body as { number: number }).number
      return noContent()
    },
    [`POST ${MESSAGES}`]: (body: unknown) => {
      const { text } = body as { text: string }
      const one = message(written.length + 1, text, PERSON)
      written.push(one)
      return json(one, 201)
    },
  }
  return { written, news, routes }
}

test('the list says what is unread, and so does the menu', async () => {
  const { sent } = start(
    '/messages',
    {
      [`PUT ${API}/me/profile`]: noContent,
      [`GET ${API}/conversations`]: () =>
        page(
          conversation({ last: 3, unread: 2 }),
          conversation({ id: uuid(2), title: 'Morning group', last: 1, unread: 1 }),
          conversation({ id: uuid(3) }),
        ),
    },
    [],
  )
  const list = within(await screen.findByRole('list', { name: 'Conversations' }))
  expect(list.getByRole('link', { name: /^Eva.*2 unread$/ })).toHaveAttribute(
    'href',
    `/messages/${uuid(1)}`,
  )
  expect(list.getByText('Morning group')).toBeVisible()
  expect(list.getByText('Nothing written yet')).toBeVisible()
  expect(screen.getAllByRole('link', { name: /Messages 3 unread messages/ })[0]).toBeVisible()
  expect(screen.queryByRole('link', { name: 'Reported messages' })).toBeNull()
  expect(sent().map(({ to }) => to)).toEqual([`PUT ${API}/me/profile`])
})

test('further conversations come when asked for, and a failed list can be tried again', async () => {
  let fails = true
  const { asked } = start('/messages', {
    [`GET ${API}/conversations`]: () =>
      fails ? problem(500, 'x') : json({ items: [conversation()], next: 'more' }),
  })
  await screen.findByRole('alert')
  fails = false
  await click('Try again')
  await click('Show more')
  await waitFor(() => {
    expect(asked(`GET ${API}/conversations`).at(-1)?.get('cursor')).toBe('more')
  })
})

test('a message appears at once and leaves with one key', async () => {
  const { routes } = service('Hello')
  const { sent } = start(`/messages/${uuid(1)}`, routes)
  const log = within(await screen.findByRole('log', { name: 'Messages with Eva' }))
  expect(await log.findByText('Hello')).toBeVisible()
  await waitFor(() => {
    expect(sent()).toContainEqual(
      expect.objectContaining({ to: `PUT ${ONE}/read`, body: { number: 1 } }),
    )
  })
  await userEvent.type(screen.getByLabelText('Your message'), 'Hi{Shift>}{Enter}{/Shift}Eva{Enter}')
  expect(await log.findByText(/Hi\s+Eva/)).toBeVisible()
  await waitFor(() => {
    expect(screen.queryByText('Sending…')).toBeNull()
  })
  const [post, ...others] = sent().filter(({ to }) => to === `POST ${MESSAGES}`)
  expect(others).toEqual([])
  expect(post).toMatchObject({ body: { text: 'Hi\nEva' } })
  expect(screen.getByLabelText('Your message')).toHaveValue('')
})

test('a message whose answer was lost is sent again with the same key', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true, advanceTimeDelta: 200 })
  try {
    const { routes, written } = service()
    let answers = 0
    const { sent } = start(`/messages/${uuid(1)}`, {
      ...routes,
      [`POST ${MESSAGES}`]: (body, ...more) => {
        const answer = answers === 0 ? routes[`POST ${MESSAGES}`]?.(body, ...more) : undefined
        answers++
        if (answer) return problem(503, 'platform.unavailable')
        return json(written[0], 201)
      },
    })
    const field = await screen.findByLabelText('Your message')
    await userEvent.setup({ delay: null }).type(field, 'Once{Enter}')
    await waitFor(() => {
      expect(answers).toBe(2)
    })
    await waitFor(() => {
      expect(screen.queryByText('Sending…')).toBeNull()
    })
    expect(screen.getAllByText('Once')).toHaveLength(1)
    const keys = sent()
      .filter(({ to }) => to === `POST ${MESSAGES}`)
      .map(({ key }) => key)
    expect(new Set(keys).size).toBe(1)
  } finally {
    vi.useRealTimers()
  }
})

test('a refused message stays, to be sent again or discarded', async () => {
  const { routes } = service('Hello')
  let refuses = true
  start(`/messages/${uuid(1)}`, {
    ...routes,
    [`POST ${MESSAGES}`]: (body, ...more) =>
      refuses
        ? problem(429, 'chat.too-fast')
        : (routes[`POST ${MESSAGES}`]?.(body, ...more) ?? noContent()),
  })
  const field = await screen.findByLabelText('Your message')
  await userEvent.type(field, 'First{Enter}')
  expect(await screen.findByText(/You wrote a lot/)).toBeVisible()
  refuses = false
  await click('Send again')
  await waitFor(() => {
    expect(screen.queryByText('Not sent.')).toBeNull()
  })
  expect(await screen.findByText('First')).toBeVisible()

  refuses = true
  await userEvent.type(field, 'Second{Enter}')
  await screen.findByText('Not sent.')
  await click('Discard')
  expect(screen.queryByText('Second')).toBeNull()
})

test('news of a conversation fetches only what came after', async () => {
  const { routes, news, written } = service('One', 'Two')
  const { asked } = start(`/messages/${uuid(1)}`, routes)
  await screen.findByText('Two')
  await waitFor(() => {
    expect(news.opened()).toBe(1)
  })
  written.push(message(3, 'Three'))
  await act(async () => {
    news.say('changed', { conversationId: uuid(1) })
    await Promise.resolve()
  })
  expect(await screen.findByText('Three')).toBeVisible()
  expect(asked(`GET ${MESSAGES}`).at(-1)?.get('after')).toBe('2')
})

test('after a broken stream everything is looked at again', async () => {
  const { routes, news, written } = service('One')
  start(`/messages/${uuid(1)}`, routes)
  await screen.findByText('One')
  await waitFor(() => {
    expect(news.opened()).toBe(1)
  })
  news.end()
  written.push(message(2, 'Meanwhile'))
  await waitFor(
    () => {
      expect(news.opened()).toBe(2)
    },
    { timeout: 3000 },
  )
  news.say('ready')
  expect(await screen.findByText('Meanwhile')).toBeVisible()
})

test('an own message that is not the next one brings those between', async () => {
  const { routes, news, written } = service('One')
  start(`/messages/${uuid(1)}`, routes)
  await screen.findByText('One')
  await waitFor(() => {
    expect(news.opened()).toBe(1)
  })
  written.push(message(2, 'Between'))
  await userEvent.type(screen.getByLabelText('Your message'), 'Mine{Enter}')
  expect(await screen.findByText('Between')).toBeVisible()
  expect(texts()).toEqual(['One', 'Between', 'Mine'])
})

test('many missed messages all come, once and in order', async () => {
  const { routes, news, written } = service('One')
  start(`/messages/${uuid(1)}`, routes)
  await screen.findByText('One')
  await waitFor(() => {
    expect(news.opened()).toBe(1)
  })
  const missed = Array.from({ length: 150 }, (_, index) => `Missed ${String(index)}`)
  missed.forEach((text, index) => written.push(message(index + 2, text)))
  news.say('ready')
  await screen.findByText('Missed 149')
  expect(texts()).toEqual(['One', ...missed])
})

test('news that comes in pieces is understood, and a stream that breaks is opened again', async () => {
  const { routes, news, written } = service('One')
  start(`/messages/${uuid(1)}`, routes)
  await screen.findByText('One')
  await waitFor(() => {
    expect(news.opened()).toBe(1)
  })
  written.push(message(2, 'Two'))
  news.send(`event: changed\nda`)
  news.send(`ta: {"conversationId":"${uuid(1)}"}\n\n`)
  expect(await screen.findByText('Two')).toBeVisible()
  news.fail()
  await waitFor(
    () => {
      expect(news.opened()).toBe(2)
    },
    { timeout: 4000 },
  )
})

test('a silent stream is given up', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true, advanceTimeDelta: 500 })
  try {
    const { routes, news } = service('One')
    start(`/messages/${uuid(1)}`, routes)
    await waitFor(() => {
      expect(news.opened()).toBe(1)
    })
    await vi.advanceTimersByTimeAsync(39_000)
    expect(news.opened()).toBe(1)
    await vi.advanceTimersByTimeAsync(5_000)
    expect(news.opened()).toBe(2)
  } finally {
    vi.useRealTimers()
  }
})

test('a page nobody looks at marks nothing as read', async () => {
  const visible = vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden')
  try {
    const { routes } = service('One')
    const { sent } = start(`/messages/${uuid(1)}`, routes)
    const marks = () => sent().filter(({ to }) => to === `PUT ${ONE}/read`)
    await screen.findByText('One')
    await act(() => new Promise((resolve) => setTimeout(resolve, 100)))
    expect(marks()).toEqual([])
    visible.mockReturnValue('visible')
    act(() => void document.dispatchEvent(new Event('visibilitychange')))
    await waitFor(() => {
      expect(marks()).toHaveLength(1)
    })
  } finally {
    visible.mockRestore()
  }
})

test('older messages come when asked for, and a hidden one loses its text', async () => {
  const { routes, news } = service()
  let hidden = false
  const { asked } = start(`/messages/${uuid(1)}`, {
    ...routes,
    [`GET ${ONE}`]: () => json(conversation({ last: 3, moderated: hidden ? 1 : 0 })),
    [`GET ${MESSAGES}`]: () => {
      const query = asked(`GET ${MESSAGES}`).at(-1)
      if (query?.get('before') === '3') return items(message(1, 'First'), message(2, 'Bad'))
      return hidden
        ? items(message(1, 'First'), message(2, null), message(3, 'Last'))
        : items(message(3, 'Last'))
    },
  })
  await screen.findByText('Last')
  await click('Show older messages')
  expect(await screen.findByText('Bad')).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Show older messages' })).toBeNull()

  await waitFor(() => {
    expect(news.opened()).toBe(1)
  })
  hidden = true
  news.say('changed', { conversationId: null })
  expect(await screen.findByText('This message was hidden by the centre.')).toBeVisible()
  expect(screen.queryByText('Bad')).toBeNull()
  expect(asked(`GET ${MESSAGES}`).at(-1)?.get('after')).toBe('0')
})

test('an erased account leaves neither its name nor its words', async () => {
  const nobody = '00000000-0000-0000-0000-000000000000'
  const { routes } = service()
  const known = conversation({ last: 1 })
  const members = known.members.map((one) => (one.name === 'Eva' ? { ...one, name: '-' } : one))
  start(`/messages/${uuid(1)}`, {
    ...routes,
    [`GET ${ONE}`]: () => json({ ...known, members }),
    [`GET ${MESSAGES}`]: () => items(message(1, null, nobody)),
  })
  expect(await screen.findByText('The author has deleted their account.')).toBeVisible()
  expect(screen.getByRole('heading', { name: 'Former member' })).toBeVisible()
})

test('people see who has read, and report what does not belong here', async () => {
  const { routes } = service()
  const { sent } = start(`/messages/${uuid(1)}`, {
    ...routes,
    [`GET ${ONE}`]: () =>
      json(
        conversation({
          title: 'Group',
          members: [
            { personId: EVA, name: 'Eva', read: 2, here: true },
            { personId: uuid(21), name: 'Leo', read: 0, here: true },
            { personId: PERSON, name: 'Demo Owner', read: 3, here: true },
          ],
          last: 3,
        }),
      ),
    [`GET ${MESSAGES}`]: () =>
      items(message(1, 'Mine', PERSON), message(2, 'Rude'), message(3, 'Gone', uuid(99))),
    [`PUT ${MESSAGES}/2/report`]: noContent,
  })
  expect(await screen.findByText('Read by 1 of 2')).toBeVisible()
  expect(screen.getByText('Former member')).toBeVisible()
  await click('Report the message of Eva')
  expect(screen.getByRole('button', { name: 'Send the report' })).toBeDisabled()
  await userEvent.type(screen.getByLabelText('What is wrong with it?'), 'Insult')
  await click('Send the report')
  expect(await screen.findByText(/The administrators will look at it/)).toBeVisible()
  expect(sent().at(-1)).toMatchObject({
    to: `PUT ${MESSAGES}/2/report`,
    body: { reason: 'Insult' },
  })
})

test('staff change a group, and everybody can leave it', async () => {
  const { routes } = service()
  const members = `${ONE}/members`
  const { sent } = start(
    `/messages/${uuid(1)}`,
    {
      ...routes,
      [`GET ${ONE}`]: () => json(conversation({ title: 'Group' })),
      'GET /tenant/v1/members': () => items(member(1, null)),
      [`PUT ${members}/${uuid(201)}`]: noContent,
      [`DELETE ${members}/${EVA}`]: noContent,
      [`DELETE ${members}/${PERSON}`]: noContent,
    },
    staff,
  )
  await userEvent.type(await screen.findByLabelText('Add a person'), 'person')
  await click(/person1@/)
  await click('Remove Eva')
  await click('Remove')
  await click('Leave the group')
  await userEvent.click(
    within(await screen.findByRole('alertdialog')).getByRole('button', {
      name: 'Leave the group',
    }),
  )
  expect(await screen.findByRole('heading', { level: 1, name: 'Messages' })).toBeVisible()
  const changes = sent().filter(({ to }) => to.includes('/members/'))
  expect(changes.map(({ to }) => to)).toEqual([
    `PUT ${members}/${uuid(201)}`,
    `DELETE ${members}/${EVA}`,
    `DELETE ${members}/${PERSON}`,
  ])
  expect(changes[0]?.body).toEqual({ name: 'person1@vivara.example' })
})

test('a client writes to the team', async () => {
  const { routes } = service()
  const { sent } = start('/messages/new', {
    ...routes,
    [`GET ${API}/people`]: () => items({ personId: EVA, name: 'Eva' }),
    [`PUT ${API}/people/${EVA}/conversation`]: () => json({ id: uuid(1) }),
  })
  await click('Write to Eva')
  expect(await screen.findByRole('heading', { level: 1, name: 'Eva' })).toBeVisible()
  expect(screen.getByText('Nothing written yet. Say hello.')).toBeVisible()
  expect(sent().find(({ to }) => to.endsWith('/conversation'))?.body).toEqual({ name: 'Eva' })
  expect(screen.queryByLabelText('Find a person')).toBeNull()
})

test('staff begin a group', async () => {
  const { routes } = service()
  const { sent } = start(
    '/messages/new',
    {
      ...routes,
      [`GET ${API}/people`]: () => items(),
      'GET /tenant/v1/members': () => items(member(1, 'Leo'), member(2, 'Mia')),
      [`POST ${API}/conversations`]: () => json({ id: uuid(1) }, 201),
    },
    staff,
  )
  expect(await screen.findByText('Nobody of the team reads messages yet.')).toBeVisible()
  const form = within(screen.getByRole('form', { name: 'New group' }))
  const add = async (name: RegExp) => {
    await userEvent.type(form.getByLabelText('Add a person'), 'person')
    await userEvent.click(await form.findByRole('button', { name }))
  }
  await add(/^Leo/)
  await add(/^Mia/)
  await click('Remove Mia')
  await userEvent.type(form.getByLabelText('Name of the group'), 'Morning group')
  await click('Begin the group')
  await screen.findByRole('log')
  expect(sent().find(({ to }) => to === `POST ${API}/conversations`)).toMatchObject({
    body: { title: 'Morning group', members: [{ personId: uuid(201), name: 'Leo' }] },
    key: expect.any(String) as string,
  })
})

test('administrators decide about reported messages', async () => {
  let open = [
    {
      id: uuid(5),
      author: 'Eva',
      text: 'Rude',
      writtenAt: '2030-01-14T09:00:00Z',
      reasons: ['Insult'],
    },
  ]
  const { sent } = start(
    '/messages/reports',
    {
      [`GET ${API}/reports`]: () => items(...open),
      [`PUT ${API}/reports/${uuid(5)}/decision`]: () => {
        open = []
        return noContent()
      },
    },
    ['chat:moderate'],
  )
  expect(await screen.findByText('Insult')).toBeVisible()
  await click('Hide the message of Eva')
  expect(await screen.findByText('Nothing waits for a decision.')).toBeVisible()
  expect(sent().at(-1)?.body).toEqual({ hide: true })
})

test('others do not see reported messages', async () => {
  start('/messages/reports', {})
  expect(await screen.findByText('You may not do this in this centre.')).toBeVisible()
})

test('a message that is there already is not shown twice while its answer is on the way', async () => {
  const { routes, news } = service()
  let release = () => {}
  const held = new Promise<void>((resolve) => (release = resolve))
  start(`/messages/${uuid(1)}`, {
    ...routes,
    [`POST ${MESSAGES}`]: async (body, ...more) => {
      const answer = routes[`POST ${MESSAGES}`]?.(body, ...more) ?? noContent()
      await held
      return answer
    },
  })
  await userEvent.type(await screen.findByLabelText('Your message'), 'Ok{Enter}')
  expect(await screen.findByText('Sending…')).toBeVisible()
  await waitFor(() => {
    expect(news.opened()).toBe(1)
  })
  news.say('changed', { conversationId: uuid(1) })
  await waitFor(() => {
    expect(screen.queryByText('Sending…')).toBeNull()
  })
  expect(screen.getAllByText('Ok')).toHaveLength(1)
  release()
})
