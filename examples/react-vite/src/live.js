// A minimal Inertia LiveTransport over one plain WebSocket to the Clojure
// server (server/example/live.clj). The server sends every event as
// {channel, event, payload} to every socket; this transport routes each one
// to the handlers Inertia subscribed for that channel and event.
//
// The socket opens on the first subscribe, so SSR never touches WebSocket.

const handlers = new Map() // "channel\0event" -> Set of handlers
const statusListeners = new Set()
let socket = null

const key = (channel, event) => `${channel}\u0000${event}`

function setStatus(connected) {
  statusListeners.forEach((callback) => {
    try {
      callback(connected)
    } catch (error) {
      console.error('live: status listener failed', error)
    }
  })
}

function connect() {
  const protocol = location.protocol === 'https:' ? 'wss:' : 'ws:'
  socket = new WebSocket(`${protocol}//${location.host}/ws`)

  socket.onopen = () => setStatus(true)
  socket.onmessage = (message) => {
    let data
    try {
      data = JSON.parse(message.data)
    } catch (error) {
      console.error('live: ignoring a message that is not JSON', error)
      return
    }
    // One failing handler must not keep the others from seeing the event.
    handlers.get(key(data.channel, data.event))?.forEach((handler) => {
      try {
        handler(data.payload)
      } catch (error) {
        console.error('live: handler failed', error)
      }
    })
  }
  // Inertia refreshes every live prop once we report a reconnect, so ticks
  // missed while the server was down are picked up.
  socket.onclose = () => {
    setStatus(false)
    setTimeout(connect, 2000)
  }
}

export const transport = {
  subscribe(channel, event, handler) {
    if (!socket) connect()
    const k = key(channel.name, event)
    if (!handlers.has(k)) handlers.set(k, new Set())
    handlers.get(k).add(handler)
    return () => handlers.get(k)?.delete(handler)
  },

  onStatusChange(callback) {
    statusListeners.add(callback)
    return () => statusListeners.delete(callback)
  },
}
