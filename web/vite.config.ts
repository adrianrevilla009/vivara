import { fileURLToPath } from 'node:url'
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import type { Plugin } from 'vite'
import { defineConfig } from 'vitest/config'

const path = (relative: string) => fileURLToPath(new URL(relative, import.meta.url))

/** Writes files.json: what the app needs to open without a connection. The video client and the console do not. */
const listFiles = (): Plugin => ({
  name: 'list-files',
  generateBundle(_, bundle) {
    const needed = new Set<string>()
    const need = (name: string) => {
      const chunk = bundle[name]
      if (chunk?.type !== 'chunk' || needed.has(name)) return
      needed.add(name)
      chunk.imports.forEach(need)
    }
    for (const chunk of Object.values(bundle)) {
      if (chunk.type === 'asset') {
        if (/\.(css|woff2)$/.test(chunk.fileName)) needed.add(chunk.fileName)
      } else if (chunk.facadeModuleId === path('./index.html') || chunk.name === 'app') {
        need(chunk.fileName)
      }
    }
    const shell = ['/', '/config.json', '/favicon.svg', '/manifest.json']
    const source = JSON.stringify([...shell, ...[...needed].map((name) => `/${name}`)])
    this.emitFile({ type: 'asset', fileName: 'files.json', source })
  },
})

export default defineConfig({
  plugins: [react(), tailwindcss(), listFiles()],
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
