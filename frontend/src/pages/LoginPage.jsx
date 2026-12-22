import { useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../contexts/AuthContext.jsx'
import logoBlack from '../assets/strides-logo-black.svg'
import { apiErrorMessage } from '../api/errors.js'

const DEMO = [
  ['Administrator', 'admin@technoboost.com'], ['Executive', 'executive@technoboost.com'], ['Market analyst', 'analyst@technoboost.com'],
  ['Data steward', 'steward@technoboost.com'], ['Approver (QA)', 'approver@technoboost.com'], ['Viewer', 'viewer@technoboost.com'],
]

export default function LoginPage() {
  const { login } = useAuth()
  const navigate = useNavigate()
  const loc = useLocation()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState(null)
  const [submitting, setSubmitting] = useState(false)
  const demo = import.meta.env.DEV || import.meta.env.VITE_SHOW_DEMO_ACCOUNTS === 'true'

  const handleSubmit = async (e) => {
    e.preventDefault()
    setError(null)
    setSubmitting(true)
    try {
      await login(email, password)
      navigate(loc.state?.from || '/', { replace: true })
    } catch (err) {
      setError(apiErrorMessage(err, 'Sign-in failed'))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="auth-wrap">
      <div className="auth-hero">
        <div className="brand auth-brand"><img className="auth-logo" src={logoBlack} alt="Strides" /><div><div className="brand-name">Market Intelligence</div><div className="brand-sub">by Technoboost</div></div></div>
        <h1>US generics market performance, from the IQVIA extract to decisions.</h1>
        <ul>
          <li>Validated, reconciled Excel imports with maker-checker approval</li>
          <li>Executive dashboards, portfolio, competitor and channel analytics</li>
          <li>AI assistant that cites its sources and never changes records</li>
        </ul>
        <div className="small" style={{ opacity: 0.75 }}>Confidential client data. Access is logged.</div>
      </div>
      <div className="auth-panel">
        <form className="card card-body stack" onSubmit={handleSubmit} style={{ width: 380 }}>
          <h2>Sign in</h2>
          {error && <div className="banner bad">{error}</div>}
          <label className="field">Email<input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required autoFocus autoComplete="username" /></label>
          <label className="field">Password<input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required autoComplete="current-password" /></label>
          <button className="btn primary" type="submit" disabled={submitting} style={{ justifyContent: 'center' }}>{submitting ? 'Signing in…' : 'Sign in'}</button>
          <div className="muted small">No account? <Link to="/register">Request access</Link> (an administrator activates new accounts).</div>
          {demo && (
            <div className="banner info small" style={{ display: 'block' }}>
              <b>Local demo accounts</b> (development build only). Click to fill the email; passwords are in docs/USER_GUIDE.md.
              <div className="row wrap" style={{ marginTop: 6 }}>
                {DEMO.map(([label, mail]) => <button type="button" key={mail} className="btn sm" onClick={() => setEmail(mail)}>{label}</button>)}
              </div>
            </div>
          )}
        </form>
      </div>
    </div>
  )
}
