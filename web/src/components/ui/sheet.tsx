import { IconX } from '@tabler/icons-react'
import { Dialog } from 'radix-ui'
import type { ComponentProps, ReactNode } from 'react'
import { cn } from '@/lib/utils'

export const Sheet = Dialog.Root
export const SheetTrigger = Dialog.Trigger

/** A panel that slides over the page from the left. */
export function SheetContent({
  className,
  children,
  title,
  closeLabel,
  ...props
}: ComponentProps<typeof Dialog.Content> & { title: ReactNode; closeLabel: string }) {
  return (
    <Dialog.Portal>
      <Dialog.Overlay className="fixed inset-0 z-50 bg-black/50" />
      <Dialog.Content
        aria-describedby={undefined}
        className={cn(
          'bg-background rounded-r-xl fixed inset-y-0 left-0 z-50 flex w-72 max-w-[85vw] flex-col gap-4 border-r p-4 shadow-lg',
          className,
        )}
        {...props}
      >
        <Dialog.Title className="sr-only">{title}</Dialog.Title>
        {children}
        <Dialog.Close
          aria-label={closeLabel}
          className="hover:bg-accent focus-visible:ring-ring/60 absolute top-4 right-4 grid size-9 place-items-center rounded-full outline-none focus-visible:ring-[3px]"
        >
          <IconX aria-hidden className="size-5" />
        </Dialog.Close>
      </Dialog.Content>
    </Dialog.Portal>
  )
}
