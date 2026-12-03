import { Deferred, Link, router } from '@inertiajs/react'
import Layout from '../../Layout'

export default function UsersIndex({ users, stats, permissions }) {
  return (
    <Layout>
      <h1>Users</h1>
      <ul>
        {users.map((u) => (
          <li key={u.id}>
            {u.name} ({u.email}){' '}
            <Link href={`/users/${u.id}`} method="delete" as="button">Delete</Link>
          </li>
        ))}
      </ul>

      <div className="card">
        <h2>Stats (deferred prop)</h2>
        <Deferred data="stats" fallback={<p data-testid="stats-loading">Loading stats…</p>}>
          <p data-testid="stats">{stats?.count} users, generated at {stats?.generatedAt}</p>
        </Deferred>
      </div>

      <div className="card">
        <h2>Permissions (optional prop)</h2>
        {permissions ? (
          <p data-testid="permissions">{permissions.join(', ')}</p>
        ) : (
          <button onClick={() => router.reload({ only: ['permissions'] })}>Load permissions</button>
        )}
      </div>
    </Layout>
  )
}
