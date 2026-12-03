# inertia-clj

A Ring adapter for [Inertia.js v3](https://inertiajs.com/docs/v3/core-concepts/the-protocol). Ring handlers return page components and props, and a React, Vue or Svelte frontend renders them as a single-page app. You don't need a separate API.

It works with any Ring stack: Reitit, Compojure, http-kit, Jetty, sync or async handlers. Its only dependency is jsonista.

## Install

```clojure
;; deps.edn
;; io.github.<user>/<repo> lets the Clojure CLI infer the GitHub URL
io.github.keanedp/inertia-clj {:git/tag "v0.1.0" :git/sha "..."}
```

## Usage

```clojure
(require '[inertia.core :as inertia])

(defn users-index [_req]
  (inertia/render "Users/Index"
    {:users       (fn [] (db/users))                       ; lazy: called only if sent
     :stats       (inertia/defer (fn [] (slow-stats)) "sidebar")
     :permissions (inertia/optional (fn [] (perms)))}))

(defn template [{:keys [head body page]} req]
  (str "<!DOCTYPE html><html><head>" head (vite-tags) "</head>"
       "<body>" body "</body></html>"))

(def app
  (-> handler
      (inertia/wrap-inertia {:version  asset-hash      ; string or 0-arity fn
                             :template template
                             :share    (fn [req] {:auth {:user (current-user req)}})})
      wrap-flash
      wrap-session))
```

`body` contains the `<script data-page="app" type="application/json">` element and the `<div id="app">` root. Put it in your layout wherever the app should mount. `head` holds any tags the SSR server returns.

### Responses

| Call | Result |
|---|---|
| `(inertia/render component props)` | HTML on the first visit, JSON on Inertia visits |
| `(inertia/render component props {:encrypt-history true :clear-history true :preserve-fragment true :ssr false :status 200})` | Same response, with per-response options |
| `(inertia/location url)` | Full page load to `url`: 409 + `X-Inertia-Location`, or a plain 302 for non-Inertia requests |
| any Ring redirect | 302 becomes 303 after PUT/PATCH/DELETE; a `#fragment` target becomes 409 + `X-Inertia-Redirect` |

### Prop types

| Prop | First visit | Partial reload |
|---|---|---|
| plain value or `(fn [] ...)` | sent; fns are called | sent only if requested |
| `(optional f)` | skipped | sent only if requested |
| `(defer f group)` | skipped, listed in `deferredProps`; the client fetches each group right after mount | sent when requested |
| `(always v)` | sent | always sent, even if not requested |
| `(merge v)`, `(prepend v)`, `(deep-merge v)`, with `{:match-on "id"}` | client merges instead of replacing | same, unless listed in `X-Inertia-Reset` |
| `(once f {:key .. :expires-at ..})` | skipped while the client holds a copy | sent when requested |
| `(scroll f {:meta (fn [v] {:current-page .. :next-page ..})})` | infinite-scroll prop, appends under `data` | same |

These constructors compose, so `(merge (defer f))` is valid. `defer` and `optional` require a fn. Nested fns inside a prop's value are resolved too. Dot paths such as `only: ['auth.user']` resolve only the selected branch.

### Validation errors and flash

`errors` is always sent and defaults to `{}`. By default the middleware reads `(:errors (:flash req))`, so a failed form can redirect back with `(assoc (resp/redirect "/users/create") :flash {:errors {:name "Required"}})`. Pass `:errors` to read errors from somewhere else. Pass `:flash (fn [req] ...)` to fill the page's `flash` key, which the client reads as `usePage().flash`.

### Shared props

Use the `:share` fn for props every page needs. Use `(inertia/share req {...})` in your own middleware, upstream of the handler, for request-specific props. Page props override shared props.

### SSR

```clojure
{:ssr {:url "http://127.0.0.1:13714/render"   ; production SSR server
       ;; dev: "http://localhost:5173/__inertia_ssr" (served by @inertiajs/vite)
       :timeout-ms 5000
       :on-error (fn [ex] (log/warn ex "SSR failed"))}}
```

A failed render never fails the request. The page falls back to client-side rendering.

SSR covers every page by default. To use it only on some pages, such as public pages that need SEO, set `:default false` and opt those pages in:

```clojure
{:ssr {:url "http://127.0.0.1:13714/render" :default false}}

(inertia/render "Blog/Post" props {:ssr true})       ; server-rendered
(inertia/render "Dashboard" props)                   ; client-rendered
```

With the default left on, `{:ssr false}` opts a page out.

### Testing your app

```clojure
(require '[inertia.testing :as it])

(let [resp (app (it/inertia-request :get "/users" {:version "v1" :partial-component "Users/Index" :only [:stats]}))]
  (get (it/page resp) "props"))
```

## Protocol coverage

Supported: the page object, the script-element initial page, asset versioning (409 on GET only, with flash kept), external, fragment and 303 redirects, `Vary: X-Inertia`, partial reloads (`only`, `except`, dot paths, component match), always, optional, deferred, merge, prepend, deep-merge and `matchPropsOn`, reset, once props, scroll props, `sharedProps`, `flash`, history encryption, and SSR.

Not yet supported: live props, Precognition, the infinite-scroll merge-intent header, `preserveBigIntegers`, `rescuedProps`, and error-bag remapping.

## Example

`examples/react-vite` contains a Reitit + Jetty + React 19 app that exercises forms, validation, deferred and optional props, DELETE redirects, external redirects and SSR.

```
cd examples/react-vite
make vite            # terminal 1: Vite on :5173 (runs npm install first if needed)
make server          # terminal 2: app on http://localhost:3000
make server SSR=1    # or: with SSR for pages that opt in
```

Without make:

```
npm install
npm run dev          # terminal 1
clojure -M:run       # terminal 2; for SSR set SSR=1 in the environment first
                     # (PowerShell: $env:SSR = '1')
```

## Development

```
clojure -M:test      # run tests
clojure -T:build jar # build target/inertia-clj-<version>.jar
```
