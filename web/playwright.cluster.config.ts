import { defineConfig, devices } from '@playwright/test'

// Against the running cluster; tests/e2e/web.sh starts it.
export default defineConfig({
  testDir: './e2e-cluster',
  forbidOnly: true,
  timeout: 90_000,
  expect: { timeout: 20_000 },
  reporter: [['list']],
  use: {
    ...devices['Desktop Chrome'],
    baseURL: 'https://app.vivara.localhost',
    actionTimeout: 20_000,
    locale: 'en-GB',
    // The local certificate is self-signed in CI.
    ignoreHTTPSErrors: true,
  },
})
