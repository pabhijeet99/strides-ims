import { Navigate, useLocation } from 'react-router-dom'
import { useAuth } from '../contexts/AuthContext.jsx'
import { perms } from '../lib/roles.js'
import { Empty } from './ui.jsx'

/** Requires a signed-in user; `requireAdmin` (starter) or `perm` (a key of perms()) restricts further. */
export default function ProtectedRoute({ children, requireAdmin = false, perm }) {
  const { user, loading, isAdmin } = useAuth()
  const loc = useLocation()

  if (loading) {
    return <div className="center muted" style={{ padding: 60 }}>Loading…</div>
  }
  if (!user) {
    return <Navigate to="/login" replace state={{ from: loc.pathname + loc.search }} />
  }
  if ((requireAdmin && !isAdmin) || (perm && !perms(user)[perm])) {
    return <Empty icon="🔒" title="You do not have access to this page">Ask an administrator if you need this permission.</Empty>
  }
  return children
}
