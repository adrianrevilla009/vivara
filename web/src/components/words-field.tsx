import { useId, type ComponentProps } from 'react'
import { Label } from '@/components/ui/label'
import { cn } from '@/lib/utils'

/** Several lines of text with their label. */
export function WordsField({
  label,
  className,
  ...area
}: { label: string } & ComponentProps<'textarea'>) {
  const id = useId()
  return (
    <div className={cn('grid content-start gap-2', className)}>
      <Label htmlFor={id}>{label}</Label>
      <textarea
        id={id}
        rows={3}
        className="border-input bg-card focus-visible:border-ring focus-visible:ring-ring/60 w-full rounded-xl border px-4 py-2.5 text-sm outline-none focus-visible:ring-[3px] disabled:opacity-60"
        {...area}
      />
    </div>
  )
}
