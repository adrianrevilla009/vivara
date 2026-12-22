import { zodResolver } from '@hookform/resolvers/zod'
import { useMemo } from 'react'
import { useForm } from 'react-hook-form'
import { useTranslation } from 'react-i18next'
import { z } from 'zod'
import { ApiError } from '@/api/client'
import { regionOf } from '@/i18n/i18n'
import { useItems, useRegisterItem } from '@/api/items'
import { PageHeading } from '@/components/layout/page-heading'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Skeleton } from '@/components/ui/skeleton'

export function ItemsPage() {
  const { t } = useTranslation()
  return (
    <>
      <PageHeading title={t('items.title')} text={t('items.text')} />
      <div className="grid gap-6">
        <RegisterItem />
        <ItemList />
      </div>
    </>
  )
}

// The limits of the contract; the service has the last word.
const schema = z.object({
  name: z.string().trim().min(1, 'items.nameRequired').max(120, 'items.nameTooLong'),
})
type NameMessage = 'items.nameRequired' | 'items.nameTooLong'

function RegisterItem() {
  const { t } = useTranslation()
  const register = useRegisterItem()
  const form = useForm({ resolver: zodResolver(schema), defaultValues: { name: '' } })
  const invalid = form.formState.errors.name?.message as NameMessage | undefined
  const error = invalid ? t(invalid) : register.isError ? t(messageOf(register.error)) : undefined

  const submit = form.handleSubmit(async ({ name }) => {
    // Before the reset, which forgets the field.
    form.setFocus('name')
    try {
      await register.mutateAsync(name)
      form.reset()
    } catch {
      // `register.error` shows it; the text stays for another try.
    }
  })

  return (
    <Card>
      <CardContent>
        <form noValidate onSubmit={(event) => void submit(event)} className="grid gap-4">
          <h2 className="font-semibold">{t('items.new')}</h2>
          <div className="grid gap-2">
            <Label htmlFor="name">{t('items.name')}</Label>
            <div className="flex flex-col gap-3 sm:flex-row">
              <Input
                id="name"
                autoComplete="off"
                placeholder={t('items.namePlaceholder')}
                aria-invalid={error !== undefined}
                aria-describedby="name-message"
                {...form.register('name')}
              />
              <Button type="submit" disabled={register.isPending}>
                {register.isPending ? t('items.registering') : t('items.register')}
              </Button>
            </div>
            <p id="name-message" aria-live="polite" className="min-h-5 text-sm">
              {error ? (
                <span className="text-destructive">{error}</span>
              ) : (
                register.isSuccess && (
                  <span className="text-muted-foreground">
                    {t('items.registered', { name: register.variables })}
                  </span>
                )
              )}
            </p>
          </div>
        </form>
      </CardContent>
    </Card>
  )
}

function messageOf(error: Error) {
  if (!(error instanceof ApiError)) return 'problem.offline'
  return error.problem?.code === 'platform.validation-failed'
    ? 'problem.platform.validation-failed'
    : 'problem.unknown'
}

function ItemList() {
  const { t, i18n } = useTranslation()
  const items = useItems()
  const time = useMemo(
    () =>
      new Intl.DateTimeFormat(regionOf(i18n.language), { dateStyle: 'medium', timeStyle: 'short' }),
    [i18n.language],
  )

  if (items.isPending) {
    return (
      <div role="status" aria-label={t('common.loading')} className="grid gap-3">
        <Skeleton className="h-12" />
        <Skeleton className="h-12" />
        <Skeleton className="h-12" />
      </div>
    )
  }
  if (items.isError && !items.data) {
    return (
      <Card>
        <CardContent className="grid justify-items-start gap-4">
          <p role="alert">{t('items.loadFailed')}</p>
          <Button variant="outline" onClick={() => void items.refetch()}>
            {t('common.retry')}
          </Button>
        </CardContent>
      </Card>
    )
  }

  const rows = items.data.pages.flatMap((page) => page.items)
  return (
    <>
      <Card className="overflow-hidden">
        {rows.length === 0 ? (
          <p className="text-muted-foreground p-10 text-center">{t('items.empty')}</p>
        ) : (
          <table className="w-full text-sm">
            <caption className="sr-only">{t('items.text')}</caption>
            <thead className="bg-muted/60 text-muted-foreground text-left">
              <tr>
                <th scope="col" className="px-4 py-3 font-medium sm:px-6">
                  {t('items.name')}
                </th>
                <th scope="col" className="px-4 py-3 text-right font-medium sm:px-6">
                  {t('items.registeredAt')}
                </th>
              </tr>
            </thead>
            <tbody className="divide-y">
              {rows.map((item) => (
                <tr key={item.id}>
                  <td className="px-4 py-3 font-medium wrap-anywhere sm:px-6">{item.name}</td>
                  <td className="text-muted-foreground px-4 py-3 text-right whitespace-nowrap tabular-nums sm:px-6">
                    <time dateTime={item.registeredAt}>
                      {time.format(new Date(item.registeredAt))}
                    </time>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </Card>
      {items.isFetchNextPageError && (
        <p role="alert" className="text-destructive text-center text-sm">
          {t('items.moreFailed')}
        </p>
      )}
      {items.hasNextPage && (
        <Button
          variant="outline"
          className="justify-self-center"
          disabled={items.isFetchingNextPage}
          onClick={() => void items.fetchNextPage()}
        >
          {t('items.more')}
        </Button>
      )}
    </>
  )
}
