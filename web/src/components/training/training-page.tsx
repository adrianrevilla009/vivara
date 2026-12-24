import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { NavLink } from 'react-router'
import { PageHeading } from '@/components/layout/page-heading'
import { cn } from '@/lib/utils'
import { useActive } from '@/tenancy/active'

const parts = [
  { to: '/training', label: 'training.nav.overview', staff: false },
  { to: '/training/wods', label: 'training.nav.wods', staff: false },
  { to: '/training/benchmarks', label: 'training.nav.benchmarks', staff: false },
  { to: '/training/records', label: 'training.nav.records', staff: false },
  { to: '/training/exercises', label: 'training.nav.exercises', staff: false },
  { to: '/training/timer', label: 'training.nav.timer', staff: false },
  { to: '/training/programs', label: 'training.nav.programs', staff: true },
] as const

/** Heading and the ways between the pages about training. */
export function TrainingPage({
  title,
  text,
  children,
}: {
  title: string
  text?: string
  children: ReactNode
}) {
  const { t } = useTranslation()
  const { may } = useActive()
  return (
    <>
      <PageHeading title={title} {...(text && { text })} />
      <nav aria-label={t('training.nav.label')} className="mb-6">
        <ul className="flex flex-wrap gap-2">
          {parts
            .filter(({ staff }) => !staff || may('training:manage'))
            .map(({ to, label }) => (
              <li key={to}>
                <NavLink
                  to={to}
                  end={to === '/training'}
                  className={({ isActive }) =>
                    cn(
                      'focus-visible:ring-ring/60 flex min-h-10 items-center rounded-full border px-4 text-sm font-medium outline-none focus-visible:ring-[3px]',
                      isActive
                        ? 'bg-primary text-primary-foreground border-transparent'
                        : 'bg-card hover:bg-accent hover:text-accent-foreground',
                    )
                  }
                >
                  {t(label)}
                </NavLink>
              </li>
            ))}
        </ul>
      </nav>
      <div className="grid grid-cols-1 gap-6">{children}</div>
    </>
  )
}
