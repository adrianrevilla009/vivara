import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router'
import {
  useBuy,
  useEndMembership,
  useMyCredits,
  useMyInvoices,
  useMyMemberships,
  useShop,
} from '@/api/billing'
import { CreditsCard } from '@/components/billing/credits'
import { Invoices } from '@/components/billing/invoices'
import { useOffer } from '@/components/billing/offer'
import { ConfirmButton } from '@/components/confirm-button'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatDate } from '@/lib/times'

/** What the person has, what they can buy, and what they paid. */
export function ShopPage() {
  const { t } = useTranslation()
  const [search] = useSearchParams()
  const paid = search.get('paid') === 'yes'
  const credits = useMyCredits(paid)
  const invoices = useMyInvoices()
  return (
    <>
      <PageHeading title={t('shop.title')} text={t('shop.text')} />
      <div className="grid max-w-3xl gap-6">
        {paid && (
          <p role="status" className="font-medium">
            {t('shop.paid')}
          </p>
        )}
        {credits.isPending && <Loading />}
        {credits.isError && !credits.data && (
          <LoadError error={credits.error} retry={() => void credits.refetch()} />
        )}
        {credits.data && <CreditsCard title={t('credits.mine')} credits={credits.data} />}
        <Memberships arriving={paid} />
        <Products />
        <Problem error={invoices.error} />
        {invoices.data && <Invoices invoices={invoices.data} />}
      </div>
    </>
  )
}

function Memberships({ arriving }: { arriving: boolean }) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const memberships = useMyMemberships(arriving)
  const end = useEndMembership()
  const current = (memberships.data ?? []).filter(({ status }) => status !== 'ENDED')
  if (memberships.error) return <Problem error={memberships.error} />
  if (current.length === 0) return null
  return (
    <section aria-label={t('shop.memberships')} className="grid gap-3">
      <h2 className="font-semibold">{t('shop.memberships')}</h2>
      <Problem error={end.error} />
      <Card>
        <ul className="divide-y">
          {current.map(({ id, name, status, ending, periodEnd }) => {
            const date = periodEnd ? formatDate(periodEnd, region) : ''
            return (
              <li key={id} className="flex flex-wrap items-center gap-3 px-5 py-3">
                <span className="grid min-w-40 flex-1">
                  <span className="font-medium wrap-anywhere">{name}</span>
                  <span className="text-muted-foreground text-sm">
                    {status === 'PAST_DUE'
                      ? t('shop.pastDue')
                      : t(ending ? 'shop.endsOn' : 'shop.renewsOn', { date })}
                  </span>
                </span>
                {!ending && (
                  <ConfirmButton
                    label={t('shop.endName', { name })}
                    question={t('shop.endQuestion', { name, date })}
                    disabled={end.isPending}
                    onConfirm={() => {
                      end.mutate(id)
                    }}
                  >
                    {t('shop.end')}
                  </ConfirmButton>
                )}
              </li>
            )
          })}
        </ul>
      </Card>
    </section>
  )
}

function Products() {
  const { t } = useTranslation()
  const { gives, costs } = useOffer()
  const shop = useShop()
  const buy = useBuy()
  if (shop.isPending) return <Loading />
  if (!shop.data) return <LoadError error={shop.error} retry={() => void shop.refetch()} />
  const { open, items } = shop.data
  return (
    <section aria-label={t('shop.buy')} className="grid gap-3">
      <h2 className="font-semibold">{t('shop.buy')}</h2>
      <p className="text-muted-foreground text-sm">
        {t(items.length === 0 ? 'shop.empty' : open ? 'shop.provider' : 'shop.closed')}
      </p>
      <Problem error={buy.error} />
      <ul className="grid gap-4 sm:grid-cols-2">
        {items.map(({ id, name, cents, offer }) => (
          <li key={id}>
            <Card className="h-full">
              <div className="grid h-full content-between gap-4 p-5">
                <div className="grid gap-1">
                  <h3 className="font-medium wrap-anywhere">{name}</h3>
                  <p className="text-xl font-semibold tabular-nums">{costs(cents, offer)}</p>
                  <p className="text-muted-foreground text-sm">{gives(offer)}</p>
                </div>
                {open && (
                  <Button
                    className="justify-self-start"
                    aria-label={t('shop.payName', { name })}
                    disabled={buy.isPending}
                    onClick={() => {
                      buy.mutate(id)
                    }}
                  >
                    {t('shop.pay')}
                  </Button>
                )}
              </div>
            </Card>
          </li>
        ))}
      </ul>
    </section>
  )
}
