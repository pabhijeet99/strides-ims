import { createContext, useContext, useEffect, useState } from 'react'
import { arrow, pct, trendClass } from '../lib/format.js'

export function Card({ title, sub, actions, children, className = '', bodyClass = 'card-body' }) {
  return (
    <section className={`card ${className}`}>
      {(title || actions) && (
        <div className="card-head">
          <div>
            {title && <h2>{title}</h2>}
            {sub && <div className="sub">{sub}</div>}
          </div>
          <div className="spacer" />
          {actions}
        </div>
      )}
      <div className={bodyClass}>{children}</div>
    </section>
  )
}

/**
 * Page-level toolbar slot. Layout provides it; PageHead renders the slot element next to the page actions, and
 * shared controls (the filter toggle) portal into it so every screen shows them in the same place.
 */
export const ToolbarSlot = createContext([null, () => {}])
export const useToolbarSlot = () => useContext(ToolbarSlot)[0]

export function PageHead({ title, sub, children }) {
  const [, setSlot] = useContext(ToolbarSlot)
  return (
    <div className="page-head">
      <div className="page-title">
        <h1>{title}</h1>
        {sub && <p title={typeof sub === 'string' ? sub : undefined}>{sub}</p>}
      </div>
      <div className="spacer" />
      <div className="row page-actions">
        <div className="page-tools" ref={setSlot} />
        {children}
      </div>
    </div>
  )
}

/** Compact KPI tile: small icon + label, then value and change on one line. Hints show as a tooltip. */
export function Kpi({ label, value, delta, deltaLabel, hint, onClick, deltaFormat = pct, invert = false, icon }) {
  const cls = delta === undefined || delta === null ? '' : trendClass(invert ? -delta : delta)
  const tip = [typeof label === 'string' ? label : '', deltaLabel && delta !== undefined && delta !== null ? `${deltaFormat(delta)} ${deltaLabel}` : '', hint].filter(Boolean).join(' · ')
  return (
    <div className={`card kpi ${onClick ? 'clickable' : ''}`} onClick={onClick} role={onClick ? 'button' : undefined} title={tip || undefined}
         tabIndex={onClick ? 0 : undefined} onKeyDown={(e) => onClick && e.key === 'Enter' && onClick()}>
      <div className="kpi-top">
        {icon && <span className="kpi-ico" aria-hidden>{icon}</span>}
        <span className="label">{label}</span>
      </div>
      <div className="kpi-main">
        <span className="value">{value}</span>
        {delta !== undefined && delta !== null && (
          <span className={`delta ${cls}`}>
            <span aria-hidden>{arrow(delta)}</span>{deltaFormat(delta)}
            {deltaLabel && <span className="muted dl"> {deltaLabel}</span>}
          </span>
        )}
      </div>
      {hint && <span className="sr-only">{hint}</span>}
    </div>
  )
}

export function Skeleton({ h = 16, w = '100%', style }) {
  return <div className="skeleton" style={{ height: h, width: w, ...style }} aria-hidden />
}

export function SkeletonCards({ n = 4 }) {
  return (
    <div className="kpis">
      {Array.from({ length: n }).map((_, i) => (
        <div key={i} className="card kpi"><Skeleton h={11} w="50%" /><Skeleton h={22} w="70%" style={{ marginTop: 6 }} /></div>
      ))}
    </div>
  )
}

export function Empty({ icon = '◇', title = 'Nothing here yet', children }) {
  return (
    <div className="empty">
      <div className="em-ico" aria-hidden>{icon}</div>
      <h3>{title}</h3>
      {children && <div className="small">{children}</div>}
    </div>
  )
}

export function ErrorState({ error, onRetry }) {
  return (
    <div className="banner bad" role="alert">
      <span>⚠</span>
      <div className="spacer">{error}</div>
      {onRetry && <button className="btn sm" onClick={onRetry}>Retry</button>}
    </div>
  )
}

export function Badge({ tone, children, title }) {
  return <span className={`badge ${tone || ''}`} title={title}>{children}</span>
}

const STATUS_TONES = {
  PUBLISHED: 'good', APPROVED: 'good', ACCEPTED: 'good', MATCHED: 'good', LIVE: 'good', GROWING: 'good', NEW: 'info', LEADER: 'good',
  VALIDATED: 'info', PENDING: 'warn', PENDING_APPROVAL: 'warn', PENDING_REVIEW: 'warn', VALIDATING: 'info', CHALLENGER: 'info',
  FAILED: 'bad', REJECTED: 'bad', MISMATCH: 'bad', DISMISSED: '', SUPERSEDED: '', CANCELLED: '', DECLINING: 'bad', DISCONTINUED: 'bad',
  EXITED: 'bad', HIGH: 'bad', MEDIUM: 'warn', LOW: 'info', INFO: '', ERROR: 'bad', WARNING: 'warn', OPEN: 'warn', RESOLVED: 'good',
  ACKNOWLEDGED: 'info', ACTIVE: 'good', OK: 'good', SUCCESS: 'good', WARN: 'warn', CRITICAL: 'bad', STABLE: '', INACTIVE: '', FOLLOWER: '', NOT_PRESENT: '', DEMO: 'warn',
}
export function Status({ value }) {
  if (!value) return <span className="muted">–</span>
  return <Badge tone={STATUS_TONES[value]}>{String(value).replace(/_/g, ' ').toLowerCase()}</Badge>
}

export function Delta({ v, format = pct, invert = false }) {
  if (v === null || v === undefined) return <span className="muted">–</span>
  return <span className={`tnum ${trendClass(invert ? -v : v)}`}>{format(v)}</span>
}

export function Modal({ title, onClose, children, footer, wide }) {
  useEffect(() => {
    const k = (e) => e.key === 'Escape' && onClose?.()
    window.addEventListener('keydown', k)
    return () => window.removeEventListener('keydown', k)
  }, [onClose])
  return (
    <div className="overlay" onMouseDown={(e) => e.target === e.currentTarget && onClose?.()}>
      <div className={`modal ${wide ? 'wide' : ''}`} role="dialog" aria-modal="true" aria-label={title}>
        <div className="modal-head"><h2>{title}</h2><div className="spacer" /><button className="btn ghost icon" onClick={onClose} aria-label="Close">✕</button></div>
        <div className="modal-body">{children}</div>
        {footer && <div className="modal-foot">{footer}</div>}
      </div>
    </div>
  )
}

export function Drawer({ title, onClose, children, actions }) {
  useEffect(() => {
    const k = (e) => e.key === 'Escape' && onClose?.()
    window.addEventListener('keydown', k)
    return () => window.removeEventListener('keydown', k)
  }, [onClose])
  return (
    <>
      <div className="overlay" style={{ background: 'rgba(10,16,24,.25)' }} onMouseDown={onClose} />
      <aside className="drawer" role="dialog" aria-label={title}>
        <div className="modal-head"><h2>{title}</h2><div className="spacer" />{actions}<button className="btn ghost icon" onClick={onClose} aria-label="Close">✕</button></div>
        <div className="modal-body" style={{ flex: 1 }}>{children}</div>
      </aside>
    </>
  )
}

export function Tabs({ tabs, value, onChange }) {
  return (
    <div className="tabs" role="tablist">
      {tabs.map((t) => (
        <button key={t.id} role="tab" aria-selected={value === t.id} className={value === t.id ? 'on' : ''} onClick={() => onChange(t.id)}>
          {t.label}{t.count !== undefined && <span className="muted"> ({t.count})</span>}
        </button>
      ))}
    </div>
  )
}

export function Seg({ options, value, onChange }) {
  return (
    <div className="seg" role="group">
      {options.map((o) => (
        <button key={o.value} className={value === o.value ? 'on' : ''} aria-pressed={value === o.value} onClick={() => onChange(o.value)}>{o.label}</button>
      ))}
    </div>
  )
}

export function KV({ items }) {
  return (
    <dl className="kv">
      {items.filter(Boolean).map(([k, v]) => [<dt key={`k${k}`}>{k}</dt>, <dd key={`v${k}`}>{v ?? '–'}</dd>])}
    </dl>
  )
}

export function useDebounced(value, ms = 300) {
  const [v, setV] = useState(value)
  useEffect(() => { const t = setTimeout(() => setV(value), ms); return () => clearTimeout(t) }, [value, ms])
  return v
}

/** Electronic signature for approvals: password re-entry and explicit meaning. */
export function SignatureModal({ title, meaning, requireComment, onSign, onClose, busy }) {
  const [password, setPassword] = useState('')
  const [comment, setComment] = useState('')
  const missing = !password || (requireComment && !comment.trim())
  return (
    <Modal title={title} onClose={onClose} footer={
      <>
        <button className="btn" onClick={onClose}>Cancel</button>
        <button className={`btn ${meaning === 'Rejected' ? 'danger' : 'primary'}`} disabled={missing || busy}
                onClick={() => onSign(password, comment)}>{busy ? 'Signing…' : `Sign: ${meaning}`}</button>
      </>
    }>
      <div className="stack">
        <div className="banner info"><span>✍</span><div>Your electronic signature records your identity, the date and time, and the meaning
          <b> “{meaning}”</b>. Re-enter your password to sign. This action is recorded in the audit trail.</div></div>
        <label className="field">Password <span className="req">*</span>
          <input type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} autoFocus />
        </label>
        <label className="field">{requireComment ? <>Reason <span className="req">*</span></> : 'Comment (optional)'}
          <textarea value={comment} onChange={(e) => setComment(e.target.value)} maxLength={1000} />
        </label>
      </div>
    </Modal>
  )
}
