import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useCreditsOf, useGiveCredits } from '@/api/billing'
import type { Member } from '@/api/client'
import { CreditsCard } from '@/components/billing/credits'
import { FormCard } from '@/components/booking/form-card'
import { PersonPicker } from '@/components/booking/person-picker'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading } from '@/components/load-error'
import { AmountField } from '@/components/nutrition/field'
import { wholeNumber } from '@/lib/whole'
import { useActive } from '@/tenancy/active'

type Person = Pick<Member, 'personId' | 'name' | 'email'>

/** For the front desk: what somebody has, and credits for cash or as a gift. */
export function GiveCreditsPage() {
  const { t } = useTranslation()
  const { may } = useActive()
  const [person, setPerson] = useState<Person>()
  if (!may('credits:manage')) {
    return <PageHeading title={t('give.title')} text={t('problem.forbidden')} />
  }
  return (
    <>
      <PageHeading title={t('give.title')} text={t('give.text')} />
      <div className="grid max-w-3xl gap-6">
        <PersonPicker label={t('give.person')} onPick={setPerson} />
        {person && <Account key={person.personId} person={person} />}
      </div>
    </>
  )
}

function Account({ person }: { person: Person }) {
  const { t } = useTranslation()
  const credits = useCreditsOf(person.personId)
  const give = useGiveCredits(person.personId)
  const [amount, setAmount] = useState('')
  const [days, setDays] = useState('90')
  const [checked, setChecked] = useState(false)
  const count = wholeNumber(amount, 1, 500)
  const validDays = wholeNumber(days, 1, 730)
  const name = person.name ?? person.email
  const wrong = (most: number) => t('setup.between', { least: 1, most })
  if (credits.isPending) return <Loading />
  if (!credits.data) {
    return <LoadError error={credits.error} retry={() => void credits.refetch()} />
  }
  return (
    <>
      <CreditsCard title={t('credits.of', { name })} credits={credits.data} />
      <FormCard
        title={t('give.to', { name })}
        action={t('give.action')}
        sending={give}
        onSubmit={() => {
          setChecked(true)
          if (count === undefined || validDays === undefined) return
          give.mutate(
            { credits: count, validDays },
            {
              onSuccess: () => {
                setAmount('')
                setChecked(false)
              },
            },
          )
        }}
      >
        <div className="grid grid-cols-2 gap-4">
          <AmountField
            label={t('give.credits')}
            value={amount}
            error={checked && count === undefined ? wrong(500) : undefined}
            onChange={(event) => {
              setAmount(event.target.value)
            }}
          />
          <AmountField
            label={t('give.days')}
            value={days}
            error={checked && validDays === undefined ? wrong(730) : undefined}
            onChange={(event) => {
              setDays(event.target.value)
            }}
          />
        </div>
      </FormCard>
    </>
  )
}
