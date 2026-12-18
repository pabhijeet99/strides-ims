import { useEffect, useState } from 'react'
import { api } from '../api/market.js'
import { apiErrorMessage } from '../api/errors.js'
import { useAuth } from '../contexts/AuthContext.jsx'
import { useUi } from '../contexts/UiContext.jsx'
import { useFilterOptions } from '../components/FilterBar.jsx'
import { ROLE_LABELS, dateTime } from '../lib/format.js'
import DataGrid from '../components/DataGrid.jsx'
import { Badge, Card, Drawer, KV, Modal, PageHead, Status } from '../components/ui.jsx'

const ROLE_HELP = {
  ROLE_USER: 'Read dashboards, reports and the AI assistant',
  ROLE_EXECUTIVE: 'Viewer plus executive reporting',
  ROLE_ANALYST: 'Analytics, record explorer, insight review',
  ROLE_DATA_STEWARD: 'Upload workbooks, request master data changes',
  ROLE_APPROVER: 'Sign approvals (maker-checker), governance reports',
  ROLE_ADMIN: 'Users, roles, data scope, settings, audit',
}

function NewUser({ roles, onClose, onDone }) {
  const { toast } = useUi()
  const [u, setU] = useState({ firstName: '', lastName: '', email: '', password: '', role: 'ROLE_USER' })
  const [err, setErr] = useState(null)
  const save = async () => {
    try { await api.createUser(u); toast('User created', 'good'); onDone() } catch (e) { setErr(apiErrorMessage(e)) }
  }
  const set = (k) => (e) => setU((s) => ({ ...s, [k]: e.target.value }))
  return (
    <Modal title="New user" onClose={onClose} footer={<><button className="btn" onClick={onClose}>Cancel</button><button className="btn primary" onClick={save}>Create</button></>}>
      <div className="form-grid">
        {err && <div className="banner bad full">{err}</div>}
        <label className="field">First name<input value={u.firstName} onChange={set('firstName')} /></label>
        <label className="field">Last name<input value={u.lastName} onChange={set('lastName')} /></label>
        <label className="field full">Email<input type="email" value={u.email} onChange={set('email')} /></label>
        <label className="field full">Initial password<input type="password" autoComplete="new-password" value={u.password} onChange={set('password')} />
          <span className="field-help">At least 8 characters with upper and lower case, a digit and a symbol. Share it through a secure channel.</span></label>
        <label className="field full">Role<select value={u.role} onChange={set('role')}>{roles.map((r) => <option key={r.role} value={r.role}>{r.label}</option>)}</select>
          <span className="field-help">{ROLE_HELP[u.role]}</span></label>
      </div>
    </Modal>
  )
}

function UserDrawer({ u, roles, me, onClose, onDone }) {
  const { toast } = useUi()
  const fam = useFilterOptions()
  const [role, setRole] = useState(u.role)
  const [reason, setReason] = useState('')
  const [scope, setScope] = useState(null)
  const [hist, setHist] = useState([])
  useEffect(() => {
    api.getScope(u.id).then((s) => setScope(s.unrestricted ? [] : s.familyIds.map(String))).catch(() => setScope([]))
    api.entityHistory('USER', u.id).then(setHist).catch(() => {})
  }, [u.id])
  const self = u.id === me.id
  const run = async (fn, ok) => { try { await fn(); toast(ok, 'good'); onDone() } catch (e) { toast(apiErrorMessage(e), 'bad') } }
  return (
    <Drawer title={`${u.firstName} ${u.lastName}`} onClose={onClose}>
      <div className="stack">
        <KV items={[['Email', u.email], ['Role', ROLE_LABELS[u.role]], ['Status', <Status value={u.active ? 'ACTIVE' : 'INACTIVE'} />],
          ['Email verified', u.emailVerified ? 'Yes' : 'No'], ['Created', dateTime(u.createdDate)]]} />
        {self && <div className="banner info">You cannot change your own role or status.</div>}
        {!self && (<>
          <h3>Account status</h3>
          <div className="row"><button className={`btn ${u.active ? 'danger' : 'primary'}`} onClick={() => run(() => api.setStatus(u.id, !u.active), u.active ? 'User deactivated' : 'User activated')}>
            {u.active ? 'Deactivate' : 'Activate'}</button>{!u.active && <span className="muted small">Self-registered accounts start inactive until an administrator activates them.</span>}</div>
          <h3>Role</h3>
          <select value={role} onChange={(e) => setRole(e.target.value)}>{roles.map((r) => <option key={r.role} value={r.role}>{r.label}: {ROLE_HELP[r.role]}</option>)}</select>
          <label className="field">Reason <span className="req">*</span><input value={reason} onChange={(e) => setReason(e.target.value)} /></label>
          <button className="btn" disabled={role === u.role || !reason.trim()} onClick={() => run(() => api.setRole(u.id, role, reason), 'Role changed')}>Change role</button>
          <h3>Data scope</h3>
          <div className="secondary small">Limit this user to selected product families. Applies to dashboards, records, reports and the AI assistant. Empty = all families.</div>
          {scope && fam && (<>
            <select multiple size={8} value={scope} onChange={(e) => setScope([...e.target.selectedOptions].map((o) => o.value))} aria-label="Families">
              {fam.families.map((f) => <option key={f.id} value={String(f.id)}>{f.name}</option>)}
            </select>
            <div className="row"><Badge>{scope.length ? `${scope.length} families` : 'Unrestricted'}</Badge><div className="spacer" />
              <button className="btn sm ghost" onClick={() => setScope([])}>Clear</button>
              <button className="btn sm" disabled={!reason.trim()} title={!reason.trim() ? 'Enter a reason above' : ''}
                      onClick={() => run(() => api.setScope(u.id, scope.map(Number), reason), 'Data scope saved')}>Save scope</button></div>
          </>)}
        </>)}
        <h3>History</h3>
        {hist.length ? <ul className="timeline">{hist.map((h) => <li key={h.id}><b>{h.action}</b> <span className="when">{dateTime(h.changedAt)} · {h.changedBy}</span>
          {h.reason && <div className="small secondary">{h.reason}</div>}</li>)}</ul> : <div className="muted small">No changes recorded.</div>}
      </div>
    </Drawer>
  )
}

export default function AccessPage() {
  const { user } = useAuth()
  const [roles, setRoles] = useState([])
  const [tick, setTick] = useState(0)
  const [open, setOpen] = useState(null)
  const [create, setCreate] = useState(false)
  useEffect(() => { api.roles().then(setRoles).catch(() => {}) }, [])
  return (
    <>
      <PageHead title="Users & access" sub="Role-based access control with optional row-level data scope by product family">
        <button className="btn primary" onClick={() => setCreate(true)}>+ New user</button>
      </PageHead>
      <div className="grid g3" style={{ marginBottom: 8 }}>
        {roles.map((r) => <div key={r.role} className="card card-body tight small" title={ROLE_HELP[r.role]} style={{ padding: '6px 10px', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}><b>{r.label}</b> <span className="secondary">{ROLE_HELP[r.role]}</span></div>)}
      </div>
      <Card bodyClass="">
        <DataGrid fetch={(q) => api.users(q)} deps={[tick]} searchable={false} onRowClick={setOpen} fill
                  columns={[
                    { key: 'name', label: 'Name', sortable: false, render: (r) => <b>{r.firstName} {r.lastName}</b> },
                    { key: 'email', label: 'Email', sortable: false },
                    { key: 'role', label: 'Role', sortable: false, render: (r) => ROLE_LABELS[r.role] },
                    { key: 'active', label: 'Status', sortable: false, render: (r) => <Status value={r.active ? 'ACTIVE' : 'INACTIVE'} /> },
                    { key: 'createdDate', label: 'Created', sortable: false, render: (r) => dateTime(r.createdDate) },
                  ]} />
      </Card>
      {create && <NewUser roles={roles} onClose={() => setCreate(false)} onDone={() => { setCreate(false); setTick((t) => t + 1) }} />}
      {open && <UserDrawer u={open} roles={roles} me={user} onClose={() => setOpen(null)} onDone={() => { setOpen(null); setTick((t) => t + 1) }} />}
    </>
  )
}
