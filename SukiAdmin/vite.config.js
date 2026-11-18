import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vite'

const backend = process.env.SUKI_ADMIN_BACKEND || 'http://127.0.0.1:8080'
const routes = [
  '/api', '/login', '/logout', '/unauth', '/system', '/monitor', '/common',
  '/v3/api-docs', '/swagger-ui', '/css', '/js', '/ajax', '/ruoyi', '/img', '/fonts', '/profile',
  '/file', '/html', '/i18n', '/ruoyi.png', '/favicon.ico',
]

export default defineConfig({
  plugins: [vue()],
  server: {
    host: '127.0.0.1',
    port: 4173,
    strictPort: true,
    proxy: Object.fromEntries(routes.map(path => [path, { target: backend, changeOrigin: true }])),
  },
})
