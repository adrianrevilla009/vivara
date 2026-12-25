import js from '@eslint/js'
import { defineConfig } from 'eslint/config'
import reactHooks from 'eslint-plugin-react-hooks'
import globals from 'globals'
import tseslint from 'typescript-eslint'

export default defineConfig(
  { ignores: ['dist', 'coverage', 'playwright-report', 'test-results', '**/*.gen.ts'] },
  js.configs.recommended,
  ...tseslint.configs.strictTypeChecked,
  reactHooks.configs.flat.recommended,
  {
    languageOptions: {
      globals: globals.browser,
      parserOptions: {
        projectService: { allowDefaultProject: ['eslint.config.js'] },
        tsconfigRootDir: import.meta.dirname,
      },
    },
    rules: {
      '@typescript-eslint/no-misused-promises': [
        'error',
        { checksVoidReturn: { attributes: false } },
      ],
      '@typescript-eslint/restrict-template-expressions': ['error', { allowNumber: true }],
      // The access token must never reach storage that outlives the page.
      'no-restricted-globals': ['error', 'localStorage', 'sessionStorage'],
    },
  },
  {
    // Served as it is, outside the build: a service worker needs a fixed address.
    files: ['public/*.js'],
    extends: [tseslint.configs.disableTypeChecked],
    languageOptions: {
      globals: globals.serviceworker,
      parserOptions: { projectService: false },
    },
  },
  {
    // Runs in Node outside the app, without types.
    files: ['scripts/*.mjs', 'e2e-preview/*.mjs'],
    extends: [tseslint.configs.disableTypeChecked],
    languageOptions: { globals: globals.node, parserOptions: { projectService: false } },
  },
  {
    // Playwright: fixtures call `use`, and the tests read the storage to prove it is empty.
    files: ['e2e/**', 'e2e-cluster/**', 'e2e-preview/**'],
    rules: { 'react-hooks/rules-of-hooks': 'off', 'no-restricted-globals': 'off' },
  },
)
