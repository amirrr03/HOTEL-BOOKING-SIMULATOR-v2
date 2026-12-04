import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'
import { VitePWA } from 'vite-plugin-pwa'

export default defineConfig({
  envDir: '..',
  plugins: [react(), VitePWA({
    registerType: 'autoUpdate',
    includeAssets: [],
    manifest: {
      name: 'LuxeStay Cebu', short_name: 'LuxeStay', description: 'Find your Cebu stay',
      theme_color: '#153f39', background_color: '#f7f6f1', display: 'standalone',
      start_url: '/', icons: [{ src: '/app-icon.svg', sizes: 'any', type: 'image/svg+xml', purpose: 'any maskable' }],
    },
    workbox: { navigateFallback: '/index.html' },
  })],
  server: { proxy: {
    '/api/v1/hotel': 'http://localhost:8081',
    '/api/v1/rooms': 'http://localhost:8081',
    '/api/v1/bookings': 'http://localhost:8081',
    '/api': 'http://localhost:8080',
  } },
  test: { environment: 'jsdom', setupFiles: './src/test/setup.ts' },
})
