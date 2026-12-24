import { Room, RoomEvent, Track, type Participant } from 'livekit-client'
import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Ticket } from '@/api/client'
import { Button } from '@/components/ui/button'

type State = 'connecting' | 'connected' | 'reconnecting' | 'lost'

/** Two people see and hear each other. Everything stops when it leaves the page. */
export default function VideoRoom({ ticket, onLeave }: { ticket: Ticket; onLeave: () => void }) {
  const { t } = useTranslation()
  const [room] = useState(() => new Room({ adaptiveStream: true, dynacast: true }))
  const [state, setState] = useState<State>('connecting')
  const [noDevices, setNoDevices] = useState(false)
  // Tracks come and go inside the room; each change draws it again.
  const [, redraw] = useState(0)

  useEffect(() => {
    const changed = () => {
      redraw((count) => count + 1)
    }
    const to = (next: State) => () => {
      setState(next)
    }
    room
      .on(RoomEvent.Reconnecting, to('reconnecting'))
      .on(RoomEvent.Reconnected, to('connected'))
      .on(RoomEvent.Disconnected, to('lost'))
    const changes = [
      RoomEvent.ParticipantConnected,
      RoomEvent.ParticipantDisconnected,
      RoomEvent.TrackSubscribed,
      RoomEvent.TrackUnsubscribed,
      RoomEvent.TrackMuted,
      RoomEvent.TrackUnmuted,
      RoomEvent.LocalTrackPublished,
      RoomEvent.LocalTrackUnpublished,
    ] as const
    changes.forEach((event) => room.on(event, changed))
    // An object, because the cleanup changes it while `start` waits.
    const run = { over: false }
    const start = async () => {
      await room.connect(ticket.url, ticket.token)
      if (run.over) return
      setState('connected')
      // Whoever has no camera, or does not allow it, still sees and hears the other.
      await room.localParticipant.enableCameraAndMicrophone().catch(() => {
        if (!run.over) setNoDevices(true)
      })
    }
    start().catch(() => {
      if (!run.over) setState('lost')
    })
    return () => {
      run.over = true
      room.removeAllListeners()
      void room.disconnect()
    }
  }, [room, ticket])

  const me = room.localParticipant
  const other = [...room.remoteParticipants.values()][0]
  const news = {
    connecting: t('session.connecting'),
    reconnecting: t('session.reconnecting'),
    lost: t('session.lost'),
    connected: other ? t('session.isHere', { name: other.name ?? '' }) : t('session.alone'),
  }
  return (
    <div className="grid gap-4">
      <p role="status" className="text-sm">
        {news[state]}
      </p>
      {noDevices && (
        <p role="alert" className="text-sm">
          {t('session.noDevices')}
        </p>
      )}
      <div className="relative">
        <Picture
          participant={other}
          label={t('session.theirVideo')}
          className="bg-muted aspect-video w-full rounded-xl object-contain"
        />
        <Picture
          participant={me}
          label={t('session.yourVideo')}
          muted
          className="bg-muted absolute right-3 bottom-3 aspect-video w-1/4 rounded-lg border object-cover"
        />
      </div>
      <div className="flex flex-wrap gap-3">
        <Button
          variant="outline"
          aria-pressed={!me.isMicrophoneEnabled}
          disabled={state !== 'connected' || noDevices}
          onClick={() => void me.setMicrophoneEnabled(!me.isMicrophoneEnabled)}
        >
          {t('session.mute')}
        </Button>
        <Button
          variant="outline"
          aria-pressed={!me.isCameraEnabled}
          disabled={state !== 'connected' || noDevices}
          onClick={() => void me.setCameraEnabled(!me.isCameraEnabled)}
        >
          {t('session.cameraOff')}
        </Button>
        <Button variant="outline" onClick={onLeave}>
          {t('session.leave')}
        </Button>
      </div>
    </div>
  )
}

function Picture({
  participant,
  label,
  muted = false,
  className,
}: {
  participant: Participant | undefined
  label: string
  muted?: boolean
  className: string
}) {
  const element = useRef<HTMLVideoElement>(null)
  const camera = participant?.getTrackPublication(Track.Source.Camera)?.track
  const microphone = participant?.getTrackPublication(Track.Source.Microphone)?.track
  useEffect(() => {
    const video = element.current
    if (!video) return
    camera?.attach(video)
    if (!muted) microphone?.attach(video)
    return () => {
      camera?.detach(video)
      if (!muted) microphone?.detach(video)
    }
  }, [camera, microphone, muted])
  return (
    <video
      ref={element}
      aria-label={label}
      autoPlay
      playsInline
      muted={muted}
      className={className}
    />
  )
}
