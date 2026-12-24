import { act, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, test, vi } from 'vitest'
import { json, noContent, problem } from '@/test/fakes'
import { appointment, EVA, ME, ONE } from '@/test/appointments'
import { start, uuid } from '@/test/booking'

/** The part of LiveKit's client that the page uses; the real one runs in the end-to-end tests. */
const fake = vi.hoisted(() => {
  class Track {
    attach = vi.fn()
    detach = vi.fn()
  }
  class Participant {
    name: string
    tracks: Record<string, { track: Track }> = {}
    isMicrophoneEnabled = false
    isCameraEnabled = false
    constructor(name: string) {
      this.name = name
    }
    getTrackPublication(source: string) {
      return this.tracks[source]
    }
    setMicrophoneEnabled = vi.fn((on: boolean) => {
      this.isMicrophoneEnabled = on
      state.room?.emit('trackMuted')
      return Promise.resolve()
    })
    setCameraEnabled = vi.fn((on: boolean) => {
      this.isCameraEnabled = on
      state.room?.emit('trackMuted')
      return Promise.resolve()
    })
    enableCameraAndMicrophone = vi.fn(() => {
      if (!state.devices) return Promise.reject(new Error('NotAllowedError'))
      this.isMicrophoneEnabled = true
      this.isCameraEnabled = true
      return Promise.resolve()
    })
  }
  class Room {
    localParticipant = new Participant('me')
    remoteParticipants = new Map<string, Participant>()
    listeners = new Map<string, () => void>()
    connect = vi.fn<(url: string, token: string) => Promise<void>>(() =>
      state.away ? Promise.reject(new Error('away')) : Promise.resolve(),
    )
    disconnect = vi.fn(() => Promise.resolve())
    constructor() {
      state.room = this
    }
    on(event: string, listener: () => void) {
      this.listeners.set(event, listener)
      return this
    }
    removeAllListeners() {
      this.listeners.clear()
    }
    emit(event: string) {
      this.listeners.get(event)?.()
    }
  }
  const state = { room: undefined as Room | undefined, devices: true, away: false }
  return { Track, Participant, Room, state }
})
vi.mock('livekit-client', () => ({
  Room: fake.Room,
  RoomEvent: {
    Reconnecting: 'reconnecting',
    Reconnected: 'reconnected',
    Disconnected: 'disconnected',
    ParticipantConnected: 'participantConnected',
    TrackMuted: 'trackMuted',
  },
  Track: { Source: { Camera: 'camera', Microphone: 'microphone' } },
}))

const getUserMedia = vi.fn()
beforeEach(() => {
  getUserMedia.mockClear()
  vi.stubGlobal('navigator', Object.assign(navigator, { mediaDevices: { getUserMedia } }))
  Object.assign(fake.state, { room: undefined, devices: true, away: false })
})

const click = async (name: string) => {
  await userEvent.click(await screen.findByRole('button', { name }))
}
const room = async () => {
  await waitFor(() => {
    expect(fake.state.room?.connect).toHaveBeenCalled()
  })
  return fake.state.room as InstanceType<typeof fake.Room>
}
const emit = (event: string) => {
  act(() => {
    fake.state.room?.emit(event)
  })
}
const ticket = (token: string | null) =>
  json({ ticket: token && { url: 'wss://app.example/livekit', token } })
const TICKET = `POST ${ONE}/ticket`
const PATH = `/appointments/${uuid(1)}`

test('a client waits until the professional opens, then both see each other', async () => {
  let opened = false
  start(PATH, {
    [`GET ${ONE}`]: () => json(appointment()),
    [TICKET]: () => ticket(opened ? 'one' : null),
  })
  await click('Join')
  expect(await screen.findByText('Eva will let you in in a moment.')).toBeVisible()
  // Nobody is asked for a camera before there is somebody to see it.
  expect(getUserMedia).not.toHaveBeenCalled()
  expect(fake.state.room).toBeUndefined()

  opened = true
  expect(
    await screen.findByText(/The other person is not here yet/, {}, { timeout: 6000 }),
  ).toBeVisible()
  const call = await room()
  expect(call.connect).toHaveBeenCalledWith('wss://app.example/livekit', 'one')
  await waitFor(() => {
    expect(call.localParticipant.enableCameraAndMicrophone).toHaveBeenCalledOnce()
  })
  expect(call.localParticipant.enableCameraAndMicrophone).toHaveBeenCalledAfter(call.connect)
  const eva = new fake.Participant('Eva')
  const [camera, microphone] = [new fake.Track(), new fake.Track()]
  eva.tracks = { camera: { track: camera }, microphone: { track: microphone } }
  call.remoteParticipants.set('eva', eva)
  emit('participantConnected')

  expect(screen.getByText('You are connected with Eva.')).toBeVisible()
  const picture = screen.getByLabelText('Video of the other person')
  expect(camera.attach).toHaveBeenCalledWith(picture)
  expect(microphone.attach).toHaveBeenCalledWith(picture)
}, 10_000)

test('one can go silent, and leaving ends the connection', async () => {
  const tokens = ['one', 'two']
  start(PATH, {
    [`GET ${ONE}`]: () => json(appointment({ status: 'OPEN' })),
    [TICKET]: () => ticket(tokens.shift() ?? null),
  })
  await click('Join')
  const mute = await screen.findByRole('button', { name: 'Mute', pressed: false })
  await waitFor(() => {
    expect(mute).toBeEnabled()
  })
  await userEvent.click(mute)
  expect(screen.getByRole('button', { name: 'Mute', pressed: true })).toBeVisible()
  await click('Camera off')
  expect(screen.getByRole('button', { name: 'Camera off', pressed: true })).toBeVisible()

  emit('reconnecting')
  expect(screen.getByText(/The connection is weak/)).toBeVisible()
  emit('reconnected')
  emit('disconnected')
  expect(screen.getByText(/The connection has ended/)).toBeVisible()
  const first = await room()
  await click('Leave')
  expect(first.disconnect).toHaveBeenCalled()

  await click('Join')
  await waitFor(() => {
    expect(fake.state.room?.connect).toHaveBeenCalledWith('wss://app.example/livekit', 'two')
  })
})

test('without a camera one still joins and is told', async () => {
  fake.state.devices = false
  start(PATH, {
    [`GET ${ONE}`]: () => json(appointment({ status: 'OPEN' })),
    [TICKET]: () => ticket('one'),
  })
  await click('Join')
  expect(await screen.findByRole('alert')).toHaveTextContent('does not see or hear you')
  expect(screen.getByRole('button', { name: 'Mute' })).toBeDisabled()
})

test('a video server that is away is said', async () => {
  fake.state.away = true
  start(PATH, {
    [`GET ${ONE}`]: () => json(appointment({ status: 'OPEN' })),
    [TICKET]: () => ticket('one'),
  })
  await click('Join')
  expect(await screen.findByText(/The connection has ended/)).toBeVisible()
})

test('a professional opens the room and ends the session for both', async () => {
  let status: 'BOOKED' | 'OPEN' | 'ENDED' = 'BOOKED'
  let away = true
  const { sent } = start(
    PATH,
    {
      [`GET ${ONE}`]: () => json(appointment({ professional: ME, client: EVA, status })),
      [`POST ${ONE}/opening`]: () => {
        if (away) return problem(503, 'video-sessions.rooms-away')
        status = 'OPEN'
        return noContent()
      },
      [`POST ${ONE}/end`]: () => {
        status = 'ENDED'
        return noContent()
      },
      [TICKET]: () => ticket('one'),
    },
    ['appointments:manage'],
  )
  await click('Open the room')
  expect(await screen.findByText(/The video server does not answer/)).toBeVisible()
  away = false
  await click('Open the room')
  await room()
  await click('End the session for both')

  expect(await screen.findByText('The session has ended')).toBeVisible()
  await waitFor(() => {
    expect(screen.queryByText('Video session')).toBeNull()
  })
  expect(sent().map(({ to }) => to)).toEqual([
    `POST ${ONE}/opening`,
    `POST ${ONE}/opening`,
    TICKET,
    `POST ${ONE}/end`,
  ])
})
