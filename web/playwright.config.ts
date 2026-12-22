import { defineConfig, devices } from '@playwright/test'

// The built app in a real browser. Keycloak and the APIs are played by the test;
// tests/e2e runs the same app against the real ones on the cluster.
export default defineConfig({
  testDir: './e2e',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  reporter: [['list']],
  use: {
    baseURL: 'http://localhost:4173',
    locale: 'en-GB',
    timezoneId: 'Europe/Madrid',
    // The played Keycloak has no address, so Chromium takes it for a public site that
    // may not send its hidden frame back to localhost. The real one is on the same machine.
    launchOptions: { args: ['--disable-features=LocalNetworkAccessChecks'] },
  },
  webServer: {
    command: 'npx vite preview --port 4173 --strictPort',
    url: 'http://localhost:4173',
    reuseExistingServer: !process.env.CI,
  },
  projects: [
    { name: 'desktop', use: { ...devices['Desktop Chrome'] } },
    { name: 'phone', use: { ...devices['Pixel 7'] } },
  ],
})
