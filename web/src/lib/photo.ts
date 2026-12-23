/** As much as the service looks at; a phone takes ten times that. */
const LONGEST_SIDE = 1024

/** Draws a photo upright and small. What else the file says, such as where it was taken, stays here. */
export async function smallPhoto(file: Blob): Promise<Blob> {
  const picture = await createImageBitmap(file, { imageOrientation: 'from-image' })
  const scale = Math.min(1, LONGEST_SIDE / Math.max(picture.width, picture.height))
  const canvas = document.createElement('canvas')
  canvas.width = Math.round(picture.width * scale)
  canvas.height = Math.round(picture.height * scale)
  canvas.getContext('2d')?.drawImage(picture, 0, 0, canvas.width, canvas.height)
  picture.close()
  return new Promise((resolve, reject) => {
    canvas.toBlob(
      (photo) => {
        if (photo) resolve(photo)
        else reject(new Error('The photo cannot be drawn'))
      },
      'image/jpeg',
      0.85,
    )
  })
}
