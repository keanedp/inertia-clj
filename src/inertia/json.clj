(ns inertia.json
  (:require [jsonista.core :as j]))

(def ^:private mapper
  (j/object-mapper {:encode-key-fn (fn [k] (if (keyword? k) (subs (str k) 1) (str k)))}))

(defn encode
  "Default encoder: jsonista. Pass `:json-encode` to `wrap-inertia` to use
  another library."
  [x]
  (j/write-value-as-string x mapper))

(defn decode
  "String keys, so prop names round-trip exactly."
  [s]
  (j/read-value s))
