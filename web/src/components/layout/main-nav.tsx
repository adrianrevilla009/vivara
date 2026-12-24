import {
  IconBarbell,
  IconCalendarCog,
  IconCalendarEvent,
  IconCalendarWeek,
  IconChartBar,
  IconChefHat,
  IconCoins,
  IconHome,
  IconMessages,
  IconNotebook,
  IconPackage,
  IconPlugConnected,
  IconReceiptEuro,
  IconRulerMeasure,
  IconShoppingBag,
  IconTarget,
  IconTicket,
  IconUsers,
  IconVideo,
} from '@tabler/icons-react'
import { useTranslation } from 'react-i18next'
import { NavLink } from 'react-router'
import { cn } from '@/lib/utils'
import { useUnread } from '@/api/chat'
import { useActive } from '@/tenancy/active'

const links = [
  { to: '/', label: 'nav.home', icon: IconHome, needs: undefined },
  { to: '/calendar', label: 'nav.calendar', icon: IconCalendarWeek, needs: undefined },
  { to: '/timetable', label: 'nav.timetable', icon: IconCalendarEvent, needs: undefined },
  { to: '/bookings', label: 'nav.bookings', icon: IconTicket, needs: undefined },
  { to: '/appointments', label: 'nav.appointments', icon: IconVideo, needs: undefined },
  { to: '/messages', label: 'nav.messages', icon: IconMessages, needs: undefined },
  { to: '/shop', label: 'nav.shop', icon: IconShoppingBag, needs: undefined },
  { to: '/diary', label: 'nav.diary', icon: IconNotebook, needs: undefined },
  { to: '/recipes', label: 'nav.recipes', icon: IconChefHat, needs: undefined },
  { to: '/targets', label: 'nav.targets', icon: IconTarget, needs: undefined },
  { to: '/trends', label: 'nav.trends', icon: IconChartBar, needs: undefined },
  { to: '/training', label: 'nav.training', icon: IconBarbell, needs: undefined },
  { to: '/figures', label: 'nav.figures', icon: IconRulerMeasure, needs: undefined },
  { to: '/items', label: 'nav.items', icon: IconPackage, needs: undefined },
  { to: '/planning', label: 'nav.planning', icon: IconCalendarCog, needs: 'classes:manage' },
  { to: '/members', label: 'nav.members', icon: IconUsers, needs: 'members:read' },
  { to: '/credits', label: 'nav.credits', icon: IconCoins, needs: 'credits:manage' },
  { to: '/billing', label: 'nav.billing', icon: IconReceiptEuro, needs: 'billing:manage' },
  {
    to: '/integrations',
    label: 'nav.integrations',
    icon: IconPlugConnected,
    needs: 'integrations:manage',
  },
] as const

export function MainNav({ onNavigate }: { onNavigate?: () => void }) {
  const { t } = useTranslation()
  const { may } = useActive()
  const unread = useUnread()
  const visible = links.filter(({ needs }) => !needs || may(needs))
  return (
    <nav aria-label={t('nav.label')} className="-m-1 min-h-0 overflow-y-auto p-1">
      <ul className="grid gap-1">
        {visible.map(({ to, label, icon: Icon }) => (
          <li key={to}>
            <NavLink
              to={to}
              end={to === '/'}
              onClick={onNavigate}
              className={({ isActive }) =>
                cn(
                  'focus-visible:ring-ring/60 flex min-h-10 items-center gap-3 rounded-full px-4 text-sm font-medium outline-none focus-visible:ring-[3px]',
                  isActive
                    ? 'bg-card text-foreground ring-border [&_svg]:text-ring ring-1'
                    : 'text-muted-foreground hover:bg-card/60 hover:text-foreground',
                )
              }
            >
              <Icon aria-hidden className="size-5" />
              {t(label)}{' '}
              {to === '/messages' && unread > 0 && (
                <span className="bg-primary text-primary-foreground ml-auto rounded-full px-2 py-0.5 text-xs">
                  <span className="sr-only">{t('nav.unread', { count: unread })}</span>
                  <span aria-hidden>{unread > 99 ? '99+' : unread}</span>
                </span>
              )}
            </NavLink>
          </li>
        ))}
      </ul>
    </nav>
  )
}
