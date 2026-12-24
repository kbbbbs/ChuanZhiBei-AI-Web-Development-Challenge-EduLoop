import { defineConfig } from '@playwright/test'
import defaults from './playwright.config.js'

const baseURL = 'http://127.0.0.1:43179'

export default defineConfig({
  ...defaults,
  // Only reviewed, mock-based regressions may use this server.
  testMatch: [
    '**/navigation*.spec.js',
    '**/mobile-row-regression.spec.js',
    '**/setup-acceptance.spec.js',
    '**/autosave.spec.js',
    '**/demo-experience.spec.js',
    '**/full-route-{visual,student,teacher}.spec.js',
    '**/assistant-page-handoff.spec.js',
    '**/course-workspace.spec.js',
    '**/terra-grading-workflow.spec.js',
    '**/learning-layout-assessment.spec.js',
    '**/model-settings-acceptance.spec.js',
  ],
  // Route the existing tests' @playwright/test imports through the same fixture.
  tsconfig: './e2e/fixtures/navigation.tsconfig.json',
  metadata: { navigationIsolation: true },
  outputDir: 'test-results/navigation',
  use: {
    ...defaults.use,
    baseURL,
    serviceWorkers: 'block',
  },
  webServer: {
    command: 'node node_modules/vite/bin/vite.js --config vite.navigation.config.js',
    url: baseURL + '/__navigation_ready',
    reuseExistingServer: false,
    timeout: 60000,
  },
})
