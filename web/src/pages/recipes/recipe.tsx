import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useParams } from 'react-router'
import { useRecipe, useRemoveRecipe } from '@/api/nutrition'
import { messageOf } from '@/api/problem'
import { ConfirmButton } from '@/components/confirm-button'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { MOST_AMOUNT } from '@/components/nutrition/amount-form'
import { Facts } from '@/components/nutrition/facts'
import { AmountField } from '@/components/nutrition/field'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { parseAmount, typedAmount, useAmounts } from '@/lib/amounts'
import { useActive } from '@/tenancy/active'

export function RecipePage() {
  const { id = '' } = useParams()
  const { t } = useTranslation()
  const { plain } = useAmounts()
  const { may } = useActive()
  const navigate = useNavigate()
  const remove = useRemoveRecipe()
  const [text, setText] = useState<string>()
  const wanted = text === undefined ? undefined : parseAmount(text)
  const valid = text === undefined || (!!wanted && wanted <= MOST_AMOUNT)
  const found = useRecipe(id)
  const scaled = useRecipe(id, valid ? wanted : undefined)

  if (found.isPending) return <Loading />
  if (!found.data) {
    return (
      <>
        <PageHeading title={t('recipes.title')} />
        <LoadError error={found.error} retry={() => void found.refetch()} />
      </>
    )
  }
  const { recipe } = found.data
  return (
    <>
      <PageHeading title={recipe.name} {...(recipe.shared && { text: t('recipes.shared') })} />
      <Card className="max-w-2xl">
        <CardContent className="grid gap-6">
          <section className="grid gap-2">
            <h2 className="font-semibold">{t('recipes.onePortion')}</h2>
            <Facts label={t('recipes.onePortion')} of={recipe.perPortion} />
            <p className="text-muted-foreground text-sm">{t('recipes.partial')}</p>
          </section>
          <section className="grid gap-3">
            <h2 className="font-semibold">{t('recipes.ingredients')}</h2>
            <AmountField
              label={t('recipes.cookFor')}
              className="max-w-40"
              value={text ?? typedAmount(recipe.portions)}
              error={!valid ? t('form.number') : undefined}
              onChange={(event) => {
                setText(event.target.value)
              }}
            />
            <Problem error={scaled.error} />
            {scaled.isPending && <Loading />}
            <ul className="divide-y empty:hidden">
              {scaled.data?.ingredients.map((food, position) => (
                // The same food may come twice, and the order never changes.
                <li key={position} className="flex gap-3 py-2">
                  <span className="min-w-0 flex-1 wrap-anywhere">
                    {food.name}
                    {food.brand && (
                      <span className="text-muted-foreground text-sm">{` · ${food.brand}`}</span>
                    )}
                  </span>
                  <span className="tabular-nums">
                    {`${plain(food.amount)} ${food.measure.toLowerCase()}`}
                  </span>
                </li>
              ))}
            </ul>
          </section>
          <div className="flex flex-wrap gap-3">
            <Button asChild variant="outline">
              <Link to="/recipes">{t('recipes.all')}</Link>
            </Button>
            {(recipe.shared ? may('foods:manage') : recipe.mine) && (
              <ConfirmButton
                label={t('recipes.remove')}
                question={t('recipes.removeQuestion', { name: recipe.name })}
                disabled={remove.isPending}
                onConfirm={() => {
                  remove.mutate(id, { onSuccess: () => void navigate('/recipes') })
                }}
              >
                {t('form.remove')}
              </ConfirmButton>
            )}
          </div>
          {remove.error && (
            <p role="alert" className="text-destructive text-sm">
              {t(messageOf(remove.error))}
            </p>
          )}
        </CardContent>
      </Card>
    </>
  )
}
