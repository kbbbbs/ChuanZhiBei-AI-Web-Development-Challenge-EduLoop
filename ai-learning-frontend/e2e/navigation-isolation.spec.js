// Deliberately use the same import as the original full-route specs. The
// navigation configuration must apply the guard to these imports too.
import { test as legacyTest } from '@playwright/test'
import { test, expect } from './fixtures/navigation.js'
import { installRouteFixtures } from './helpers/full-route-fixtures.js'

const origin = 'http://127.0.0.1:43179'

async function blankPage(page) {
  await page.route('**/__navigation_probe', route => route.fulfill({
    contentType: 'text/html',
    body: '<!doctype html><title>Network isolation probe</title>',
  }))
  await page.goto('/__navigation_probe')
}

test('navigation uses an isolated origin and Vite cannot forward business requests', async ({ baseURL, page }) => {
  // Never send a probe to a developer's configured host.
  expect(legacyTest).toBe(test)
  expect(baseURL).toBe(origin)
  await blankPage(page)
  const api = await page.evaluate(async () => (await import('/src/utils/backendUrl.js')).API_BASE_URL)
  expect(api).toBe('/backend')
  const probe = await page.request.get('/backend/__isolation_probe')
  expect(probe.status()).toBe(403)
  expect(probe.headers()['x-navigation-isolation']).toBe('blocked')
})

test('unmocked writes, reads, external requests and sockets are blocked and identified', async ({ page, navigationBlocks }) => {
  await blankPage(page)
  const blocked = await page.evaluate(async () => {
    const results = []
    for (const [url, method] of [
      ['/backend/__probe?ignored=value', 'POST'],
      ['/api/__probe', 'GET'],
      ['/other-business-path', 'GET'],
      ['https://navigation-probe.invalid/pixel', 'GET'],
    ]) {
      results.push(await fetch(url, { method }).then(() => false, () => true))
    }
    results.push(await new Promise(resolve => {
      const socket = new WebSocket('wss://navigation-probe.invalid/events')
      socket.onmessage = () => resolve(false)
      socket.onclose = () => resolve(true)
    }))
    return results
  })
  expect(blocked).toEqual([true, true, true, true, true])
  expect(navigationBlocks.splice(0)).toEqual([
    'POST /backend/__probe',
    'GET /api/__probe',
    'GET /other-business-path',
    'GET https://navigation-probe.invalid/pixel',
    'WS wss://navigation-probe.invalid/events',
  ])
})

test('existing page mocks can fulfill known requests but cannot hide a synthetic miss', async ({ page, navigationBlocks }) => {
  const unexpected = await installRouteFixtures(page, 'student')
  await blankPage(page)
  const statuses = await page.evaluate(async () => {
    const known = await fetch('/backend/courses')
    const miss = await fetch('/backend/__unknown')
    return [known.status, miss.status]
  })
  expect(statuses).toEqual([200, 404])
  expect(unexpected).toEqual(['GET /__unknown'])
  expect(navigationBlocks.splice(0)).toEqual(['GET /backend/__unknown'])
})
