(ns inertia.testing
  "Helpers for testing apps that use inertia-clj, with no extra dependencies."
  (:require [clojure.string :as str]
            [inertia.json :as json]))

(defn inertia-request
  "A Ring request map as the Inertia client would send it.

  opts: :version :partial-component :only :except :reset :headers :body :query-string"
  ([method uri] (inertia-request method uri nil))
  ([method uri {:keys [version partial-component only except reset headers body query-string]}]
   (let [join #(str/join "," (map name %))]
     (cond-> {:request-method method
              :uri uri
              :scheme :http
              :server-name "localhost"
              :server-port 80
              :headers (cond-> {"host" "localhost"
                                "x-inertia" "true"
                                "x-requested-with" "XMLHttpRequest"
                                "accept" "text/html, application/xhtml+xml"}
                         version (assoc "x-inertia-version" version)
                         partial-component (assoc "x-inertia-partial-component" partial-component)
                         (seq only) (assoc "x-inertia-partial-data" (join only))
                         (seq except) (assoc "x-inertia-partial-except" (join except))
                         (seq reset) (assoc "x-inertia-reset" (join reset))
                         headers (clojure.core/merge headers))}
       query-string (assoc :query-string query-string)
       body (assoc :body body)))))

(defn- body-str [body]
  (cond (string? body) body
        (nil? body) nil
        :else (slurp body)))

(defn page
  "The page object (string keys) in an Inertia JSON or initial HTML response."
  [response]
  (let [body (body-str (:body response))]
    (if-let [[_ json] (and body (re-find #"(?s)<script data-page=\"[^\"]*\" type=\"application/json\">(.*?)</script>" body))]
      ;; The \u escapes in the script are plain JSON escapes.
      (json/decode json)
      (json/decode body))))
