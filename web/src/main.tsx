import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { createUserManager, ROOT } from '@/auth/session'
import { loadConfig } from '@/config/config'
import { startI18n } from '@/i18n/i18n'
import { startTheme } from '@/lib/theme'
import { look } from '@/offline/device'
import { CrashPage } from '@/pages/crash'
import { otlpExporter, startTelemetry } from '@/telemetry/telemetry'
import './styles.css'

const container = document.getElementById('root')
if (!container) throw new Error('#root is missing')
const root = createRoot(container)

startTheme()
await startI18n()
try {
  const config = await loadConfig()
  if (`${window.location.pathname}/`.startsWith(ROOT)) {
    const { RootApp } = await import('@/root-app')
    // The gateway takes traces from customers only.
    const userManager = createUserManager(config.root, ROOT)
    root.render(
      <StrictMode>
        <RootApp userManager={userManager} />
      </StrictMode>,
    )
  } else {
    const { App } = await import('@/app')
    await look()
    const userManager = createUserManager(config)
    startTelemetry(otlpExporter(async () => (await userManager.getUser())?.access_token))
    root.render(
      <StrictMode>
        <App userManager={userManager} />
      </StrictMode>,
    )
  }
} catch (error) {
  console.error(error)
  root.render(<CrashPage />)
}
