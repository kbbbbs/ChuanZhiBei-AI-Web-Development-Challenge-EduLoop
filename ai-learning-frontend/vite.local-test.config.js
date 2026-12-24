import { defineConfig } from 'vite'
import baseConfig from './vite.config.js'

export default defineConfig({
  ...baseConfig,
  server: {
    ...baseConfig.server,
    host: '127.0.0.1',
    port: 24679,
    proxy: {
      '/backend/': {
        ...baseConfig.server.proxy['/backend/'],
        target: process.env.EDULOOP_DEV_BACKEND || 'http://127.0.0.1:8082',
      },
    },
  },
})
