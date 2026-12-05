import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  base: '/',
  plugins: [react()],
  build: {
    // The Maven module packs this folder into the jar of smoker-ui.
    outDir: '../../../target/classes/smoker/ui/static',
    emptyOutDir: true,
    // The CSP has no data: source, so no font or image becomes a data: URI.
    assetsInlineLimit: 0,
  },
  server: {
    // The server accepts only its own Host and Origin (README, "Protection"). The proxy sets both for the target.
    proxy: {
      '/api': { target: 'http://127.0.0.1:8765', changeOrigin: true, headers: { Origin: 'http://127.0.0.1:8765' } },
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/vitest-setup.ts'],
  },
})
