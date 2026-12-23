import { IconArrowRight, IconCalendarEvent, IconNotebook, IconPackage } from '@tabler/icons-react'
import { useTranslation } from 'react-i18next'
import { useAuth } from 'react-oidc-context'
import { Link } from 'react-router'
import { PageHeading } from '@/components/layout/page-heading'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'

export function HomePage() {
  const { t } = useTranslation()
  const { user } = useAuth()
  const name = user?.profile.given_name ?? user?.profile.preferred_username ?? ''
  return (
    <>
      <PageHeading title={t('home.title', { name })} text={t('home.text')} />
      <div className="grid gap-4 sm:grid-cols-2">
        <Card>
          <CardContent className="grid gap-4">
            <span className="bg-accent text-accent-foreground grid size-11 place-items-center rounded-lg">
              <IconCalendarEvent aria-hidden className="size-6" />
            </span>
            <div className="grid gap-1">
              <h2 className="font-semibold">{t('home.classes')}</h2>
              <p className="text-muted-foreground text-sm">{t('home.classesText')}</p>
            </div>
            <Button asChild className="justify-self-start">
              <Link to="/timetable">
                {t('home.openTimetable')}
                <IconArrowRight aria-hidden />
              </Link>
            </Button>
          </CardContent>
        </Card>
        <Card>
          <CardContent className="grid gap-4">
            <span className="bg-accent text-accent-foreground grid size-11 place-items-center rounded-lg">
              <IconNotebook aria-hidden className="size-6" />
            </span>
            <div className="grid gap-1">
              <h2 className="font-semibold">{t('home.diary')}</h2>
              <p className="text-muted-foreground text-sm">{t('home.diaryText')}</p>
            </div>
            <Button asChild className="justify-self-start">
              <Link to="/diary">
                {t('home.openDiary')}
                <IconArrowRight aria-hidden />
              </Link>
            </Button>
          </CardContent>
        </Card>
        <Card>
          <CardContent className="grid gap-4">
            <span className="bg-accent text-accent-foreground grid size-11 place-items-center rounded-lg">
              <IconPackage aria-hidden className="size-6" />
            </span>
            <div className="grid gap-1">
              <h2 className="font-semibold">{t('home.items')}</h2>
              <p className="text-muted-foreground text-sm">{t('home.itemsText')}</p>
            </div>
            <Button asChild variant="outline" className="justify-self-start">
              <Link to="/items">
                {t('home.open')}
                <IconArrowRight aria-hidden />
              </Link>
            </Button>
          </CardContent>
        </Card>
      </div>
    </>
  )
}
