import Layout from '../Layout'

export default function Home({ message, ticks }) {
  return (
    <Layout>
      <h1>{message}</h1>
      <p>This page was rendered by a Ring handler returning <code>(inertia/render "Home" ...)</code>.</p>
      <div className="card">
        <strong>Server ticks: {ticks}</strong>
        <p>
          A live prop. Every 10 seconds the server broadcasts a <code>Tick</code> over a WebSocket, and
          the page reloads just this prop.
        </p>
      </div>
    </Layout>
  )
}
