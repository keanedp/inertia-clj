# Responses and props

## Responses

| Call | Result |
|---|---|
| `(inertia/render component props)` | HTML on the first visit, JSON on Inertia visits |
| `(inertia/render component props {:encrypt-history true :clear-history true :preserve-fragment true :ssr false :status 200})` | Same response, with per-response options |
| `(inertia/location url)` | Full page load to `url`: 409 + `X-Inertia-Location`, or a plain 302 for non-Inertia requests |
| any Ring redirect | 302 becomes 303 after PUT/PATCH/DELETE; a `#fragment` target becomes 409 + `X-Inertia-Redirect` |

## Prop types

| Prop | First visit | Partial reload |
|---|---|---|
| plain value or `(fn [] ...)` | sent; fns are called | sent only if requested |
| `(optional f)` | skipped | sent only if requested |
| `(defer f group)` | skipped, listed in `deferredProps`; the client fetches each group right after mount | sent when requested |
| `(always v)` | sent | always sent, even if not requested |
| `(merge v)`, `(prepend v)`, `(deep-merge v)`, with `{:match-on "id"}` | client merges instead of replacing | same, unless listed in `X-Inertia-Reset` |
| `(once f {:key .. :expires-at ..})` | skipped while the client holds a copy | sent when requested |
| `(scroll f {:meta (fn [v] {:current-page .. :next-page ..})})` | infinite-scroll prop, appends under `data` | same |
| `(live v {:on {:channel .. :events ..}})` | sent, with its listeners in `liveProps`; the client refreshes it when an event arrives | same |

These constructors compose, so `(merge (defer f))` and `(live (defer f) {...})` are valid. `defer` and `optional` require a fn. Nested fns inside a prop's value are resolved too. Dot paths such as `only: ['auth.user']` resolve only the selected branch.

See the [`inertia.core`](inertia.core.html) API reference for each constructor's options.

## Live props

A live prop refreshes itself whenever a broadcast event arrives. The server lists which channels and events each live prop listens on. The client subscribes through a transport, and on each event it runs a partial reload for the props listening to that event, which `wrap-inertia` answers as usual.

```clojure
(inertia/render "Orders/Show"
  {:order (inertia/live (fn [] (find-order id))
                        {:on [{:channel (str "orders." id) :type :private :events ["OrderUpdated" "OrderShipped"]}]
                         :throttle 5000})})
```

- `:on` takes one listener map or a seq of them. `:type` is `:public` (the default), `:private`, `:presence` or `:encrypted-private`. Channel names are unprefixed, so the client's transport adds whatever prefix its broadcaster expects.
- `:throttle` sets the minimum number of milliseconds between refreshes of this prop.
- A deferred or optional live prop is announced before its value is sent. The client refreshes it only after the page has loaded it.

Broadcasting is up to your app. The usual setup for a single instance is a WebSocket served by the app itself, plus a small custom `LiveTransport` on the client. `examples/react-vite` has a minimal one: Jetty serves a WebSocket at `/ws` (`server/example/live.clj`), and `src/live.js` routes its messages to Inertia.

Once you run several instances, an event has to reach clients connected to any of them. Relay events between instances (for example with Redis pub/sub), or hand the sockets to a Pusher-protocol service (Pusher, Ably, self-hosted Soketi). With such a service, publish events over its HTTP API and use Echo with Inertia's `echo()` transport on the client.

To push new values instead of triggering a reload, put `(inertia/live-payload "OrderUpdated" {"order" order})` in the event's payload. The client writes those props straight into the page. It ignores any prop that doesn't listen for the event.
