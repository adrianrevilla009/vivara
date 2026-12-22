import { IconBuilding } from '@tabler/icons-react'
import { useTranslation } from 'react-i18next'
import { useMyTenants } from '@/api/tenant'
import { Button } from '@/components/ui/button'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { useActive, useSwitchTenant } from '@/tenancy/active'

/** Shows where the person works and lets them change it. Hidden for people without a tenant. */
export function TenantMenu() {
  const { t } = useTranslation()
  const { tenantId } = useActive()
  const tenants = useMyTenants()
  const switchTo = useSwitchTenant()
  const active = tenants.data?.find(({ id }) => id === tenantId)
  if (!tenants.data?.length) return null
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="ghost" className="min-w-0 shrink px-3" disabled={switchTo.isPending}>
          <IconBuilding aria-hidden className="size-5" />
          <span className="sr-only">{t('tenants.current')}</span>
          <span className="truncate">{active?.name ?? t('tenants.unknown')}</span>
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="start">
        <DropdownMenuRadioGroup value={active?.id ?? ''}>
          {tenants.data.map(({ id, name, role }) => (
            <DropdownMenuRadioItem
              key={id}
              value={id}
              onSelect={() => {
                if (id !== tenantId) switchTo.mutate(id)
              }}
            >
              <span className="grid">
                {name}
                <span className="text-muted-foreground text-xs">{t(`role.${role}`)}</span>
              </span>
            </DropdownMenuRadioItem>
          ))}
        </DropdownMenuRadioGroup>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
