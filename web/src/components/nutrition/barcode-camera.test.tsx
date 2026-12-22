import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { json } from '@/test/fakes'
import { DATE, milk, start } from '@/test/nutrition'

const CODE = '8410000000016'
const stop = vi.fn()

function camera(getUserMedia: () => Promise<unknown>) {
  let looks = 0
  vi.stubGlobal(
    'BarcodeDetector',
    class {
      detect = () => Promise.resolve(++looks > 1 ? [{ rawValue: CODE }] : [])
    },
  )
  vi.stubGlobal('navigator', Object.assign(navigator, { mediaDevices: { getUserMedia } }))
  vi.spyOn(HTMLMediaElement.prototype, 'play').mockResolvedValue()
}

afterEach(() => {
  vi.restoreAllMocks()
  stop.mockClear()
})

test('a scanned barcode finds its food and the camera goes off', async () => {
  camera(() => Promise.resolve({ getTracks: () => [{ stop }] }))
  start(`/diary/${DATE}/add`, { [`GET /food-catalog/v1/barcodes/${CODE}`]: () => json(milk) })

  await userEvent.click(await screen.findByRole('button', { name: 'Scan a barcode' }))
  expect(await screen.findByText(/in front of the camera/)).toBeVisible()

  expect(await screen.findByRole('button', { name: /^Milk/ }, { timeout: 3000 })).toBeVisible()
  expect(screen.getByLabelText('Search by name or barcode')).toHaveValue(CODE)
  await waitFor(() => {
    expect(stop).toHaveBeenCalled()
  })
})

test('without a camera the digits can be typed', async () => {
  camera(() => Promise.reject(new Error('NotAllowedError')))
  start(`/diary/${DATE}/add`, {})

  await userEvent.click(await screen.findByRole('button', { name: 'Scan a barcode' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Type the digits')
  await userEvent.click(screen.getByRole('button', { name: 'Close camera' }))
  expect(screen.queryByRole('alert')).toBeNull()
})

test('a browser without a reader offers no camera', async () => {
  start(`/diary/${DATE}/add`, {})
  expect(await screen.findByLabelText('Search by name or barcode')).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Scan a barcode' })).toBeNull()
})
