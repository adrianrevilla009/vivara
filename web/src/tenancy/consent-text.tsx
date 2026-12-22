import { useId } from 'react'
import { useTranslation } from 'react-i18next'
import type { Consent } from '@/api/client'

export function ConsentText({
  consent,
  checked,
  disabled,
  onChange,
}: {
  consent: Consent
  checked: boolean
  disabled?: boolean
  onChange: (checked: boolean) => void
}) {
  const { t } = useTranslation()
  const id = useId()
  return (
    <div className="flex items-start gap-3">
      <input
        type="checkbox"
        id={id}
        checked={checked}
        disabled={disabled}
        required={consent.required}
        aria-describedby={`${id}-text`}
        className="accent-primary mt-0.5 size-5 shrink-0"
        onChange={(event) => {
          onChange(event.target.checked)
        }}
      />
      <div className="grid gap-1">
        <label htmlFor={id} className="font-medium">
          {t(`consents.${consent.purpose}.title`)}{' '}
          <span className="text-muted-foreground text-sm font-normal">
            {t(consent.required ? 'consents.required' : 'consents.optional')}
          </span>
        </label>
        <p id={`${id}-text`} className="text-muted-foreground text-sm">
          {t(`consents.${consent.purpose}.text`)}
        </p>
      </div>
    </div>
  )
}
