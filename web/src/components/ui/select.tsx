import type { ComponentProps } from 'react'
import { cn } from '@/lib/utils'

/** The browser's own select: it works with every keyboard, screen reader and phone. */
export function Select({ className, ...props }: ComponentProps<'select'>) {
  return (
    <select
      data-slot="select"
      className={cn(
        'border-input bg-card h-10 min-w-0 rounded-full border px-3 text-base outline-none disabled:opacity-60 md:text-sm',
        'focus-visible:border-ring focus-visible:ring-ring/50 focus-visible:ring-[3px]',
        className,
      )}
      {...props}
    />
  )
}
