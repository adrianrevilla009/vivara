/** Puts a text into the downloads of the browser. */
export function saveFile(name: string, type: string, text: string) {
  const url = URL.createObjectURL(new Blob([text], { type }))
  const link = document.createElement('a')
  link.href = url
  link.download = name
  link.click()
  // The browser has to have begun before the address goes away.
  setTimeout(() => {
    URL.revokeObjectURL(url)
  }, 60_000)
}
