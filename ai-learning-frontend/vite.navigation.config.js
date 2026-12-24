import { fileURLToPath } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// Standalone server: never inherit dev proxy targets, VITE_* or a local .env.
export default defineConfig({
  envDir: false,
  envPrefix: [],
  cacheDir: 'node_modules/.vite-navigation',
  resolve: { alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) } },
  server: {
    host: '127.0.0.1',
    port: 43179,
    strictPort: true,
    cors: false,
    hmr: false,
    ws: { path: '/__navigation_vite_ws' },
    watch: null,
  },
  plugins: [
    vue(),
    {
      name: 'navigation-isolation',
      configureServer(server) {
        server.middlewares.use((req, res, next) => {
          const { pathname } = new URL(req.url, 'http://127.0.0.1:43179')
          if (!['GET', 'HEAD'].includes(req.method) || /^\/(backend|api)(\/|$)/i.test(pathname)) {
            res.writeHead(403, { 'x-navigation-isolation': 'blocked' }).end()
          } else if (pathname === '/__navigation_ready') {
            res.writeHead(200, { 'x-navigation-isolation': 'ready' }).end()
          } else {
            next()
          }
        })
      },
    },
  ],
})
