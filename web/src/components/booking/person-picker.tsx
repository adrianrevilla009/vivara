import { useDeferredValue, useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Member } from '@/api/client'
import { useMemberSearch } from '@/api/tenant'
import { Problem } from '@/components/load-error'
import { Field } from '@/components/nutrition/field'
import { Button } from '@/components/ui/button'

/** Finds one of the tenant's people by a part of their name or address. */
export function PersonPicker({
  label,
  disabled,
  onPick,
}: {
  label: string
  disabled?: boolean
  onPick: (person: Pick<Member, 'personId' | 'name' | 'email'>) => void
}) {
  const { t } = useTranslation()
  const [text, setText] = useState('')
  const wanted = useDeferredValue(text.trim())
  const found = useMemberSearch(wanted)
  const people = wanted.length < 2 ? undefined : found.data
  return (
    <div className="grid gap-2">
      <Field
        type="search"
        label={label}
        value={text}
        onChange={(event) => {
          setText(event.target.value)
        }}
      />
      <Problem error={found.error} />
      <p role="status" className="text-muted-foreground text-sm empty:hidden">
        {people?.length === 0 && t('people.none')}
      </p>
      {people && people.length > 0 && (
        <ul className="grid gap-1" aria-label={t('people.found')}>
          {people.map((person) => (
            <li key={person.personId}>
              <Button
                variant="outline"
                className="h-auto w-full justify-start rounded-xl py-2 text-left whitespace-normal"
                disabled={disabled}
                onClick={() => {
                  onPick(person)
                  setText('')
                }}
              >
                <span className="grid min-w-0 wrap-anywhere">
                  {person.name ?? person.email}
                  {person.name && (
                    <span className="text-muted-foreground font-normal">{person.email}</span>
                  )}
                </span>
              </Button>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
