import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// The console calls the API under /api/* and Vite proxies it to Spring Boot (no CORS needed in dev).
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: process.env.RELAY_API_URL || 'http://localhost:8080',
        changeOrigin: true,
        rewrite: (path) => path.replace(/^\/api/, ''),
      },
    },
  },
})
