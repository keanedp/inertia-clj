(ns example.server
  "Example app: Reitit + Jetty serving an Inertia v3 React frontend.

  Dev:   npm run dev   and   clojure -M:run         -> http://localhost:3000
  Prod:  npm run build and   APP_ENV=production clojure -M:run
         (plus `node dist-ssr/app.js` when SSR=1)

  With SSR=1, only the Home page is server-rendered: SSR is opt-in per page."
  (:require [clojure.string :as str]
            [example.live :as live]
            [inertia.core :as inertia]
            [jsonista.core :as j]
            [reitit.ring :as rr]
            [ring.adapter.jetty :as jetty]
            [ring.middleware.flash :refer [wrap-flash]]
            [ring.middleware.params :refer [wrap-params]]
            [ring.middleware.session :refer [wrap-session]]
            [ring.util.response :as resp])
  (:gen-class))

(def production? (= "production" (System/getenv "APP_ENV")))
(def ssr? (= "1" (System/getenv "SSR")))
(def vite-origin "http://localhost:5173")

;; ---------------------------------------------------------------------------
;; Assets

(defn- manifest []
  (let [f (java.io.File. "dist/.vite/manifest.json")]
    (when (.exists f) (j/read-value f))))

(def asset-version
  (if production?
    (str (hash (slurp "dist/.vite/manifest.json")))
    "dev"))

(defn- asset-tags []
  (if production?
    (let [entry (get (manifest) "src/app.jsx")]
      (str (apply str (for [css (get entry "css")]
                        (str "<link rel=\"stylesheet\" href=\"/" css "\">")))
           "<script type=\"module\" src=\"/" (get entry "file") "\"></script>"))
    ;; Vite backend integration: React refresh preamble, client, entry.
    (str "<script type=\"module\">"
         "import RefreshRuntime from '" vite-origin "/@react-refresh';"
         "RefreshRuntime.injectIntoGlobalHook(window);"
         "window.$RefreshReg$ = () => {};"
         "window.$RefreshSig$ = () => (type) => type;"
         "window.__vite_plugin_react_preamble_installed__ = true;"
         "</script>"
         "<script type=\"module\" src=\"" vite-origin "/@vite/client\"></script>"
         "<script type=\"module\" src=\"" vite-origin "/src/app.jsx\"></script>")))

(defn template [{:keys [head body]} _req]
  (str "<!DOCTYPE html><html lang=\"en\"><head>"
       "<meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
       "<title>inertia-clj example</title>"
       (asset-tags) head
       "</head><body>" body "</body></html>"))

;; ---------------------------------------------------------------------------
;; Data

(defonce users (atom [{:id 1 :name "Ada Lovelace" :email "ada@example.com"}
                      {:id 2 :name "Alan Turing" :email "alan@example.com"}]))

(defn- validate [{:strs [name email]}]
  (cond-> {}
    (str/blank? name) (assoc :name "Name is required.")
    (not (re-matches #".+@.+" (str email))) (assoc :email "Enter a valid email address.")))

;; ---------------------------------------------------------------------------
;; Handlers

(defn home [_]
  ;; The public landing page opts in to SSR for SEO; the Users pages don't,
  ;; because the middleware sets {:ssr {:default false}}.
  (inertia/render "Home"
                  {:message "Hello from Clojure"
                   ;; Refreshed with a partial reload whenever example.live
                   ;; broadcasts a Tick on the public "ticks" channel.
                   :ticks (inertia/live (fn [] @live/ticks)
                                        {:on {:channel "ticks" :events "Tick"}})}
                  {:ssr true}))

(defn users-index [_]
  (inertia/render "Users/Index"
                  {:users (fn [] @users)
                   ;; Not evaluated on the first visit; the client fetches the
                   ;; "sidebar" group right after the page mounts.
                   :stats (inertia/defer (fn []
                                           (Thread/sleep 1000)
                                           {:count (count @users)
                                            :generatedAt (str (java.time.Instant/now))})
                                         "sidebar")
                   ;; Only sent when the page asks for it with router.reload({only: ['permissions']}).
                   :permissions (inertia/optional (fn [] ["users.create" "users.delete"]))}))

(defn users-create [_]
  (inertia/render "Users/Create"))

(defn users-store [req]
  (let [params (:body-params req)
        errors (validate params)]
    (if (seq errors)
      (-> (resp/redirect "/users/create") (assoc :flash {:errors errors}))
      (let [user {:id (inc (apply max 0 (map :id @users)))
                  :name (get params "name")
                  :email (get params "email")}]
        (swap! users conj user)
        (-> (resp/redirect "/users")
            (assoc :flash {:message (str "Created " (:name user) ".")}))))))

(defn users-destroy [req]
  (let [id (parse-long (get-in req [:path-params :id]))]
    (swap! users (fn [xs] (vec (remove #(= id (:id %)) xs))))
    ;; 302 here; wrap-inertia turns it into 303 because the request was DELETE.
    (-> (resp/redirect "/users") (assoc :flash {:message "User deleted."}))))

(defn external [_]
  (inertia/location "https://inertiajs.com/"))

;; ---------------------------------------------------------------------------
;; Middleware

(defn wrap-json-body
  "Parses JSON request bodies (useForm sends JSON) into :body-params."
  [handler]
  (fn [req]
    (handler
     (if (some-> (get-in req [:headers "content-type"]) (str/starts-with? "application/json"))
       (assoc req :body-params (j/read-value (:body req)))
       req))))

(defn wrap-current-user
  "Shared props can also be added per request with inertia/share."
  [handler]
  (fn [req]
    (handler (inertia/share req {:auth {:user {:name "Demo User"}}}))))

(def app
  (rr/ring-handler
   (rr/router
    [["/" {:get home}]
     ["/users" {:get users-index :post users-store}]
     ["/users/create" {:get users-create}]
     ["/users/:id" {:delete users-destroy}]
     ["/external" {:get external}]]
    ;; /users/create and /users/:id overlap; static segments win.
    {:conflicts nil})
   (rr/routes
    (rr/create-file-handler {:path "/" :root "dist"})
    (rr/create-default-handler))
   {:middleware [wrap-params
                 wrap-session
                 wrap-flash
                 wrap-json-body
                 wrap-current-user
                 [inertia/wrap-inertia
                  {:version asset-version
                   :template template
                   :share (fn [_req] {:appName "inertia-clj example"})
                   :flash (fn [req] (select-keys (:flash req) [:message]))
                   :ssr (when ssr?
                          {:url (if production?
                                  "http://127.0.0.1:13714/render"
                                  (str vite-origin "/__inertia_ssr"))
                           :default false
                           :on-error (fn [e] (println "SSR failed, rendering client-side:" (ex-message e)))})}]]}))

(defn handler
  "The WebSocket endpoint sits in front of the app, so session and Inertia
  middleware never see the upgrade."
  [req]
  (if (= "/ws" (:uri req))
    (live/ws-handler req)
    (app req)))

(defn -main [& _]
  (println "Listening on http://localhost:3000"
           (str "(" (if production? "production" "dev") (when ssr? ", SSR") ")"))
  (live/start-ticker!)
  (jetty/run-jetty #'handler {:port 3000 :join? true}))
