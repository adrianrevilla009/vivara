import { fileURLToPath } from 'node:url'
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

const path = (relative: string) => fileURLToPath(new URL(relative, import.meta.url))

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: { alias: { '@': path('./src') } },
  build: {
    // Files stay files: the content security policy refuses fonts inside the stylesheet.
    assetsInlineLimit: 0,
    // The video client is this large, and only loaded in a session.
    chunkSizeWarningLimit: 600,
    // silent.html is the page the hidden login frame returns to.
    rolldownOptions: { input: { main: path('./index.html'), silent: path('./silent.html') } },
  },
  server: {
    // The local cluster serves the APIs; its certificate is self-signed.
    proxy: Object.fromEntries(
      ['/api', '/otlp'].map((prefix) => [
        prefix,
        { target: 'https://app.vivara.localhost', changeOrigin: true, secure: false },
      ]),
    ),
  },
  preview: { proxy: {} },
  test: {
    environment: 'jsdom',
    // A zone whose clocks change, wherever this runs.
    env: { TZ: 'Europe/Madrid' },
    setupFiles: ['./src/test/setup.ts'],
    include: ['src/**/*.test.{ts,tsx}'],
    coverage: {
      include: ['src/**/*.{ts,tsx}'],
      // Entry points and copied shadcn/ui components; the browser tests run them.
      exclude: [
        'src/main.tsx',
        'src/auth/silent.ts',
        'src/components/ui/**',
        'src/**/*.gen.ts',
        'src/test/**',
      ],
      reporter: ['text-summary', 'lcov'],
      thresholds: { lines: 85 },
    },
  },
})
