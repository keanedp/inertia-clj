import { Link, usePage } from '@inertiajs/react'

export default function Layout({ children }) {
  const { props, flash } = usePage()

  return (
    <>
      <nav>
        <strong>{props.appName}</strong>
        <Link href="/">Home</Link>
        <Link href="/users">Users</Link>
        <Link href="/users/create">New user</Link>
        <a href="/external" data-testid="external">External (409 location)</a>
        <span className="spacer" />
        <span>{props.auth?.user?.name}</span>
      </nav>
      <main>
        {flash?.message && <p className="flash" data-testid="flash">{flash.message}</p>}
        {children}
      </main>
    </>
  )
}
