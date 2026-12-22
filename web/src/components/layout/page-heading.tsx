import { useEffect } from 'react'

/** The page's h1, which also names the browser tab. */
export function PageHeading({ title, text }: { title: string; text?: string }) {
  useEffect(() => {
    document.title = `${title} · Vivara`
  }, [title])
  return (
    <div className="mb-6">
      <h1 className="text-3xl font-bold tracking-tight">{title}</h1>
      {text && <p className="text-muted-foreground mt-1">{text}</p>}
    </div>
  )
}
