(ns inertia.middleware
  (:require [clojure.string :as str]
            [inertia.html :as html]
            [inertia.json :as json]
            [inertia.page :as page]
            [inertia.ssr :as ssr])
  (:import (java.net URI)))

(def render-key :inertia/render)
(def location-key :inertia/location)
(def shared-key :inertia/shared)

(defn- full-url [req]
  (str (name (or (:scheme req) :http)) "://"
       (or (page/header req "host")
           (str (:server-name req) (when-let [p (:server-port req)] (str ":" p))))
       (page/request-url req)))

(defn- set-header
  "Sets header `h`, replacing any existing header with the same name in a
  different case."
  [resp h v]
  (let [lh (str/lower-case h)
        headers (into {} (remove (fn [[k _]] (= lh (str/lower-case (name k))))) (:headers resp))]
    (assoc resp :headers (assoc headers h v))))

(defn- get-header [resp h]
  (let [lh (str/lower-case h)]
    (some (fn [[k v]] (when (= lh (str/lower-case (name k))) v)) (:headers resp))))

(defn- add-vary [resp]
  (let [existing (get-header resp "Vary")
        values (if existing (map str/trim (str/split existing #",")) [])]
    (if (some #(= "x-inertia" (str/lower-case %)) values)
      resp
      (set-header resp "Vary" (str/join ", " (concat values ["X-Inertia"]))))))

(defn- current-version [{:keys [version]}]
  (str (or (if (fn? version) (version) version) "")))

(defn- default-template [{:keys [head body]} _req]
  (str "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
       "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
       head "</head><body>" body "</body></html>"))

(defn- render-page [req resp opts inertia? version]
  (let [{:keys [component props options]} (render-key resp)
        {:keys [share errors flash template json-encode id ssr encrypt-history?]
         :or {errors (fn [r] (get-in r [:flash :errors]))
              flash (constantly nil)
              template default-template
              json-encode json/encode
              id "app"}} opts
        page-obj (page/build-page
                  req component
                  {:props props
                   :shared (merge (when share (share req)) (shared-key req))
                   :errors (errors req)
                   :flash (flash req)
                   :version version
                   :encrypt-history (get options :encrypt-history encrypt-history?)
                   :clear-history (:clear-history options)
                   :preserve-fragment (:preserve-fragment options)})
        page-json (json-encode page-obj)
        base (dissoc resp render-key)]
    (if inertia?
      (-> base
          (assoc :status (or (:status resp) 200) :body page-json)
          (set-header "Content-Type" "application/json")
          (set-header "X-Inertia" "true"))
      (let [rendered (when (and ssr (get options :ssr (get ssr :default true)))
                       (ssr/render page-json ssr))
            parts {:head (or (:head rendered) "")
                   :body (or (:body rendered) (html/body page-json id))
                   :page page-obj}]
        (-> base
            (assoc :status (or (:status resp) 200) :body (template parts req))
            (set-header "Content-Type" "text/html; charset=utf-8"))))))

(def ^:private redirect-statuses #{301 302 303 307 308})
(def ^:private see-other-methods #{:put :patch :delete :query})

(defn- adjust-redirect [req resp]
  (let [loc (get-header resp "Location")]
    (cond
      (and loc (str/includes? loc "#"))
      (-> resp
          (assoc :status 409 :body "")
          (set-header "X-Inertia-Redirect" (str (.resolve (URI. (full-url req)) ^String loc)))
          (update :headers (fn [h] (into {} (remove (fn [[k _]] (= "location" (str/lower-case (name k))))) h))))

      (and (= 302 (:status resp)) (see-other-methods (:request-method req)))
      (assoc resp :status 303)

      :else resp)))

(defn- finalize [req resp opts inertia? version]
  (cond
    (nil? resp) nil

    (render-key resp)
    (render-page req resp opts inertia? version)

    (location-key resp)
    (let [url (location-key resp)
          base (dissoc resp location-key)]
      (if inertia?
        (-> base (assoc :status 409 :body "") (set-header "X-Inertia-Location" url))
        (-> base (assoc :status 302 :body "") (set-header "Location" url))))

    (and inertia? (redirect-statuses (:status resp)))
    (adjust-redirect req resp)

    :else resp))

(defn wrap-inertia
  "Ring middleware that serves Inertia v3 responses.

  opts:
    :version      asset version, a string or 0-arity fn
    :template     (fn [{:keys [head body page]} req] html-string); `body` holds
                  the page script and root element, `head` any SSR head tags
    :share        (fn [req] props-map) of props shared by every page
    :errors       (fn [req] errors-map); default reads (:errors (:flash req))
    :flash        (fn [req] flash-map); default none
    :id           root element id, default \"app\"
    :encrypt-history?  encrypt history for every page
    :json-encode  (fn [x] json-string); default jsonista
    :ssr          nil, or {:url .. :timeout-ms .. :on-error (fn [ex]) :default ..}
                  :url is the full render endpoint, default
                  http://127.0.0.1:13714/render. :default (true) says whether
                  pages use SSR when their render call sets no :ssr option; set
                  it false and pass {:ssr true} to `render` to opt pages in."
  ([handler] (wrap-inertia handler {}))
  ([handler opts]
   (letfn [(version-conflict [req version]
             (let [inertia? (page/inertia-request? req)]
               (when (and inertia?
                          (= :get (:request-method req))
                          (not= version (or (page/header req "x-inertia-version") "")))
                 ;; Asset version changed: make the client do a full page load.
                 ;; Hand the incoming flash back so ring's flash middleware keeps it.
                 (cond-> {:status 409
                          :headers {"X-Inertia-Location" (full-url req)
                                    "X-Inertia-Version" version}
                          :body ""}
                   (contains? req :flash) (assoc :flash (:flash req))))))
           (respond* [req version resp]
             (some-> (finalize req resp opts (page/inertia-request? req) version) add-vary))]
     (fn
       ([req]
        (let [version (current-version opts)]
          (if-let [conflict (version-conflict req version)]
            (add-vary conflict)
            (respond* req version (handler req)))))
       ([req respond raise]
        (let [version (current-version opts)]
          (if-let [conflict (version-conflict req version)]
            (respond (add-vary conflict))
            (handler req
                     (fn [resp]
                       (let [out (try (respond* req version resp)
                                      (catch Throwable t (raise t) ::raised))]
                         (when-not (= ::raised out) (respond out))))
                     raise))))))))
