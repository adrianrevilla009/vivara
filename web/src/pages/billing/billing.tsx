import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router'
import {
  useAccount,
  useAddProduct,
  useArchiveProduct,
  useChoosePlan,
  useEndPlan,
  useOnboard,
  usePlatformPlan,
  usePurchases,
  useReconcile,
  useRefund,
  useShop,
} from '@/api/billing'
import type { Plan, Product } from '@/api/client'
import { useNames } from '@/api/tenant'
import { Invoices } from '@/components/billing/invoices'
import { useOffer } from '@/components/billing/offer'
import { FormCard } from '@/components/booking/form-card'
import { ConfirmButton } from '@/components/confirm-button'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { AmountField, Choice, Field } from '@/components/nutrition/field'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { parseAmount, useAmounts } from '@/lib/amounts'
import { formatDate } from '@/lib/times'
import { wholeNumber } from '@/lib/whole'
import { useActive } from '@/tenancy/active'

/** For admins: how the centre is paid, what it sells, and what it pays for Vivara. */
export function BillingPage() {
  const { t } = useTranslation()
  const { may } = useActive()
  if (!may('billing:manage')) {
    return <PageHeading title={t('billing.title')} text={t('problem.forbidden')} />
  }
  return (
    <>
      <PageHeading title={t('billing.title')} text={t('billing.text')} />
      <div className="grid max-w-3xl gap-6">
        <Account />
        <Products />
        <NewProduct />
        <Purchases />
        <Books />
        <OurPlan />
      </div>
    </>
  )
}

function Account() {
  const { t } = useTranslation()
  const [search] = useSearchParams()
  const account = useAccount(search.get('account') === 'done')
  const onboard = useOnboard()
  if (account.isPending) return <Loading />
  if (!account.data) {
    return <LoadError error={account.error} retry={() => void account.refetch()} />
  }
  return (
    <Card>
      <CardContent className="grid justify-items-start gap-3">
        <h2 className="font-semibold">{t('billing.account')}</h2>
        <p role="status" className="text-sm">
          {t(`billing.state.${account.data}`)}
        </p>
        <Button
          variant={account.data === 'READY' ? 'outline' : 'default'}
          disabled={onboard.isPending}
          onClick={() => {
            onboard.mutate()
          }}
        >
          {t(`billing.onboard.${account.data}`)}
        </Button>
        <Problem error={onboard.error} />
      </CardContent>
    </Card>
  )
}

function Products() {
  const { t } = useTranslation()
  const { gives, costs } = useOffer()
  const shop = useShop()
  const archive = useArchiveProduct()
  if (shop.isPending) return <Loading />
  if (!shop.data) return <LoadError error={shop.error} retry={() => void shop.refetch()} />
  return (
    <section aria-label={t('billing.products')} className="grid gap-3">
      <h2 className="font-semibold">{t('billing.products')}</h2>
      <Problem error={archive.error} />
      <Card>
        {shop.data.items.length === 0 && (
          <p className="text-muted-foreground p-5 text-sm">{t('billing.noProducts')}</p>
        )}
        <ul className="divide-y">
          {shop.data.items.map(({ id, name, cents, offer }) => (
            <li key={id} className="flex flex-wrap items-center gap-3 px-5 py-3">
              <span className="grid min-w-40 flex-1">
                <span className="font-medium wrap-anywhere">{name}</span>
                <span className="text-muted-foreground text-sm">
                  {costs(cents, offer)} · {gives(offer)}
                </span>
              </span>
              <ConfirmButton
                label={t('billing.archiveName', { name })}
                question={t('billing.archiveQuestion', { name })}
                disabled={archive.isPending}
                onConfirm={() => {
                  archive.mutate(id)
                }}
              >
                {t('billing.archive')}
              </ConfirmButton>
            </li>
          ))}
        </ul>
      </Card>
    </section>
  )
}

/** Whole cents between the limits of the contract; undefined when it is no such price. */
function priceIn(text: string): number | undefined {
  const cents = (parseAmount(text) ?? 0) * 100
  const whole = Math.round(cents)
  return Math.abs(cents - whole) < 1e-6 && whole >= 50 && whole <= 1_000_000 ? whole : undefined
}

const KINDS = ['PACK', 'MEMBERSHIP', 'UNLIMITED'] as const
type Kind = (typeof KINDS)[number]

function NewProduct() {
  const { t } = useTranslation()
  const { money } = useAmounts()
  const add = useAddProduct()
  const [name, setName] = useState('')
  const [kind, setKind] = useState<Kind>('PACK')
  const [price, setPrice] = useState('')
  const [amount, setAmount] = useState('10')
  const [days, setDays] = useState('90')
  const [checked, setChecked] = useState(false)
  const cents = priceIn(price)
  const credits = kind === 'UNLIMITED' ? null : wholeNumber(amount, 1, 500)
  const validDays = kind === 'PACK' ? wholeNumber(days, 1, 730) : null
  const offer = (): Product['offer'] | undefined =>
    credits === undefined || validDays === undefined
      ? undefined
      : { kind: kind === 'PACK' ? 'PACK' : 'MEMBERSHIP', credits, validDays }
  const between = (most: number) => t('setup.between', { least: 1, most })
  return (
    <FormCard
      title={t('billing.newProduct')}
      action={t('setup.add')}
      sending={add}
      onSubmit={() => {
        setChecked(true)
        const gives = offer()
        if (!name.trim() || cents === undefined || !gives) return
        add.mutate(
          { name: name.trim(), cents, offer: gives },
          {
            onSuccess: () => {
              setName('')
              setPrice('')
              setChecked(false)
            },
          },
        )
      }}
    >
      <div className="grid gap-4 sm:grid-cols-2">
        <Field
          label={t('billing.productName')}
          maxLength={80}
          value={name}
          error={checked && !name.trim() ? t('form.required') : undefined}
          onChange={(event) => {
            setName(event.target.value)
          }}
        />
        <Choice
          label={t('billing.kind')}
          value={kind}
          onChange={(event) => {
            setKind(event.target.value as Kind)
          }}
        >
          {KINDS.map((one) => (
            <option key={one} value={one}>
              {t(`billing.kinds.${one}`)}
            </option>
          ))}
        </Choice>
        <AmountField
          label={t(kind === 'PACK' ? 'billing.price' : 'billing.monthlyPrice')}
          value={price}
          error={
            checked && cents === undefined
              ? t('billing.priceWrong', { least: money(50), most: money(1_000_000) })
              : undefined
          }
          onChange={(event) => {
            setPrice(event.target.value)
          }}
        />
        {kind !== 'UNLIMITED' && (
          <AmountField
            label={t(kind === 'PACK' ? 'give.credits' : 'billing.monthlyCredits')}
            value={amount}
            error={checked && credits === undefined ? between(500) : undefined}
            onChange={(event) => {
              setAmount(event.target.value)
            }}
          />
        )}
        {kind === 'PACK' && (
          <AmountField
            label={t('give.days')}
            value={days}
            error={checked && validDays === undefined ? between(730) : undefined}
            onChange={(event) => {
              setDays(event.target.value)
            }}
          />
        )}
      </div>
    </FormCard>
  )
}

function Purchases() {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const { costs } = useOffer()
  const purchases = usePurchases()
  const refund = useRefund()
  const rows = purchases.data?.pages.flatMap((page) => page.items) ?? []
  const names = useNames(rows.map(({ personId }) => personId))
  if (purchases.isPending) return <Loading />
  if (!purchases.data) {
    return <LoadError error={purchases.error} retry={() => void purchases.refetch()} />
  }
  return (
    <section aria-label={t('billing.purchases')} className="grid gap-3">
      <h2 className="font-semibold">{t('billing.purchases')}</h2>
      <Problem error={refund.error ?? names.error} />
      <Card>
        {rows.length === 0 && (
          <p className="text-muted-foreground p-5 text-sm">{t('billing.noPurchases')}</p>
        )}
        <ul className="divide-y">
          {rows.map(({ id, personId, name, cents, offer, at, state, refundable }) => {
            const who = names.data?.get(personId) ?? t('classList.unknown')
            return (
              <li key={id} className="flex flex-wrap items-center gap-3 px-5 py-3">
                <span className="grid min-w-40 flex-1">
                  <span className="font-medium wrap-anywhere">{who}</span>
                  <span className="text-muted-foreground text-sm wrap-anywhere">
                    {name} · {formatDate(at, region)}
                  </span>
                </span>
                <span className="text-sm tabular-nums">
                  {costs(cents, offer)}
                  {state === 'REFUNDED' && ` · ${t('billing.refunded')}`}
                </span>
                {refundable && (
                  <ConfirmButton
                    label={t('billing.refundName', { name, who })}
                    question={t('billing.refundQuestion', { price: costs(cents, offer), who })}
                    disabled={refund.isPending}
                    onConfirm={() => {
                      refund.mutate(id)
                    }}
                  >
                    {t('billing.refund')}
                  </ConfirmButton>
                )}
              </li>
            )
          })}
        </ul>
      </Card>
      {purchases.hasNextPage && (
        <Button
          variant="outline"
          className="justify-self-center"
          disabled={purchases.isFetchingNextPage}
          onClick={() => void purchases.fetchNextPage()}
        >
          {t('common.more')}
        </Button>
      )}
    </section>
  )
}

const DAYS = 31

function Books() {
  const { t } = useTranslation()
  const { money } = useAmounts()
  const reconcile = useReconcile()
  const report = reconcile.data
  return (
    <Card>
      <CardContent className="grid justify-items-start gap-3">
        <h2 className="font-semibold">{t('books.title')}</h2>
        <p className="text-muted-foreground text-sm">{t('books.text', { count: DAYS })}</p>
        <Button
          variant="outline"
          disabled={reconcile.isPending}
          onClick={() => {
            reconcile.mutate(DAYS)
          }}
        >
          {t('books.action')}
        </Button>
        <Problem error={reconcile.error} />
        <div role="status" className="grid gap-1 text-sm empty:hidden">
          {report && (
            <>
              <p>
                {t('books.seen', { count: report.invoices, total: money(report.cents) })}{' '}
                {report.repaired > 0 && t('books.repaired', { count: report.repaired })}
              </p>
              {report.findings.length === 0 && <p className="font-semibold">{t('books.agree')}</p>}
              <ul className="grid gap-1">
                {report.findings.map(({ invoice, difference }) => (
                  <li key={invoice} className="text-destructive wrap-anywhere">
                    {invoice}: {t(`books.${difference}`)}
                  </li>
                ))}
              </ul>
            </>
          )}
        </div>
      </CardContent>
    </Card>
  )
}

function OurPlan() {
  const { t } = useTranslation()
  const { region, money } = useAmounts()
  const [search] = useSearchParams()
  const view = usePlatformPlan(search.get('paid') === 'yes')
  const choose = useChoosePlan()
  const end = useEndPlan()
  if (view.isPending) return <Loading />
  if (!view.data) return <LoadError error={view.error} retry={() => void view.refetch()} />
  const { plan, status, ending, periodEnd, plans, invoices } = view.data
  const date = periodEnd ? formatDate(periodEnd, region) : ''
  const name = (one: string) => t(`root.plans.${one as Plan}`)
  const paying = status === 'ACTIVE' || status === 'PAST_DUE'
  return (
    <>
      <section aria-label={t('ourPlan.title')} className="grid gap-3">
        <h2 className="font-semibold">{t('ourPlan.title')}</h2>
        <p role="status" className="text-sm">
          {t('ourPlan.now', { plan: name(plan) })} {status === 'PAST_DUE' && t('shop.pastDue')}
          {status === 'ACTIVE' && t(ending ? 'shop.endsOn' : 'shop.renewsOn', { date })}
        </p>
        <Problem error={choose.error ?? end.error} />
        <ul className="grid gap-4 sm:grid-cols-2">
          {plans
            .filter((one) => one.cents > 0)
            .map((one) => (
              <li key={one.name}>
                <Card>
                  <div className="grid justify-items-start gap-3 p-5">
                    <h3 className="font-medium">{name(one.name)}</h3>
                    <p className="text-xl font-semibold tabular-nums">
                      {t('offer.perMonth', { price: money(one.cents) })}
                    </p>
                    {one.name === plan && paying ? (
                      <p className="text-muted-foreground text-sm">{t('ourPlan.current')}</p>
                    ) : (
                      <ConfirmButton
                        label={t('ourPlan.chooseName', { plan: name(one.name) })}
                        question={t(paying ? 'ourPlan.changeQuestion' : 'ourPlan.tryQuestion', {
                          plan: name(one.name),
                        })}
                        disabled={choose.isPending}
                        onConfirm={() => {
                          end.reset()
                          choose.mutate(one.name as Plan)
                        }}
                      >
                        {t('ourPlan.choose')}
                      </ConfirmButton>
                    )}
                  </div>
                </Card>
              </li>
            ))}
        </ul>
        {paying && !ending && (
          <div>
            <ConfirmButton
              label={t('ourPlan.end')}
              question={t('ourPlan.endQuestion', { date })}
              disabled={end.isPending}
              onConfirm={() => {
                choose.reset()
                end.mutate()
              }}
            >
              {t('ourPlan.end')}
            </ConfirmButton>
          </div>
        )}
      </section>
      <Invoices invoices={invoices} />
    </>
  )
}
