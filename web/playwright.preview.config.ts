import { defineConfig, devices } from '@playwright/test'

// Against a running preview (tools/scripts/preview.sh), on a phone and through a stand-in for the tunnel
// of Codespaces. Needs VIVARA_PUBLIC_URL=https://demo-8080.app.github.test.
export default defineConfig({
  testDir: './e2e-preview',
  forbidOnly: true,
  timeout: 180_000,
  expect: { timeout: 30_000 },
  reporter: [['list']],
  webServer: {
    command: 'node e2e-preview/tunnel.mjs',
    port: 8443,
    reuseExistingServer: false,
  },
  use: {
    ...devices['Pixel 7'],
    baseURL: 'https://demo-8080.app.github.test',
    actionTimeout: 20_000,
    locale: 'en-GB',
    // The stand-in makes its own certificate.
    ignoreHTTPSErrors: true,
    launchOptions: {
      args: ['--host-resolver-rules=MAP *.app.github.test:443 127.0.0.1:8443', '--no-proxy-server'],
    },
  },
})
