(ns inertia.ssr-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [inertia.core :as inertia]
            [ring.mock.request :as mock])
  (:import (com.sun.net.httpserver HttpHandler HttpServer)
           (java.net InetSocketAddress)))

(defn- with-stub-server
  "Runs `f` with the URL of a local server that answers POST /render with
  `status` and `body`; `seen` receives the request body."
  [status body seen f]
  (let [server (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)]
    (.createContext server "/render"
                    (reify HttpHandler
                      (handle [_ ex]
                        (reset! seen (slurp (.getRequestBody ex)))
                        (let [bytes (.getBytes ^String body "UTF-8")]
                          (.sendResponseHeaders ex status (alength bytes))
                          (with-open [os (.getResponseBody ex)] (.write os bytes))))))
    (.start server)
    (try (f (str "http://127.0.0.1:" (.getPort (.getAddress server)) "/render"))
         (finally (.stop server 0)))))

(defn- app [ssr-opts]
  (inertia/wrap-inertia (fn [_] (inertia/render "Home" {:a 1})) {:ssr ssr-opts}))

(deftest ssr-success
  (let [seen (atom nil)]
    (with-stub-server 200 "{\"head\":[\"<title>T</title>\"],\"body\":\"<div data-server-rendered=\\\"true\\\" id=\\\"app\\\">hi</div>\"}" seen
      (fn [url]
        (let [body (:body ((app {:url url}) (mock/request :get "/")))]
          (is (str/includes? @seen "\"component\":\"Home\""))
          (is (str/includes? body "<title>T</title>"))
          (is (str/includes? body "data-server-rendered")))))))

(deftest ssr-failure-falls-back
  (let [seen (atom nil) errors (atom [])]
    (with-stub-server 500 "{\"error\":\"boom\"}" seen
      (fn [url]
        (let [body (:body ((app {:url url :on-error #(swap! errors conj %)}) (mock/request :get "/")))]
          (is (str/includes? body "<div id=\"app\"></div>"))
          (is (= 1 (count @errors))))))))

(deftest ssr-unreachable-falls-back
  (let [errors (atom [])
        body (:body ((app {:url "http://127.0.0.1:1/render" :on-error #(swap! errors conj %)})
                     (mock/request :get "/")))]
    (is (str/includes? body "<div id=\"app\"></div>"))
    (is (= 1 (count @errors)))))

(deftest ssr-skipped-for-inertia-visits-and-per-response
  (testing "Inertia JSON visits never call SSR"
    (let [r ((app {:url "http://127.0.0.1:1/render" :on-error (fn [_] (throw (ex-info "called" {})))})
             (-> (mock/request :get "/") (mock/header "X-Inertia" "true")))]
      (is (= 200 (:status r)))))
  (testing "with :default false, only responses with :ssr true use SSR"
    (let [seen (atom nil)]
      (with-stub-server 200 "{\"head\":[],\"body\":\"<div data-server-rendered=\\\"true\\\" id=\\\"app\\\"></div>\"}" seen
        (fn [url]
          (let [app (inertia/wrap-inertia
                     (fn [req] (if (= "/seo" (:uri req))
                                 (inertia/render "Blog/Post" {} {:ssr true})
                                 (inertia/render "Dashboard" {})))
                     {:ssr {:url url :default false}})]
            (is (not (str/includes? (:body (app (mock/request :get "/dash"))) "data-server-rendered")))
            (is (nil? @seen) "no render request for a page that did not opt in")
            (is (str/includes? (:body (app (mock/request :get "/seo"))) "data-server-rendered")))))))
  (testing ":ssr true has no effect without :ssr config"
    (let [app (inertia/wrap-inertia (fn [_] (inertia/render "X" {} {:ssr true})) {})]
      (is (str/includes? (:body (app (mock/request :get "/"))) "<div id=\"app\"></div>"))))
  (testing ":ssr false on the response skips it"
    (let [called (atom false)
          app (inertia/wrap-inertia (fn [_] (inertia/render "Home" {} {:ssr false}))
                                    {:ssr {:url "http://127.0.0.1:1/render" :on-error (fn [_] (reset! called true))}})]
      (app (mock/request :get "/"))
      (is (false? @called)))))
