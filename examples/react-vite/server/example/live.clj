(ns example.live
  "A minimal broadcaster for live props: Jetty serves a WebSocket at /ws, and a
  ticker bumps a counter every 10 seconds and broadcasts a `Tick` event on the
  public `ticks` channel. The client's transport (src/live.js) hands the event
  to Inertia, which reloads the props that listen for it.

  Serving the socket from the app itself, as here, is the usual setup for a
  single Clojure instance. This demo sends every event to every socket and lets
  the client filter by channel. A real app would track subscriptions per channel
  and authorize private ones.

  Once you run several instances, events must reach clients connected to any of
  them: relay them between instances (e.g. Redis pub/sub), or hand the sockets
  to a Pusher-protocol service (Pusher, Ably, self-hosted Soketi), publish over
  its HTTP API, and use Echo with Inertia's echo() transport on the client."
  (:require [jsonista.core :as j]
            [ring.websocket :as ws])
  (:import (java.util.concurrent Executors TimeUnit)))

(defonce ticks (atom 0))
(defonce ^:private sockets (atom #{}))

(defn broadcast!
  "Sends `event` on `channel` to every open socket. `payload` may carry
  `(inertia/live-payload ...)` to push values instead of triggering a reload."
  ([channel event] (broadcast! channel event {}))
  ([channel event payload]
   (let [msg (j/write-value-as-string {"channel" channel "event" event "payload" payload})]
     (doseq [s @sockets]
       (when (ws/open? s)
         ;; Closing a socket whose send failed makes the client reconnect
         ;; and refresh, instead of silently missing every later event.
         (ws/send s msg
                  (fn [])
                  (fn [e]
                    (println "ws send failed, closing socket:" (ex-message e))
                    (swap! sockets disj s)
                    (ws/close s))))))))

(defn ws-handler [req]
  (if (ws/upgrade-request? req)
    {::ws/listener {:on-open (fn [s] (swap! sockets conj s))
                    :on-close (fn [s _code _reason] (swap! sockets disj s))
                    :on-error (fn [s e]
                                (println "ws error:" (ex-message e))
                                (swap! sockets disj s))}}
    {:status 400 :headers {} :body "Expected a WebSocket upgrade."}))

(defonce ^:private ticker (atom nil))

(defn start-ticker! []
  (when-not @ticker
    (let [ex (Executors/newSingleThreadScheduledExecutor)]
      (.scheduleAtFixedRate ex
                            (fn []
                              (try
                                (swap! ticks inc)
                                (broadcast! "ticks" "Tick")
                                (catch Throwable e (println "tick failed:" (ex-message e)))))
                            10 10 TimeUnit/SECONDS)
      (reset! ticker ex))))
