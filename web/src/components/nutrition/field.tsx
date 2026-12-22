import { useId, type ComponentProps } from 'react'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Select } from '@/components/ui/select'
import { cn } from '@/lib/utils'

/** Leads to the first field that is wrong, once the page shows which one that is. */
export function focusWrong(form: Element) {
  requestAnimationFrame(() => {
    form.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus()
  })
}

/** An input with its label and, when something is wrong, the reason. */
export function Field({
  label,
  error,
  className,
  ...input
}: { label: string; error?: string | undefined } & ComponentProps<'input'>) {
  const id = useId()
  return (
    <div className={cn('grid content-start gap-2', className)}>
      <Label htmlFor={id}>{label}</Label>
      <Input
        id={id}
        autoComplete="off"
        aria-invalid={error !== undefined}
        aria-describedby={error ? `${id}-error` : undefined}
        {...input}
      />
      {error && (
        <p id={`${id}-error`} className="text-destructive text-sm">
          {error}
        </p>
      )}
    </div>
  )
}

export const AmountField = (props: ComponentProps<typeof Field>) => (
  <Field inputMode="decimal" {...props} />
)

export function Choice({
  label,
  className,
  ...select
}: { label: string } & ComponentProps<'select'>) {
  const id = useId()
  return (
    <div className={cn('grid content-start gap-2', className)}>
      <Label htmlFor={id}>{label}</Label>
      <Select id={id} className="w-full" {...select} />
    </div>
  )
}
