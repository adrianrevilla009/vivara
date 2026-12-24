import { expect, test, vi } from 'vitest'
import { saveFile } from './save-file'

test('a file goes to the downloads, and its address is given back later', () => {
  vi.useFakeTimers()
  const made: Blob[] = []
  URL.createObjectURL = vi.fn((blob: Blob) => (made.push(blob), 'blob:one'))
  const revoke = vi.fn()
  URL.revokeObjectURL = revoke
  const clicked: string[] = []
  const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
    this: HTMLAnchorElement,
  ) {
    clicked.push(`${this.download} ${this.href}`)
  })
  try {
    saveFile('mine.json', 'application/json', '{}')
    expect(clicked).toEqual(['mine.json blob:one'])
    expect(made[0]?.type).toBe('application/json')
    expect(revoke).not.toHaveBeenCalled()
    vi.runAllTimers()
    expect(revoke).toHaveBeenCalledWith('blob:one')
  } finally {
    click.mockRestore()
    vi.useRealTimers()
  }
})
