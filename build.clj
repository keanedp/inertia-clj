(ns build
  (:require [clojure.tools.build.api :as b]
            [deps-deploy.deps-deploy :as dd]))

(def lib 'io.github.keanedp/inertia-clj)
(def version "0.1.0")
(def class-dir "target/classes")
(def jar-file (format "target/%s-%s.jar" (name lib) version))
(def basis (delay (b/create-basis {:project "deps.edn"})))
(def repo-url "https://github.com/keanedp/inertia-clj")

(defn clean [_]
  (b/delete {:path "target"}))

(defn jar [_]
  (clean nil)
  (b/write-pom {:class-dir class-dir
                :lib lib
                :version version
                :basis @basis
                :src-dirs ["src"]
                ;; :scm ties the jar to its tag; Clojars links it and cljdoc needs it.
                :scm {:url repo-url
                      :connection "scm:git:https://github.com/keanedp/inertia-clj.git"
                      :developerConnection "scm:git:ssh://git@github.com/keanedp/inertia-clj.git"
                      :tag (str "v" version)}
                :pom-data [[:description "A Ring adapter for Inertia.js v3."]
                           [:url repo-url]
                           [:licenses
                            [:license
                             [:name "MIT License"]
                             [:url "https://opensource.org/licenses/MIT"]]]]})
  (b/copy-dir {:src-dirs ["src"] :target-dir class-dir})
  (b/jar {:class-dir class-dir :jar-file jar-file})
  (println "Wrote" jar-file))

(defn deploy
  "Builds the jar and publishes it to Clojars. Reads CLOJARS_USERNAME and
  CLOJARS_PASSWORD (a deploy token) from the environment."
  [_]
  (jar nil)
  (dd/deploy {:installer :remote
              :artifact (b/resolve-path jar-file)
              :pom-file (b/pom-path {:lib lib :class-dir class-dir})}))
