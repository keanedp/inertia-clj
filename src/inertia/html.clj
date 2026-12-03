(ns inertia.html
  (:require [clojure.string :as str]))

(defn escape-json
  "Makes a JSON string safe inside a <script> element. Only characters that
  can appear inside JSON strings are rewritten, as \\u escapes, which the
  browser leaves alone and JSON.parse decodes. HTML entities would not work
  here: a browser does not decode them inside <script>."
  [json]
  (str/escape json {\< "\\u003c"
                    \> "\\u003e"
                    \& "\\u0026"
                      "\\u2028"
                      "\\u2029"}))

(defn escape-attr [s]
  (str/escape (str s) {\& "&amp;" \" "&quot;" \< "&lt;" \> "&gt;"}))

(defn page-script
  "The v3 initial-page element: a JSON script whose data-page names the root id."
  [page-json id]
  (str "<script data-page=\"" (escape-attr id) "\" type=\"application/json\">"
       (escape-json page-json)
       "</script>"))

(defn root-div [id]
  (str "<div id=\"" (escape-attr id) "\"></div>"))

(defn body
  "Script element followed by the empty root element the client mounts into."
  [page-json id]
  (str (page-script page-json id) (root-div id)))
