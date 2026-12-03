import { createInertiaApp } from '@inertiajs/react'
import './app.css'

// @inertiajs/vite resolves page components from ./pages and, for
// `vite build --ssr`, wraps this same call in an SSR server.
createInertiaApp()
