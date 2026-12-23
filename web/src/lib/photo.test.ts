import { afterEach, expect, test, vi } from 'vitest'
import { smallPhoto } from './photo'

const picture = (width: number, height: number) => {
  const close = vi.fn()
  vi.stubGlobal('createImageBitmap', vi.fn().mockResolvedValue({ width, height, close }))
  return close
}
const draw = vi.fn()
const canvas = (photo: Blob | null) => {
  const sizes: string[] = []
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue({
    drawImage: draw,
  } as unknown as null)
  vi.spyOn(HTMLCanvasElement.prototype, 'toBlob').mockImplementation(function (
    this: HTMLCanvasElement,
    done,
    type,
  ) {
    sizes.push(`${this.width}x${this.height} ${type}`)
    done(photo)
  })
  return sizes
}

afterEach(() => {
  vi.restoreAllMocks()
})

test('a photo gets small and upright, and keeps its shape', async () => {
  const jpeg = new Blob(['x'])
  const sizes = canvas(jpeg)
  const close = picture(4000, 3000)
  expect(await smallPhoto(new Blob())).toBe(jpeg)
  picture(300, 400)
  await smallPhoto(new Blob())

  expect(sizes).toEqual(['1024x768 image/jpeg', '300x400 image/jpeg'])
  expect(close).toHaveBeenCalled()
  expect(createImageBitmap).toHaveBeenCalledWith(expect.anything(), {
    imageOrientation: 'from-image',
  })
})

test('a picture that cannot be drawn is said to be none', async () => {
  canvas(null)
  picture(10, 10)
  await expect(smallPhoto(new Blob())).rejects.toThrow('cannot be drawn')
})
