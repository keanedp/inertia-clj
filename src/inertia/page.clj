(ns inertia.page
  "Builds the Inertia v3 page object from a Ring request and a set of props.
  Pure: no I/O beyond calling the prop fns that end up in the response."
  (:require [clojure.string :as str]
            [inertia.props :as p]))

;; ---------------------------------------------------------------------------
;; Request helpers

(defn header [req h]
  (get-in req [:headers h]))

(defn inertia-request? [req]
  (= "true" (header req "x-inertia")))

(defn- header-list [req h]
  (when-let [v (header req h)]
    (let [xs (->> (str/split v #",") (map str/trim) (remove str/blank?))]
      (when (seq xs) (vec xs)))))

(defn request-url
  "Path plus query string, as the page object's `url`."
  [req]
  (str (:uri req) (when-let [q (:query-string req)] (str "?" q))))

;; ---------------------------------------------------------------------------
;; Keys and paths

(defn key->str [k]
  (cond (keyword? k) (subs (str k) 1)
        :else (str k)))

(defn- split-path [s] (str/split s #"\."))

(defn- find-key
  "The key in map `m` whose string form is `seg`, or nil."
  [m seg]
  (some (fn [k] (when (= seg (key->str k)) k)) (keys m)))

;; ---------------------------------------------------------------------------
;; Resolution

(defn- resolve-shallow [v]
  (loop [v v]
    (cond (p/prop? v) (recur (:value v))
          (fn? v) (recur (v))
          :else v)))

(defn deep-resolve
  "Resolves fns and nested `Prop`s anywhere inside `v`."
  [v]
  (let [v (resolve-shallow v)]
    (cond (map? v) (persistent! (reduce-kv (fn [m k x] (assoc! m k (deep-resolve x))) (transient {}) v))
          (vector? v) (mapv deep-resolve v)
          (sequential? v) (mapv deep-resolve v)
          :else v)))

(defn- select-path
  "Resolves only what lies on `segs` below `v`; returns the pruned value."
  [v segs]
  (if (empty? segs)
    (deep-resolve v)
    (let [v (resolve-shallow v)]
      (if-let [k (and (map? v) (find-key v (first segs)))]
        {k (select-path (get v k) (rest segs))}
        (if (map? v) {} v)))))

(defn- deep-merge-maps [a b]
  (if (and (map? a) (map? b))
    (merge-with deep-merge-maps a b)
    b))

(defn- dissoc-path [v segs]
  (cond (not (map? v)) v
        (= 1 (count segs)) (if-let [k (find-key v (first segs))] (dissoc v k) v)
        :else (if-let [k (find-key v (first segs))]
                (update v k dissoc-path (rest segs))
                v)))

(defn- resolve-included
  "Resolves a top-level prop, narrowed to the requested sub-paths and with
  excluded sub-paths removed."
  [v only-subpaths except-subpaths]
  (let [resolved (if (seq only-subpaths)
                   (reduce deep-merge-maps {} (map #(select-path v %) only-subpaths))
                   (deep-resolve v))]
    (reduce dissoc-path resolved except-subpaths)))

;; ---------------------------------------------------------------------------
;; Metadata

(defn- merge-meta [acc ks prop reset?]
  (let [{:keys [merge match-on scroll]} (:attrs prop)]
    (if (or (nil? merge) reset?)
      acc
      (let [path (if scroll (str ks "." (:data-key scroll)) ks)
            kind ({:append :mergeProps :prepend :prependProps :deep :deepMergeProps} merge)]
        (cond-> (update acc kind (fnil conj []) path)
          (seq match-on) (update :matchPropsOn (fnil into []) (map #(str path "." %) match-on)))))))

(defn- scroll-meta [acc ks prop value reset?]
  (if-let [{:keys [meta]} (get-in prop [:attrs :scroll])]
    (let [m (if (fn? meta) (meta value) meta)]
      (assoc-in acc [:scrollProps ks]
                (cond-> {:pageName (get m :page-name "page")
                         :previousPage (:previous-page m)
                         :nextPage (:next-page m)
                         :currentPage (:current-page m)}
                  reset? (assoc :reset true))))
    acc))

(defn- once-meta [acc ks prop]
  (if-let [{:keys [key expires-at]} (get-in prop [:attrs :once])]
    (assoc-in acc [:onceProps (or key ks)] {:prop ks :expiresAt expires-at})
    acc))

(defn- live-props
  "`liveProps` for every live prop in `all`, sent or not: the client needs the
  listeners of a deferred, held or optional prop before its value arrives."
  [all]
  (not-empty
   (reduce-kv (fn [m k v]
                (if-let [live (and (p/prop? v) (get-in v [:attrs :live]))]
                  (assoc m (key->str k) live)
                  m))
              {} all)))

;; ---------------------------------------------------------------------------
;; Page

(defn partial-reload?
  "True when the request is a partial reload of `component`. A partial reload
  aimed at a different component is answered as a full visit."
  [req component]
  (and (inertia-request? req)
       (= component (header req "x-inertia-partial-component"))))

(defn- group-paths
  "{top-level-key [sub-path-segs ...]} for a list of dot paths."
  [paths]
  (reduce (fn [m path]
            (let [[top & more] (split-path path)]
              (update m top (fnil conj []) (vec more))))
          {} paths))

(defn build-page
  "Returns the page object (a map with keyword keys) for `component`.

  opts:
    :props       the handler's props
    :shared      shared props; handler props win on key collisions
    :errors      validation errors map (nil means {})
    :version     asset version string
    :flash       flash data map, emitted only when non-empty
    :encrypt-history, :clear-history, :preserve-fragment  booleans"
  [req component {:keys [props shared errors version flash
                         encrypt-history clear-history preserve-fragment]}]
  (let [all (merge {:errors (p/always (or errors {}))} shared props)
        partial? (partial-reload? req component)
        only (when partial? (some-> (header-list req "x-inertia-partial-data") group-paths))
        except (when partial? (some-> (header-list req "x-inertia-partial-except") group-paths))
        reset (set (header-list req "x-inertia-reset"))
        held-once (set (header-list req "x-inertia-except-once-props"))
        step
        (fn [acc k v]
          (let [ks (key->str k)
                prop (p/->prop v)
                {:keys [always optional defer once]} (:attrs prop)
                once-key (or (:key once) ks)
                reset? (contains? reset ks)
                ;; Sub-paths: [] in the list means "the whole prop".
                only-sub (get only ks)
                except-sub (get except ks)
                whole-excluded? (some empty? except-sub)
                include
                (cond
                  always :yes
                  (not partial?) (cond optional :no
                                       defer :defer
                                       (and once (contains? held-once once-key)
                                            (not (:fresh? once)) (not reset?)) :held
                                       :else :yes)
                  (and only (nil? only-sub)) :no
                  whole-excluded? :no
                  :else :yes)]
            (case include
              :no acc
              :defer (update-in acc [:deferredProps defer] (fnil conj []) ks)
              :held (once-meta acc ks prop)
              :yes (let [subs-only (when-not (some empty? only-sub) (seq only-sub))
                         subs-except (when-not (or always whole-excluded?) (seq except-sub))
                         value (if always
                                 (deep-resolve prop)
                                 (resolve-included prop subs-only subs-except))]
                     (-> acc
                         (assoc-in [:props k] value)
                         (merge-meta ks prop reset?)
                         (scroll-meta ks prop value reset?)
                         (once-meta ks prop))))))
        acc (reduce-kv step {:props {}} all)
        shared-keys (->> (keys shared) (map key->str) (filter #(find-key (:props acc) %)) vec)
        live (live-props all)]
    (cond-> (merge {:component component
                    :props (:props acc)
                    :url (request-url req)
                    :version (or version "")}
                   (dissoc acc :props))
      (seq shared-keys) (assoc :sharedProps shared-keys)
      live (assoc :liveProps live)
      (seq flash) (assoc :flash flash)
      encrypt-history (assoc :encryptHistory true)
      clear-history (assoc :clearHistory true)
      preserve-fragment (assoc :preserveFragment true))))
