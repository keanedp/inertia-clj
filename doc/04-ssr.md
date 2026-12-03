# Server-side rendering

```clojure
{:ssr {:url "http://127.0.0.1:13714/render"   ; production SSR server
       ;; dev: "http://localhost:5173/__inertia_ssr" (served by @inertiajs/vite)
       :timeout-ms 5000
       :on-error (fn [ex] (log/warn ex "SSR failed"))}}
```

A failed render never fails the request. The page falls back to client-side rendering.

## Rendering only some pages

SSR covers every page by default. To use it only on some pages, such as public pages that need SEO, set `:default false` and opt those pages in:

```clojure
{:ssr {:url "http://127.0.0.1:13714/render" :default false}}

(inertia/render "Blog/Post" props {:ssr true})       ; server-rendered
(inertia/render "Dashboard" props)                   ; client-rendered
```

With the default left on, `{:ssr false}` opts a page out.
