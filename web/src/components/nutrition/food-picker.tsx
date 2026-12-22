import { IconBarcode, IconChevronRight } from '@tabler/icons-react'
import { useEffect, useId, useState } from 'react'
import { Trans, useTranslation } from 'react-i18next'
import type { Food } from '@/api/client'
import { isBarcode, useFoods } from '@/api/nutrition'
import { messageOf } from '@/api/problem'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { useAmounts } from '@/lib/amounts'
import { BarcodeCamera, canScan } from './barcode-camera'
import { NewFood } from './new-food'

const PAUSE = 300

/** Follows a value once it has rested, so that not every letter is a search. */
function useRested<T>(value: T): T {
  const [rested, setRested] = useState(value)
  useEffect(() => {
    const timer = setTimeout(() => {
      setRested(value)
    }, PAUSE)
    return () => {
      clearTimeout(timer)
    }
  }, [value])
  return rested
}

/** Finds a food by name, by typed or scanned barcode, or takes a new one. */
export function FoodPicker({ onPick }: { onPick: (food: Food) => void }) {
  const { t } = useTranslation()
  const id = useId()
  const [text, setText] = useState('')
  const [scanning, setScanning] = useState(false)
  const [creating, setCreating] = useState(false)
  const wanted = useRested(text.trim())
  const foods = useFoods(wanted)

  if (creating) {
    return (
      <NewFood
        {...(isBarcode(wanted) ? { barcode: wanted } : { name: wanted })}
        onAdded={onPick}
        onBack={() => {
          setCreating(false)
        }}
      />
    )
  }
  return (
    <div className="grid gap-4">
      <div className="grid gap-2">
        <Label htmlFor={id}>{t('foods.search')}</Label>
        <div className="flex gap-2">
          <Input
            id={id}
            type="search"
            autoComplete="off"
            enterKeyHint="search"
            maxLength={100}
            value={text}
            aria-describedby={`${id}-hint`}
            onChange={(event) => {
              setText(event.target.value)
            }}
          />
          {canScan() && !scanning && (
            <Button
              variant="outline"
              size="icon"
              aria-label={t('foods.scan')}
              onClick={() => {
                setScanning(true)
              }}
            >
              <IconBarcode aria-hidden />
            </Button>
          )}
        </div>
        <p id={`${id}-hint`} className="text-muted-foreground text-sm">
          {t('foods.hint')}
        </p>
      </div>
      {scanning && (
        <BarcodeCamera
          onCode={(code) => {
            setText(code)
            setScanning(false)
          }}
          onClose={() => {
            setScanning(false)
          }}
        />
      )}
      {foods.isError ? (
        <p role="alert" className="text-destructive text-sm">
          {t(messageOf(foods.error))}
        </p>
      ) : (
        foods.data && wanted.length > 1 && <Results foods={foods.data} onPick={onPick} />
      )}
      <div aria-live="polite" className="text-sm">
        {foods.isLoading && t('common.loading')}
        {!foods.isPlaceholderData &&
          foods.data?.length === 0 &&
          t(isBarcode(wanted) ? 'foods.noBarcode' : 'foods.none')}
      </div>
      {foods.data && !foods.isPlaceholderData && (
        <Button
          variant="outline"
          className="justify-self-start"
          onClick={() => {
            setScanning(false)
            setCreating(true)
          }}
        >
          {t('foods.create')}
        </Button>
      )}
      <Sources />
    </div>
  )
}

function Results({ foods, onPick }: { foods: Food[]; onPick: (food: Food) => void }) {
  const { t } = useTranslation()
  const { nutrient } = useAmounts()
  if (foods.length === 0) return null
  return (
    <ul aria-label={t('foods.results')} className="divide-y rounded-lg border">
      {foods.map((food) => (
        <li key={food.id}>
          <button
            type="button"
            className="hover:bg-accent focus-visible:ring-ring/60 flex w-full items-center gap-3 rounded-lg px-4 py-3 text-left outline-none focus-visible:ring-[3px]"
            onClick={() => {
              onPick(food)
            }}
          >
            <span className="min-w-0 flex-1 wrap-anywhere">
              <span className="block font-medium">{food.name}</span>
              <span className="text-muted-foreground block text-sm">
                {[food.brand, t(`foods.source.${food.origin.source}`)].filter(Boolean).join(' · ')}
              </span>
            </span>
            <span className="text-right text-sm tabular-nums">
              {nutrient('energyKcal', food.nutrition.energyKcal)}
              <span className="text-muted-foreground block">
                {t('foods.per', { unit: food.basis.toLowerCase() })}
              </span>
            </span>
            <IconChevronRight aria-hidden className="text-muted-foreground size-4 shrink-0" />
          </button>
        </li>
      ))}
    </ul>
  )
}

/** The licence of Open Food Facts asks for this wherever its data is shown. */
function Sources() {
  const link = 'underline underline-offset-2'
  const away = { target: '_blank', rel: 'noreferrer', className: link }
  return (
    <p className="text-muted-foreground text-xs">
      <Trans
        i18nKey="foods.sources"
        components={{
          usda: <a href="https://fdc.nal.usda.gov/" {...away} />,
          off: <a href="https://world.openfoodfacts.org/" {...away} />,
          odbl: <a href="https://opendatacommons.org/licenses/odbl/1-0/" {...away} />,
        }}
      />
    </p>
  )
}
