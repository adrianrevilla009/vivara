import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App } from '@/app'
import { createUserManager } from '@/auth/session'
import { loadConfig } from '@/config/config'
import { startI18n } from '@/i18n/i18n'
import { startTheme } from '@/lib/theme'
import { CrashPage } from '@/pages/crash'
import { otlpExporter, startTelemetry } from '@/telemetry/telemetry'
import './styles.css'

const container = document.getElementById('root')
if (!container) throw new Error('#root is missing')
const root = createRoot(container)

startTheme()
await startI18n()
try {
  const userManager = createUserManager(await loadConfig())
  startTelemetry(otlpExporter(async () => (await userManager.getUser())?.access_token))
  root.render(
    <StrictMode>
      <App userManager={userManager} />
    </StrictMode>,
  )
} catch (error) {
  console.error(error)
  root.render(<CrashPage />)
}
