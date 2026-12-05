import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

const strip = (path: string) => path.replace(/^\/api/, '')
const to = (port: number) => ({ target: `http://localhost:${port}`, rewrite: strip })

export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      '/api/auth': to(8084),
      '/api/market': to(8081),
      '/api/listings': to(8081),
      '/api/buy-orders': to(8081),
      '/api/offers': to(8081),
      '/api/me': to(8081),
      '/api/trades': to(8081),
      '/api/events': to(8081),
      '/api/item-types': to(8082),
      '/api/items': to(8082),
      '/api/players': to(8082),
      '/api/wallets': to(8083),
    },
  },
})
