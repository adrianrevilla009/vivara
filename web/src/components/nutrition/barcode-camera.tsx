import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Button } from '@/components/ui/button'

interface Detector {
  detect(source: HTMLVideoElement): Promise<{ rawValue: string }[]>
}
type DetectorClass = new (options: { formats: string[] }) => Detector

const FORMATS = ['ean_13', 'ean_8', 'upc_a']

/** The browser's own reader, which not every browser has; typing the digits always works. */
const detectorClass = () => (globalThis as { BarcodeDetector?: DetectorClass }).BarcodeDetector

export const canScan = () => detectorClass() !== undefined

/** Pictures stay on the device: the browser reads the code, and only its digits leave. */
export function BarcodeCamera({
  onCode,
  onClose,
}: {
  onCode: (code: string) => void
  onClose: () => void
}) {
  const { t } = useTranslation()
  const video = useRef<HTMLVideoElement>(null)
  const [failed, setFailed] = useState(false)
  const found = useRef(onCode)
  useEffect(() => {
    found.current = onCode
  })

  useEffect(() => {
    const Reader = detectorClass()
    let stream: MediaStream | undefined
    let timer: ReturnType<typeof setTimeout> | undefined
    // An object, because the cleanup changes it while `start` waits.
    const run = { over: false }
    const stop = () => {
      run.over = true
      clearTimeout(timer)
      stream?.getTracks().forEach((track) => {
        track.stop()
      })
    }
    const start = async () => {
      if (!Reader) throw new Error('No barcode reader')
      const reader = new Reader({ formats: FORMATS })
      stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } })
      if (run.over || !video.current) {
        stop()
        return
      }
      video.current.srcObject = stream
      await video.current.play()
      const look = async () => {
        if (run.over || !video.current) return
        const [code] = await reader.detect(video.current).catch(() => [])
        if (code) found.current(code.rawValue)
        else timer = setTimeout(() => void look(), 250)
      }
      await look()
    }
    start().catch(() => {
      if (!run.over) setFailed(true)
      stop()
    })
    return stop
  }, [])

  return (
    <div className="grid justify-items-start gap-3">
      {failed ? (
        <p role="alert" className="text-sm">
          {t('foods.noCamera')}
        </p>
      ) : (
        <>
          <video ref={video} muted playsInline className="bg-muted w-full max-w-sm rounded-lg" />
          <p role="status" className="text-muted-foreground text-sm">
            {t('foods.scanning')}
          </p>
        </>
      )}
      <Button variant="outline" onClick={onClose}>
        {t('foods.stop')}
      </Button>
    </div>
  )
}
