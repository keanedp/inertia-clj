import Layout from '../Layout'

export default function Home({ message }) {
  return (
    <Layout>
      <h1>{message}</h1>
      <p>This page was rendered by a Ring handler returning <code>(inertia/render "Home" ...)</code>.</p>
    </Layout>
  )
}
