/// <reference types="vitest" />
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig({
  plugins: [react()],
  preview: {
    host: '0.0.0.0',
    allowedHosts: ['heartncore.duckdns.org'],
  },
  server: {
    port: 3000,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      },
      '/ws': {
        target: 'ws://localhost:8080',
        ws: true
      }
    }
  },
  test: {
    globals: true,
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    // Each worker is a separate process with its own jsdom. With Docker running, laptops with ~8 GB RAM
    // crashed with ERR_IPC_CHANNEL_CLOSED when Vitest spawned one worker per CPU core. Two workers is stable.
    maxWorkers: 2,
    minWorkers: 1
  }
})
