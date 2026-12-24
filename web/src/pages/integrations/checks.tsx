import { useId } from 'react'

/** Some of a few things, at least one. */
export function Checks<T extends string>({
  title,
  all,
  chosen,
  error,
  nameOf,
  onChange,
}: {
  title: string
  all: readonly T[]
  chosen: readonly T[]
  error?: string | undefined
  nameOf: (one: T) => string
  onChange: (chosen: T[]) => void
}) {
  const id = useId()
  return (
    <fieldset className="grid gap-1" aria-describedby={error ? `${id}-error` : undefined}>
      <legend className="mb-1 text-sm font-medium">{title}</legend>
      {all.map((one, index) => (
        <label key={one} className="flex min-h-10 items-center gap-3 text-sm">
          <input
            type="checkbox"
            className="accent-primary size-5"
            checked={chosen.includes(one)}
            aria-invalid={error && index === 0 ? true : undefined}
            onChange={(event) => {
              const rest = chosen.filter((it) => it !== one)
              onChange(event.target.checked ? [...rest, one] : rest)
            }}
          />
          {nameOf(one)}
        </label>
      ))}
      {error && (
        <p id={`${id}-error`} className="text-destructive text-sm">
          {error}
        </p>
      )}
    </fieldset>
  )
}
