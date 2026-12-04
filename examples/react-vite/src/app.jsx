import { createInertiaApp } from '@inertiajs/react'
import { transport } from './live'
import './app.css'

// @inertiajs/vite resolves page components from ./pages and, for
// `vite build --ssr`, wraps this same call in an SSR server.
createInertiaApp({
  // Live props subscribe through this transport; see src/live.js.
  live: transport,
})
