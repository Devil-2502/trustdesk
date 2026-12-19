import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// Khi chạy `npm run dev`, request /api và /ai được chuyển tới backend local.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': 'http://localhost:8080',
      '/ai': {
        target: 'http://localhost:8000',
        rewrite: (path) => path.replace(/^\/ai/, ''),
      },
    },
  },
})
