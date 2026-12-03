(ns inertia.ssr
  "Client for the Inertia SSR server (`POST {url}/render`). A failed render is
  never fatal: the caller falls back to client-side rendering."
  (:require [clojure.string :as str]
            [inertia.json :as json])
  (:import (java.net URI)
           (java.net.http HttpClient HttpClient$Version HttpRequest HttpRequest$BodyPublishers HttpResponse$BodyHandlers)
           (java.time Duration)))

;; The production SSR server (`vite build --ssr`, then `node` the bundle).
;; In dev, @inertiajs/vite serves the same contract at
;; http://localhost:5173/__inertia_ssr.
(def default-url "http://127.0.0.1:13714/render")

(def ^:private client
  ;; HTTP/1.1: the default h2c upgrade request hangs against Node's server.
  (delay (-> (HttpClient/newBuilder)
             (.version HttpClient$Version/HTTP_1_1)
             (.connectTimeout (Duration/ofSeconds 2))
             (.build))))

(defn render
  "POSTs `page-json` to the SSR endpoint `url`. Returns {:head html :body html},
  or nil when there is nothing to use: after calling `on-error` with the
  exception when the render fails, or silently when the Vite dev endpoint
  answers `null` while it warms up."
  [page-json {:keys [url timeout-ms on-error]
              :or {url default-url timeout-ms 5000}}]
  (try
    (let [req (-> (HttpRequest/newBuilder (URI. url))
                  (.timeout (Duration/ofMillis timeout-ms))
                  (.header "Content-Type" "application/json")
                  (.POST (HttpRequest$BodyPublishers/ofString page-json))
                  (.build))
          resp (.send ^HttpClient @client req (HttpResponse$BodyHandlers/ofString))
          body (json/decode (.body resp))]
      (cond
        (not= 200 (.statusCode resp))
        (throw (ex-info "SSR render failed" {:status (.statusCode resp) :response body}))

        (string? (get body "body"))
        {:head (str/join "\n" (get body "head"))
         :body (get body "body")}

        :else nil))
    (catch Exception e
      (when on-error (on-error e))
      nil)))
