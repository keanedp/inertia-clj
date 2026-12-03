(ns inertia.props
  "Prop types for Inertia v3 responses.

  A prop value is either a plain value, a 0-arity fn (evaluated only when the
  prop is included in the response), or a `Prop` built by the constructors
  below. Constructors compose, so `(merge (defer f))` is a deferred prop that
  the client appends to once it arrives."
  (:refer-clojure :exclude [merge]))

(defrecord Prop [value attrs])

(defn prop? [x] (instance? Prop x))

(defn ->prop
  "Coerces any prop value to a `Prop`."
  [x]
  (if (prop? x) x (->Prop x {})))

(defn- with-attrs [x attrs]
  (update (->prop x) :attrs clojure.core/merge attrs))

(defn- require-fn! [ctor x]
  (let [v (:value (->prop x))]
    (when-not (fn? v)
      (throw (ex-info (str "inertia.props/" ctor " needs a 0-arity fn; a computed value would not save any work.")
                      {:ctor ctor :value v})))))

(defn- ->vec [x]
  (cond (nil? x) nil
        (sequential? x) (vec x)
        :else [x]))

(defn optional
  "Skipped on full visits and not announced. Sent only when a partial reload
  asks for it, e.g. `router.reload({only: ['permissions']})`."
  [f]
  (require-fn! "optional" f)
  (with-attrs f {:optional true}))

(defn always
  "Sent on every response, including partial reloads that did not ask for it."
  [v]
  (with-attrs v {:always true}))

(defn defer
  "Skipped on full visits and listed in the page's `deferredProps` under
  `group`. The client fetches each group with an automatic partial reload
  after the page mounts."
  ([f] (defer f "default"))
  ([f group]
   (require-fn! "defer" f)
   (with-attrs f {:defer (name group)})))

(defn merge
  "The client appends this prop to its current value instead of replacing it.
  `:match-on` names the field (or fields) used to replace existing items."
  ([v] (merge v nil))
  ([v {:keys [match-on]}]
   (with-attrs v {:merge :append :match-on (->vec match-on)})))

(defn prepend
  "Like `merge`, but the client prepends."
  ([v] (prepend v nil))
  ([v {:keys [match-on]}]
   (with-attrs v {:merge :prepend :match-on (->vec match-on)})))

(defn deep-merge
  "The client deep-merges this prop into its current value. `:match-on` paths
  are relative to the prop, e.g. \"data.id\"."
  ([v] (deep-merge v nil))
  ([v {:keys [match-on]}]
   (with-attrs v {:merge :deep :match-on (->vec match-on)})))

(defn once
  "Resolved once and remembered by the client; later full visits skip it while
  the client still holds an unexpired copy.

  Options:
    :key         client cache key (defaults to the prop name)
    :expires-at  epoch millis, or nil for no expiry
    :fresh?      always resolve and replace the client's copy"
  ([f] (once f nil))
  ([f {:keys [key expires-at fresh?]}]
   (with-attrs f {:once {:key (some-> key name) :expires-at expires-at :fresh? (boolean fresh?)}})))

(defn scroll
  "An infinite-scroll prop. The client appends items found under `:data-key`
  (default \"data\") and uses the scroll metadata to request more pages.

  `:meta` is a map, or a fn of the resolved value, returning any of
  :page-name, :previous-page, :next-page, :current-page."
  ([f] (scroll f nil))
  ([f {:keys [data-key meta]}]
   (with-attrs f {:merge :append
                  :scroll {:data-key (or data-key "data") :meta meta}})))
