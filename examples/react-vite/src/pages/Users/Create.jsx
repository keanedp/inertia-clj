import { useForm } from '@inertiajs/react'
import Layout from '../../Layout'

export default function UsersCreate() {
  const { data, setData, post, processing, errors } = useForm({ name: '', email: '' })

  function submit(e) {
    e.preventDefault()
    post('/users')
  }

  return (
    <Layout>
      <h1>New user</h1>
      <form onSubmit={submit}>
        <label htmlFor="name">Name</label>
        <input id="name" value={data.name} onChange={(e) => setData('name', e.target.value)} />
        {errors.name && <div className="error" data-testid="error-name">{errors.name}</div>}

        <label htmlFor="email">Email</label>
        <input id="email" value={data.email} onChange={(e) => setData('email', e.target.value)} />
        {errors.email && <div className="error" data-testid="error-email">{errors.email}</div>}

        <div>
          <button type="submit" disabled={processing}>Create</button>
        </div>
      </form>
    </Layout>
  )
}
