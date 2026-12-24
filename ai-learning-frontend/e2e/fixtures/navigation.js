// Import through playwright/test so this fixture is not redirected to itself
// by navigation.tsconfig.json.
import { test as base, expect } from 'playwright/test'

const origin = 'http://127.0.0.1:43179'
const businessPath = /^\/(backend|api)(\/|$)/i

function describe(method, url) {
  const { origin: target, pathname } = new URL(url)
  // Omit parameters, headers and request bodies from failure diagnostics.
  return method + ' ' + (target === origin ? '' : target) + pathname
}

export const test = base.extend({
  navigationBlocks: [async ({ context, baseURL }, use, testInfo) => {
    test.skip(!testInfo.config.metadata.navigationIsolation, 'Run with npm run test:navigation')
    expect(baseURL).toBe(origin)
    const blocks = []
    await context.route('**/*', route => {
      const req = route.request()
      const url = new URL(req.url())
      const safe = url.origin === origin && !businessPath.test(url.pathname) &&
        ['GET', 'HEAD'].includes(req.method()) &&
        !['fetch', 'xhr', 'eventsource', 'ping'].includes(req.resourceType())
      if (safe) return route.continue()
      blocks.push(describe(req.method(), req.url()))
      return route.abort('blockedbyclient')
    })
    // Notes load these optional editor assets. Exercise navigation offline,
    // without treating third-party rendering as part of this suite.
    await context.route(/^https:\/\/unpkg\.com\/(screenfull|@highlightjs\/cdn-assets|katex|mermaid|echarts|cropperjs|prettier)@.*\.(css|js)$/, route => {
      const type = route.request().resourceType()
      if (!['script', 'stylesheet'].includes(type)) return route.fallback()
      return route.fulfill({ contentType: type === 'script' ? 'text/javascript' : 'text/css', body: '' })
    })
    // Vite's development client opens its own socket even with HMR disabled.
    // Standalone HTML fixtures (no Vite index transform) use Vite's root fallback.
    const isAppSocket = url => url.origin !== 'ws://127.0.0.1:43179' || !['/', '/__navigation_vite_ws'].includes(url.pathname)
    await context.routeWebSocket(isAppSocket, socket => {
      blocks.push(describe('WS', socket.url()))
      return socket.close()
    })
    // Legacy mocks fulfill unexpected API calls themselves with HTTP 404.
    context.on('response', response => {
      if (response.status() === 404 && businessPath.test(new URL(response.url()).pathname)) {
        blocks.push(describe(response.request().method(), response.url()))
      }
    })
    await use(blocks)
    expect(blocks, 'Unexpected navigation requests (method and path)').toEqual([])
  }, { auto: true }],
})

export { expect }
