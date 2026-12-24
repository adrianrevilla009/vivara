import { IconBell, IconFileDownload, IconLogout, IconShieldCheck } from '@tabler/icons-react'
import { useTranslation } from 'react-i18next'
import { useAuth } from 'react-oidc-context'
import { Link, useNavigate } from 'react-router'
import { useStopPush } from '@/api/notification'
import { forgetHere, somethingWaits, useSend } from '@/offline/use-offline'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'

export function AccountMenu({ consents = true }: { consents?: boolean }) {
  const { t } = useTranslation()
  const auth = useAuth()
  const stopPush = useStopPush()
  const sendWaiting = useSend()
  const navigate = useNavigate()
  const user = auth.user
  const name = user?.profile.name ?? user?.profile.preferred_username ?? user?.profile.sub ?? ''
  /** Whoever uses this browser next must not read the messages of the last person. */
  const signOut = async () => {
    await sendWaiting().catch(() => undefined)
    if (somethingWaits()) {
      // Signing out would lose it. The diary says so and offers a way out.
      await navigate('/diary')
      return
    }
    await forgetHere()
    await stopPush()
    await auth.signoutRedirect()
  }
  const initials = name
    .split(/\s+/)
    .slice(0, 2)
    .map((word) => word.charAt(0).toUpperCase())
    .join('')
  return (
    <DropdownMenu>
      <DropdownMenuTrigger className="bg-linear-to-r from-primary to-primary-end text-primary-foreground focus-visible:ring-ring/60 ml-1 grid size-9 place-items-center rounded-full text-sm font-semibold outline-none focus-visible:ring-[3px]">
        <span aria-hidden>{initials}</span>
        <span className="sr-only">{t('account.open', { name })}</span>
      </DropdownMenuTrigger>
      <DropdownMenuContent className="min-w-56">
        <DropdownMenuLabel>
          <span className="block truncate font-medium">{name}</span>
          <span className="text-muted-foreground block truncate">{user?.profile.email}</span>
        </DropdownMenuLabel>
        <DropdownMenuSeparator />
        {consents && (
          <>
            <DropdownMenuItem asChild>
              <Link to="/notifications">
                <IconBell aria-hidden />
                {t('account.notifications')}
              </Link>
            </DropdownMenuItem>
            <DropdownMenuItem asChild>
              <Link to="/consents">
                <IconShieldCheck aria-hidden />
                {t('account.consents')}
              </Link>
            </DropdownMenuItem>
            <DropdownMenuItem asChild>
              <Link to="/your-data">
                <IconFileDownload aria-hidden />
                {t('account.yourData')}
              </Link>
            </DropdownMenuItem>
          </>
        )}
        <DropdownMenuItem onSelect={() => void signOut()}>
          <IconLogout aria-hidden />
          {t('account.signOut')}
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
