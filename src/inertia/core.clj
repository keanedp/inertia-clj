(ns inertia.core
  "Public API. Handlers return `render` or `location` responses, and
  `wrap-inertia` turns them into HTML (first visit) or JSON (Inertia visits)."
  (:refer-clojure :exclude [merge])
  (:require [inertia.middleware :as mw]
            [inertia.props :as props]))

(defn render
  "A response that renders `component` with `props`.

  options:
    :status             HTTP status, default 200
    :encrypt-history    encrypt this page's history entry
    :clear-history      rotate the history encryption key
    :preserve-fragment  keep the URL fragment after a redirect to this page
    :ssr                true or false to use or skip SSR for this response,
                        overriding the middleware's {:ssr {:default ..}}; has no
                        effect when the middleware has no :ssr config"
  ([component] (render component {} nil))
  ([component props] (render component props nil))
  ([component props options]
   {:status (get options :status 200)
    :headers {}
    mw/render-key {:component component :props props :options options}}))

(defn location
  "A redirect the client follows with a full page load, e.g. to an external
  site. Inertia requests get 409 + X-Inertia-Location; others a plain 302."
  [url]
  {:status 409 :headers {} mw/location-key url})

(defn share
  "Returns `req` with `props` added to the props shared by every page it
  renders. Call from your own middleware, before the handler runs."
  [req props]
  (update req mw/shared-key clojure.core/merge props))

(defmacro ^:private defalias
  "Defines `name` as `target`, carrying over its docstring and arglists so the
  alias reads the same in the REPL and in generated docs."
  {:clj-kondo/lint-as 'clojure.core/def}
  [name target]
  `(do (def ~name ~target)
       (alter-meta! (var ~name) clojure.core/merge
                    (select-keys (meta (var ~target)) [:doc :arglists]))
       (var ~name)))

(defalias wrap-inertia mw/wrap-inertia)

(defalias optional props/optional)
(defalias always props/always)
(defalias defer props/defer)
(defalias merge props/merge)
(defalias prepend props/prepend)
(defalias deep-merge props/deep-merge)
(defalias once props/once)
(defalias scroll props/scroll)
(defalias live props/live)

(defn live-payload
  "The `__inertia` envelope for a broadcast payload that refreshes live props.
  `event` names the event for transports that route by channel alone. `props`,
  keyed by the live prop's name, are written into the page without a request; the client
  ignores any prop that doesn't listen for the event. Merge the result into the
  rest of your payload."
  ([event] (live-payload event nil))
  ([event props]
   {"__inertia" (cond-> {"event" (name event)}
                  (seq props) (assoc "props" props))}))
