import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig(({ mode }) => {
  const { CANTEEN_API_PORT = '8080' } = loadEnv(mode, process.cwd(), 'CANTEEN_')

  return {
    plugins: [vue()],
    server: {
      host: '127.0.0.1',
      port: 5173,
      strictPort: true,
      proxy: {
        '/api': {
          target: `http://127.0.0.1:${CANTEEN_API_PORT}`,
        },
      },
    },
  }
})
