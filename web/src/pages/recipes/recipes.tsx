import { IconPlus } from '@tabler/icons-react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { useRecipes } from '@/api/nutrition'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'

export function RecipesPage() {
  const { t } = useTranslation()
  const { nutrient } = useAmounts()
  const recipes = useRecipes()
  const all = recipes.data?.pages.flatMap((page) => page.items)
  return (
    <>
      <PageHeading title={t('recipes.title')} text={t('recipes.text')} />
      <div className="grid gap-4">
        <Button asChild className="justify-self-start">
          <Link to="/recipes/new">
            <IconPlus aria-hidden />
            {t('recipes.new')}
          </Link>
        </Button>
        {recipes.isPending && <Loading />}
        {recipes.isError && !all && (
          <LoadError error={recipes.error} retry={() => void recipes.refetch()} />
        )}
        {all?.length === 0 && (
          <Card>
            <p className="text-muted-foreground p-10 text-center">{t('recipes.empty')}</p>
          </Card>
        )}
        {all && all.length > 0 && (
          <Card>
            <ul className="divide-y">
              {all.map((recipe) => (
                <li key={recipe.id} className="flex items-center gap-3 px-5 py-4">
                  <div className="min-w-0 flex-1 wrap-anywhere">
                    <Link
                      to={`/recipes/${recipe.id}`}
                      className="focus-visible:ring-ring/60 rounded font-medium underline-offset-2 outline-none hover:underline focus-visible:ring-[3px]"
                    >
                      {recipe.name}
                    </Link>
                    {recipe.shared && (
                      <p className="text-muted-foreground text-sm">{t('recipes.shared')}</p>
                    )}
                  </div>
                  {recipe.perPortion.energyKcal !== undefined && (
                    <p className="text-right text-sm tabular-nums">
                      {nutrient('energyKcal', recipe.perPortion.energyKcal)}
                      <span className="text-muted-foreground block">{t('recipes.perPortion')}</span>
                    </p>
                  )}
                </li>
              ))}
            </ul>
          </Card>
        )}
        {all && <Problem error={recipes.error} />}
        {recipes.hasNextPage && (
          <Button
            variant="outline"
            className="justify-self-center"
            disabled={recipes.isFetchingNextPage}
            onClick={() => void recipes.fetchNextPage()}
          >
            {t('common.more')}
          </Button>
        )}
      </div>
    </>
  )
}
