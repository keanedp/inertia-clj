import inertia from '@inertiajs/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

export default defineConfig(({ isSsrBuild }) => ({
  plugins: [react(), inertia()],
  server: {
    // The HTML comes from the Clojure server on :3000; assets from here.
    origin: 'http://localhost:5173',
    port: 5173,
    strictPort: true,
  },
  build: isSsrBuild
    ? { outDir: 'dist-ssr' }
    : { outDir: 'dist', manifest: true, rollupOptions: { input: 'src/app.jsx' } },
}))
