(ns inertia.middleware-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [inertia.core :as inertia]
            [inertia.testing :as t]
            [ring.mock.request :as mock]
            [ring.util.response :as resp]))

(defn- routes [req]
  (case [(:request-method req) (:uri req)]
    [:get "/users"] (inertia/render "Users/Index" {:users [{:name "</script><b>x"}]})
    [:put "/users/1"] (resp/redirect "/users")
    [:post "/users"] (resp/redirect "/users")
    [:post "/anchor"] (resp/redirect "/users#top")
    [:get "/away"] (inertia/location "https://example.com/")
    [:get "/encrypted"] (inertia/render "X" {} {:encrypt-history true})
    nil))

(def app (inertia/wrap-inertia routes {:version "v1"
                                        :share (fn [_] {:app "demo"})}))

(defn- header [resp h]
  (some (fn [[k v]] (when (= (str/lower-case h) (str/lower-case k)) v)) (:headers resp)))

(deftest first-visit-is-html
  (let [r (app (mock/request :get "/users"))
        body (:body r)
        pg (t/page r)]
    (is (= 200 (:status r)))
    (is (str/starts-with? (header r "Content-Type") "text/html"))
    (is (= "X-Inertia" (header r "Vary")))
    (is (str/includes? body "<script data-page=\"app\" type=\"application/json\">"))
    (is (str/includes? body "<div id=\"app\"></div>"))
    (testing "a prop cannot close the script element"
      (is (= 1 (count (re-seq #"</script>" body)))))
    (is (= "Users/Index" (get pg "component")))
    (is (= "</script><b>x" (get-in pg ["props" "users" 0 "name"])))
    (is (= "demo" (get-in pg ["props" "app"])))))

(deftest inertia-visit-is-json
  (let [r (app (t/inertia-request :get "/users" {:version "v1"}))]
    (is (= 200 (:status r)))
    (is (= "application/json" (header r "Content-Type")))
    (is (= "true" (header r "X-Inertia")))
    (is (= "X-Inertia" (header r "Vary")))
    (is (= {"errors" {} "users" [{"name" "</script><b>x"}] "app" "demo"} (get (t/page r) "props")))))

(deftest version-mismatch
  (testing "GET gets 409 with the full request URL"
    (let [r (app (t/inertia-request :get "/users" {:version "old" :query-string "q=1"}))]
      (is (= 409 (:status r)))
      (is (= "http://localhost/users?q=1" (header r "X-Inertia-Location")))
      (is (= "v1" (header r "X-Inertia-Version")))))
  (testing "missing header counts as empty version"
    (is (= 409 (:status (app (t/inertia-request :get "/users"))))))
  (testing "non-GET never gets the version 409"
    (is (= 302 (:status (app (t/inertia-request :post "/users" {:version "old"}))))))
  (testing "incoming flash is preserved"
    (let [r (app (assoc (t/inertia-request :get "/users" {:version "old"}) :flash {:msg "hi"}))]
      (is (= {:msg "hi"} (:flash r))))))

(deftest redirects
  (testing "302 after PUT becomes 303"
    (is (= 303 (:status (app (t/inertia-request :put "/users/1" {:version "v1"}))))))
  (testing "302 after POST stays 302"
    (is (= 302 (:status (app (t/inertia-request :post "/users" {:version "v1"}))))))
  (testing "redirect with a fragment becomes 409 + X-Inertia-Redirect"
    (let [r (app (t/inertia-request :post "/anchor" {:version "v1"}))]
      (is (= 409 (:status r)))
      (is (= "http://localhost/users#top" (header r "X-Inertia-Redirect")))
      (is (nil? (header r "Location")))))
  (testing "non-Inertia requests are left alone"
    (is (= 302 (:status (app (mock/request :put "/users/1")))))))

(deftest external-location
  (let [r (app (t/inertia-request :get "/away" {:version "v1"}))]
    (is (= 409 (:status r)))
    (is (= "https://example.com/" (header r "X-Inertia-Location"))))
  (let [r (app (mock/request :get "/away"))]
    (is (= 302 (:status r)))
    (is (= "https://example.com/" (header r "Location")))))

(deftest per-response-options
  (is (true? (get (t/page (app (t/inertia-request :get "/encrypted" {:version "v1"}))) "encryptHistory"))))

(deftest unmatched-routes-pass-through
  (is (nil? (app (mock/request :get "/nope")))))

(deftest share-from-request
  (let [app (inertia/wrap-inertia
             (fn [_] (inertia/render "X" {}))
             {})
        wrap-user (fn [h] (fn [req] (h (inertia/share req {:user "u"}))))
        r ((-> app wrap-user) (t/inertia-request :get "/"))]
    ;; share runs outside wrap-inertia here, so the request reaching it carries the shared props
    (is (= "u" (get-in (t/page r) ["props" "user"])))))

(deftest custom-template
  (let [app (inertia/wrap-inertia
             (fn [_] (inertia/render "X" {}))
             {:template (fn [{:keys [head body page]} _req]
                          (str "<html><head>" head "<title>" (:component page) "</title></head><body>" body "</body></html>"))})
        r (app (mock/request :get "/"))]
    (is (str/includes? (:body r) "<title>X</title>"))))

(deftest async-handler
  (let [app (inertia/wrap-inertia (fn [_ respond _] (respond (inertia/render "X" {:a 1}))) {})
        out (promise)]
    (app (t/inertia-request :get "/") out (fn [e] (deliver out e)))
    (is (= {"errors" {} "a" 1} (get (t/page @out) "props")))))

(deftest live-props-on-the-wire
  (let [app (inertia/wrap-inertia
             (fn [_] (inertia/render "X" {:n (inertia/live 1 {:on {:channel "c" :events "E"}})}))
             {})]
    (is (= {"n" {"listeners" [{"channel" {"name" "c" "type" "public"} "events" ["E"]}]}}
           (get (t/page (app (t/inertia-request :get "/"))) "liveProps"))
        "string keys, and no throttle key when none is set")))

(deftest live-payload
  (is (= {"__inertia" {"event" "Tick"}} (inertia/live-payload "Tick")))
  (is (= {"__inertia" {"event" "Tick" "props" {"ticks" 7}}} (inertia/live-payload :Tick {"ticks" 7}))))
