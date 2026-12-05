import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

const strip = (path: string) => path.replace(/^\/api/, '')

export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      '/api/orders': { target: 'http://localhost:8081', rewrite: strip },
      '/api/products': { target: 'http://localhost:8082', rewrite: strip },
      '/api/wallets': { target: 'http://localhost:8083', rewrite: strip },
    },
  },
})
