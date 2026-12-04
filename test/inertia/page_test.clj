(ns inertia.page-test
  (:require [clojure.test :refer [deftest is testing]]
            [inertia.page :as page]
            [inertia.props :as p]
            [inertia.testing :as t]))

(def full-req {:request-method :get :uri "/users" :headers {}})

(defn- partial-req [component & {:as opts}]
  (t/inertia-request :get "/users" (assoc opts :partial-component component)))

(defn- build [req props & {:as opts}]
  (page/build-page req "Users/Index" (assoc opts :props props)))

(deftest full-visit-basics
  (let [pg (build (assoc full-req :query-string "page=2") {:a 1 :b (fn [] 2)} :version "v1")]
    (is (= {:component "Users/Index"
            :props {:errors {} :a 1 :b 2}
            :url "/users?page=2"
            :version "v1"}
           pg))))

(deftest version-defaults-to-empty-string
  (is (= "" (:version (build full-req {})))))

(deftest optional-and-defer-on-full-visit
  (let [calls (atom 0)
        f (fn [] (swap! calls inc) :x)
        pg (build full-req {:opt (p/optional f)
                            :d1 (p/defer f)
                            :d2 (p/defer f "sidebar")
                            :d3 (p/defer f "sidebar")})]
    (is (= 0 @calls) "neither optional nor deferred props are evaluated")
    (is (= {:errors {}} (:props pg)))
    (is (= {"default" ["d1"] "sidebar" ["d2" "d3"]} (:deferredProps pg)))))

(deftest partial-reload-only
  (let [calls (atom [])
        track (fn [k] (fn [] (swap! calls conj k) k))
        pg (build (partial-req "Users/Index" :only ["b" "d"])
                  {:a (track :a)
                   :b (track :b)
                   :d (p/defer (track :d))
                   :al (p/always (track :al))})]
    (is (= {:errors {} :b :b :d :d :al :al} (:props pg)))
    (is (not (some #{:a} @calls)) "excluded lazy prop is not evaluated")
    (is (nil? (:deferredProps pg)) "deferredProps only on full visits")))

(deftest partial-reload-except-wins-over-only
  (let [pg (build (partial-req "Users/Index" :only ["a" "b"] :except ["b"]) {:a 1 :b 2 :c 3})]
    (is (= {:errors {} :a 1} (:props pg)))))

(deftest partial-reload-except-only
  (let [pg (build (partial-req "Users/Index" :except ["a"]) {:a 1 :b 2 :o (p/optional (fn [] 3))})]
    (is (= {:errors {} :b 2 :o 3} (:props pg)))))

(deftest partial-reload-for-other-component-is-full-visit
  (let [pg (build (partial-req "Other/Page" :only ["a"]) {:a 1 :b 2 :d (p/defer (fn [] 3))})]
    (is (= {:errors {} :a 1 :b 2} (:props pg)))
    (is (= {"default" ["d"]} (:deferredProps pg)))))

(deftest always-ignores-except
  (let [pg (build (partial-req "Users/Index" :only ["a"] :except ["al"]) {:a 1 :al (p/always 2)})]
    (is (= {:errors {} :a 1 :al 2} (:props pg)))))

(deftest errors-always-present
  (is (= {:name "required"}
         (get-in (build (partial-req "Users/Index" :only ["a"]) {:a 1} :errors {:name "required"})
                 [:props :errors]))))

(deftest dot-paths
  (let [calls (atom [])
        props {:auth (fn [] {:user (fn [] {:id 1 :name "A" :secret "s"})
                             :team (fn [] (swap! calls conj :team) {:id 9})})
               :other 1}]
    (testing "only narrows to the sub-path and leaves siblings unevaluated"
      (let [pg (build (partial-req "Users/Index" :only ["auth.user"]) props)]
        (is (= {:errors {} :auth {:user {:id 1 :name "A" :secret "s"}}} (:props pg)))
        (is (empty? @calls))))
    (testing "except removes a nested key"
      (let [pg (build (partial-req "Users/Index" :except ["auth.user.secret"]) props)]
        (is (= {:id 1 :name "A"} (get-in pg [:props :auth :user])))
        (is (= {:id 9} (get-in pg [:props :auth :team])))))))

(deftest merge-metadata
  (let [pg (build full-req {:feed (p/merge [1])
                            :msgs (p/prepend [2] {:match-on "id"})
                            :conv (p/deep-merge {:data []} {:match-on "data.id"})})]
    (is (= ["feed"] (:mergeProps pg)))
    (is (= ["msgs"] (:prependProps pg)))
    (is (= ["conv"] (:deepMergeProps pg)))
    (is (= #{"msgs.id" "conv.data.id"} (set (:matchPropsOn pg))))))

(deftest deferred-merge-prop-announces-merge-only-when-sent
  (let [prop (p/merge (p/defer (fn [] [1])))]
    (is (nil? (:mergeProps (build full-req {:feed prop}))))
    (is (= ["feed"] (:mergeProps (build (partial-req "Users/Index" :only ["feed"]) {:feed prop}))))))

(deftest reset-strips-merge-labels
  (let [pg (build (partial-req "Users/Index" :only ["feed"] :reset ["feed"]) {:feed (p/merge [1])})]
    (is (= [1] (get-in pg [:props :feed])))
    (is (nil? (:mergeProps pg)))))

(deftest once-props
  (let [calls (atom 0)
        prop (p/once (fn [] (swap! calls inc) [:plan]) {:expires-at 123})]
    (testing "first visit resolves and announces"
      (let [pg (build full-req {:plans prop})]
        (is (= [:plan] (get-in pg [:props :plans])))
        (is (= {"plans" {:prop "plans" :expiresAt 123}} (:onceProps pg)))))
    (testing "held by client: skipped on full visit, metadata kept"
      (reset! calls 0)
      (let [req (assoc-in full-req [:headers "x-inertia-except-once-props"] "plans")
            pg (build req {:plans prop})]
        (is (= 0 @calls))
        (is (not (contains? (:props pg) :plans)))
        (is (= {"plans" {:prop "plans" :expiresAt 123}} (:onceProps pg)))))
    (testing "partial reload that asks for it resolves even when held"
      (let [req (-> (partial-req "Users/Index" :only ["plans"])
                    (assoc-in [:headers "x-inertia-except-once-props"] "plans"))]
        (is (= [:plan] (get-in (build req {:plans prop}) [:props :plans])))))
    (testing "fresh? ignores the held header"
      (let [req (assoc-in full-req [:headers "x-inertia-except-once-props"] "plans")]
        (is (= [1] (get-in (build req {:plans (p/once (fn [] [1]) {:fresh? true})}) [:props :plans])))))))

(deftest scroll-props
  (let [prop (p/scroll (fn [] {:data [1 2] :next 3})
                       {:meta (fn [v] {:current-page 2 :next-page (:next v) :previous-page 1})})
        pg (build full-req {:posts prop})]
    (is (= ["posts.data"] (:mergeProps pg)))
    (is (= {"posts" {:pageName "page" :currentPage 2 :nextPage 3 :previousPage 1}} (:scrollProps pg))))
  (let [pg (build (partial-req "Users/Index" :only ["posts"] :reset ["posts"])
                  {:posts (p/scroll (fn [] {:data []}) {:meta {}})})]
    (is (true? (get-in pg [:scrollProps "posts" :reset])))
    (is (nil? (:mergeProps pg)))))

(deftest shared-props
  (let [pg (build full-req {:a 1 :auth :page} :shared {:auth :shared :app "x"})]
    (is (= :page (get-in pg [:props :auth])) "page props win")
    (is (= #{"auth" "app"} (set (:sharedProps pg))))))

(deftest flags-only-when-true
  (let [pg (build full-req {} :encrypt-history false :clear-history false)]
    (is (not-any? #(contains? pg %) [:encryptHistory :clearHistory :preserveFragment :flash])))
  (let [pg (build full-req {} :encrypt-history true :clear-history true :preserve-fragment true :flash {:ok 1})]
    (is (= [true true true {:ok 1}] ((juxt :encryptHistory :clearHistory :preserveFragment :flash) pg)))))

(deftest defer-and-optional-need-fns
  (is (thrown? clojure.lang.ExceptionInfo (p/defer 1)))
  (is (thrown? clojure.lang.ExceptionInfo (p/optional [1]))))

(deftest live-props
  (let [listener {:channel {:name "orders.1" :type "private"} :events ["OrderUpdated"]}]
    (testing "a sent live prop is announced with its listeners and throttle"
      (let [pg (build full-req {:order (p/live (fn [] {:id 1})
                                               {:on {:channel "orders.1" :type :private :events "OrderUpdated"}
                                                :throttle 5000})})]
        (is (= {:id 1} (get-in pg [:props :order])))
        (is (= {"order" {:listeners [listener] :throttle 5000}} (:liveProps pg)))))
    (testing "deferred and unrequested optional live props are announced before they are sent"
      (let [on {:on [{:channel "orders.1" :type :private :events ["OrderUpdated"]}
                     {:channel "stats" :events [:Tick "Reset"] :params {:x 1}}]}
            pg (build full-req {:d (p/live (p/defer (fn [] 1)) on)
                                :o (p/live (p/optional (fn [] 2)) on)})]
        (is (= {:errors {}} (:props pg)))
        (is (= {"default" ["d"]} (:deferredProps pg)))
        (is (= #{"d" "o"} (set (keys (:liveProps pg)))))
        (is (= [listener {:channel {:name "stats" :type "public" :params {:x 1}} :events ["Tick" "Reset"]}]
               (get-in pg [:liveProps "d" :listeners])))))
    (testing "composes with merge, and no liveProps key without live props"
      (let [pg (build full-req {:items (p/merge (p/live [1] {:on {:channel "c" :events "E"}}))})]
        (is (= ["items"] (:mergeProps pg)))
        (is (contains? (:liveProps pg) "items")))
      (is (not (contains? (build full-req {:a 1}) :liveProps))))
    (testing "a partial reload still announces the live props it leaves out"
      (let [live-b (p/live (fn [] 2) {:on {:channel "c" :events "E"}})
            pg (build (partial-req "Users/Index" :only ["a"]) {:a 1 :b live-b})]
        (is (= {:a 1} (dissoc (:props pg) :errors)))
        (is (= #{"b"} (set (keys (:liveProps pg)))))))))

(deftest live-validates-listeners
  (is (thrown? clojure.lang.ExceptionInfo (p/live 1 {})))
  (is (thrown? clojure.lang.ExceptionInfo (p/live 1 {:on []})))
  (is (thrown? clojure.lang.ExceptionInfo (p/live 1 {:on {:events "E"}})))
  (is (thrown? clojure.lang.ExceptionInfo (p/live 1 {:on {:channel "c"}})))
  (is (thrown? clojure.lang.ExceptionInfo (p/live 1 {:on {:channel "c" :events "E" :type :secret}})))
  (is (thrown? clojure.lang.ExceptionInfo (p/live 1 {:on {:channel "c" :events "E"} :throttle "5000"})))
  (is (thrown? clojure.lang.ExceptionInfo (p/live 1 {:on {:channel "c" :events "E"} :throttle -1})))
  (testing "a set of events and a non-string channel name are accepted"
    (let [l (get-in (p/live 1 {:on {:channel 7 :events #{"A"}}}) [:attrs :live :listeners 0])]
      (is (= {:channel {:name "7" :type "public"} :events ["A"]} l)))))
