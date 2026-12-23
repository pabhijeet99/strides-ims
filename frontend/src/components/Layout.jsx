import { useEffect, useRef, useState } from 'react'
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../contexts/AuthContext.jsx'
import { useUi } from '../contexts/UiContext.jsx'
import { api } from '../api/market.js'
import { perms } from '../lib/roles.js'
import { ROLE_LABELS, dateTime } from '../lib/format.js'
import logoWhite from '../assets/strides-logo-white.svg'
import logoBlack from '../assets/strides-logo-black.svg'
import logoMark from '../assets/strides-mark.svg'
import { ToolbarSlot, useDebounced } from './ui.jsx'

const NAV = [
  { section: 'Insight' },
  { to: '/', label: 'Executive dashboard', ico: '◧', end: true },
  { to: '/business-insights', label: 'Business insights', ico: '❖' },
  { to: '/portfolio', label: 'Product portfolio', ico: '▦' },
  { to: '/no-presence', label: 'No presence SKUs', ico: '○' },
  { to: '/competitors', label: 'Competitors', ico: '⚑' },
  { to: '/channels', label: 'Channels', ico: '⇶' },
  { to: '/intelligence', label: 'Market intelligence', ico: '◎' },
  { to: '/assistant', label: 'AI assistant', ico: '✦' },
  { to: '/insights', label: 'AI insights', ico: '✧' },
  { section: 'Data' },
  { to: '/records', label: 'Record explorer', ico: '☰', perm: 'records' },
  { to: '/master-data', label: 'Master data', ico: '◫' },
  { to: '/imports', label: 'Excel imports', ico: '⇪', perm: 'imports' },
  { to: '/data-quality', label: 'Data quality', ico: '✓', perm: 'imports' },
  { to: '/reports', label: 'Reports', ico: '⎙' },
  { section: 'Governance' },
  { to: '/approvals', label: 'Approvals', ico: '✍', badge: 'approvals' },
  { to: '/audit', label: 'Audit trail', ico: '⌚', perm: 'governance' },
  { to: '/users', label: 'Users & access', ico: '☺', perm: 'admin' },
  { to: '/settings', label: 'Settings', ico: '⚙', perm: 'admin' },
]

const CRUMB_NAMES = {
  portfolio: 'Product portfolio', 'no-presence': 'No presence SKUs', 'business-insights': 'Business insights', competitors: 'Competitors', channels: 'Channels', intelligence: 'Market intelligence',
  assistant: 'AI assistant', insights: 'AI insights', records: 'Record explorer', 'master-data': 'Master data',
  imports: 'Excel imports', 'data-quality': 'Data quality', reports: 'Reports', approvals: 'Approvals', audit: 'Audit trail',
  users: 'Users & access', settings: 'Settings', notifications: 'Notifications',
}

function Breadcrumbs() {
  const { pathname } = useLocation()
  const parts = pathname.split('/').filter(Boolean)
  return (
    <nav className="crumbs" aria-label="Breadcrumb">
      <Link to="/">Home</Link>
      {parts.map((p, i) => {
        const to = '/' + parts.slice(0, i + 1).join('/')
        const name = CRUMB_NAMES[p] || decodeURIComponent(p).replace(/-/g, ' ')
        const last = i === parts.length - 1
        return [<span key={`s${i}`} className="sep">/</span>, last
          ? <span key={to} className="current" aria-current="page">{name}</span>
          : <Link key={to} to={to}>{name}</Link>]
      })}
    </nav>
  )
}

function GlobalSearch() {
  const [q, setQ] = useState('')
  const dq = useDebounced(q, 250)
  const [items, setItems] = useState([])
  const [open, setOpen] = useState(false)
  const [sel, setSel] = useState(0)
  const nav = useNavigate()
  const box = useRef(null)
  useEffect(() => {
    if (dq.trim().length < 2) { setItems([]); return }
    api.search(dq).then((r) => { setItems(r); setSel(0) }).catch(() => setItems([]))
  }, [dq])
  useEffect(() => {
    const k = (e) => { if ((e.ctrlKey || e.metaKey) && e.key === 'k') { e.preventDefault(); box.current?.querySelector('input')?.focus() } }
    window.addEventListener('keydown', k)
    return () => window.removeEventListener('keydown', k)
  }, [])
  const go = (it) => { setOpen(false); setQ(''); nav(it.route) }
  return (
    <div className="search" ref={box} onBlur={(e) => !box.current.contains(e.relatedTarget) && setOpen(false)}>
      <span className="glass" aria-hidden>⌕</span>
      <input type="search" value={q} placeholder="Search families, companies, molecules, NDCs…  (Ctrl+K)" aria-label="Global search"
             onFocus={() => setOpen(true)} onChange={(e) => { setQ(e.target.value); setOpen(true) }}
             onKeyDown={(e) => {
               if (e.key === 'ArrowDown') setSel((s) => Math.min(s + 1, items.length - 1))
               if (e.key === 'ArrowUp') setSel((s) => Math.max(s - 1, 0))
               if (e.key === 'Enter' && items[sel]) go(items[sel])
             }} />
      {open && q.trim().length >= 2 && (
        <div className="search-pop" role="listbox">
          {items.length === 0 && <div className="muted small" style={{ padding: 10 }}>No matches</div>}
          {items.map((it, i) => (
            <div key={`${it.kind}${it.id}`} tabIndex={-1} role="option" aria-selected={i === sel}
                 className={`search-item ${i === sel ? 'on' : ''}`} onMouseDown={() => go(it)}>
              <span className="kind">{it.kind}</span><span>{it.label}</span>
            </div>
          ))}
        </div>
      )}
    </div>
  )
}

function Bell() {
  const [open, setOpen] = useState(false)
  const [data, setData] = useState({ items: [], unread: 0 })
  const nav = useNavigate()
  const load = () => api.notifications().then(setData).catch(() => {})
  useEffect(() => { load(); const t = setInterval(load, 60000); return () => clearInterval(t) }, [])
  return (
    <div style={{ position: 'relative' }}>
      <button className="btn ghost icon icon-btn" aria-label={`Notifications, ${data.unread} unread`} onClick={() => { setOpen((o) => !o); load() }}>
        🔔{data.unread > 0 && <span className="dot-badge">{data.unread > 99 ? '99+' : data.unread}</span>}
      </button>
      {open && (
        <div className="popover" onMouseLeave={() => setOpen(false)}>
          <div className="row" style={{ padding: '10px 14px', borderBottom: '1px solid var(--border)' }}>
            <b>Notifications</b><div className="spacer" />
            <button className="btn sm ghost" onClick={() => api.readAllNotifications().then(load)}>Mark all read</button>
          </div>
          {data.items.length === 0 && <div className="empty small">You are all caught up.</div>}
          {data.items.map((n) => (
            <div key={n.id} className={`pop-item ${n.read ? '' : 'unread'}`}
                 onClick={() => { api.readNotification(n.id).then(load); setOpen(false); if (n.link) nav(n.link) }}>
              <div style={{ fontWeight: n.read ? 400 : 600 }}>{n.title}</div>
              {n.message && <div className="secondary small">{n.message}</div>}
              <div className="muted small">{dateTime(n.createdAt)}</div>
            </div>
          ))}
        </div>
      )}
    </div>
  )
}

export default function Layout() {
  const { user, logout } = useAuth()
  const { theme, toggleTheme } = useUi()
  const [collapsed, setCollapsed] = useState(false)
  const [mobile, setMobile] = useState(false)
  const slot = useState(null)
  const [pending, setPending] = useState(0)
  const [menu, setMenu] = useState(false)
  const loc = useLocation()
  const p = perms(user)
  useEffect(() => { setMobile(false) }, [loc.pathname])
  useEffect(() => { api.pendingCount().then((r) => setPending(r.pending)).catch(() => {}) }, [loc.pathname])

  return (
    <div className={`shell ${collapsed ? 'collapsed' : ''} ${mobile ? 'mobile-open' : ''}`}>
      <aside className="sidebar" aria-label="Main navigation">
        <div className="brand">
          <img className="brand-logo brand-text logo-light-mode" src={logoBlack} alt="Strides" />
          <img className="brand-logo brand-text logo-dark-mode" src={logoWhite} alt="Strides" />
          <img className="brand-mark-img" src={logoMark} alt="Strides" />
          <div className="brand-text"><div className="brand-name">Market Intelligence</div><div className="brand-sub">IQVIA US generics · by Technoboost</div></div>
        </div>
        {NAV.filter((n) => !n.perm || p[n.perm]).map((n, i) => n.section
          ? <div key={`sec${i}`} className="nav-section">{n.section}</div>
          : (
            <NavLink key={n.to} to={n.to} end={n.end} className="nav-link" title={n.label}>
              <span className="ico" aria-hidden>{n.ico}</span><span className="nav-label">{n.label}</span>
              {n.badge === 'approvals' && pending > 0 && <span className="count">{pending}</span>}
            </NavLink>
          ))}
        <div className="sidebar-foot brand-text">Confidential · internal use only</div>
      </aside>
      <div className="main">
        <header className="topbar">
          <button className="btn ghost icon" aria-label="Toggle navigation" onClick={() => (window.innerWidth < 820 ? setMobile((m) => !m) : setCollapsed((c) => !c))}>☰</button>
          <Breadcrumbs />
          <div className="spacer" />
          <GlobalSearch />
          <button className="btn ghost icon" onClick={toggleTheme} aria-label={`Switch to ${theme === 'dark' ? 'light' : 'dark'} mode`} title="Light / dark">
            {theme === 'dark' ? '☀' : '☾'}
          </button>
          <Bell />
          <div style={{ position: 'relative' }}>
            <button className="btn ghost" onClick={() => setMenu((m) => !m)} aria-haspopup="menu" aria-expanded={menu}>
              <span style={{ width: 26, height: 26, borderRadius: 13, background: 'var(--accent-soft)', color: 'var(--accent-strong)', display: 'grid', placeItems: 'center', fontWeight: 700, fontSize: 12 }}>
                {(user?.firstName?.[0] || '') + (user?.lastName?.[0] || '')}
              </span>
              <span className="nav-label small" style={{ textAlign: 'left', lineHeight: 1.15 }}>{user?.firstName}<br /><span className="muted">{ROLE_LABELS[user?.role]}</span></span>
            </button>
            {menu && (
              <div className="popover" style={{ width: 240 }} onMouseLeave={() => setMenu(false)} role="menu">
                <div style={{ padding: '12px 14px' }}><b>{user?.firstName} {user?.lastName}</b><div className="muted small">{user?.email}</div></div>
                <Link className="pop-item" style={{ display: "block", color: "inherit" }} role="menuitem" to="/profile" onClick={() => setMenu(false)}>My profile</Link>
                <Link className="pop-item" style={{ display: "block", color: "inherit" }} role="menuitem" to="/notifications" onClick={() => setMenu(false)}>Notifications</Link>
                <div className="pop-item" role="menuitem" onClick={logout}>Sign out</div>
              </div>
            )}
          </div>
        </header>
        <ToolbarSlot.Provider value={slot}><div className="content"><Outlet /></div></ToolbarSlot.Provider>
      </div>
    </div>
  )
}
