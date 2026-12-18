import { useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { api } from '../api/market.js'
import { apiErrorMessage } from '../api/errors.js'
import { useAuth } from '../contexts/AuthContext.jsx'
import { useUi } from '../contexts/UiContext.jsx'
import { perms } from '../lib/roles.js'
import { dateTime } from '../lib/format.js'
import DataGrid from '../components/DataGrid.jsx'
import { Card, Drawer, ErrorState, KV, PageHead, Seg, SignatureModal, Skeleton, Status } from '../components/ui.jsx'

const TYPE_LABEL = {
  IMPORT_PUBLISH: 'Publish dataset', MASTER_CREATE: 'Create master record', MASTER_UPDATE: 'Change master record',
  MASTER_DELETE: 'Delete master record', MASTER_BULK: 'Bulk master change',
}

function Changes({ r }) {
  const p = r.payload || {}
  if (r.requestType === 'IMPORT_PUBLISH') {
    return <KV items={Object.entries(p).map(([k, v]) => [k, typeof v === 'object' ? JSON.stringify(v) : String(v)])} />
  }
  if (r.requestType === 'MASTER_BULK') {
    const rows = p.rows || []
    return (
      <div className="table-wrap" style={{ maxHeight: 320 }}>
        <table className="data"><thead><tr><th>Action</th><th>ID</th><th>Values</th></tr></thead>
          <tbody>{rows.map((x, i) => <tr key={i}><td>{x.action || (x.id ? 'UPDATE' : 'CREATE')}</td><td>{x.id ?? 'new'}</td>
            <td className="small">{Object.entries(x.values || x.changes || {}).map(([k, v]) => `${k}: ${v}`).join(' · ')}</td></tr>)}</tbody></table>
      </div>
    )
  }
  const after = p.changes || p.values || {}
  const before = r.previousPayload || {}
  const keys = [...new Set([...Object.keys(before), ...Object.keys(after)])]
  if (!keys.length) return <div className="muted small">No field values (deletion request).</div>
  return (
    <table className="data">
      <thead><tr><th>Field</th><th>Current</th><th>Proposed</th></tr></thead>
      <tbody>{keys.map((k) => (
        <tr key={k}><td>{k}</td><td className="secondary">{before[k] === undefined ? '–' : String(before[k])}</td>
          <td><b>{after[k] === undefined ? '–' : String(after[k])}</b></td></tr>
      ))}</tbody>
    </table>
  )
}

function Detail({ id, onClose, onChanged }) {
  const { user } = useAuth()
  const { toast } = useUi()
  const [r, setR] = useState(null)
  const [err, setErr] = useState(null)
  const [sign, setSign] = useState(null)
  const [busy, setBusy] = useState(false)
  const [hist, setHist] = useState([])
  const load = () => {
    api.approval(id).then(setR).catch(setErr)
    api.entityHistory('APPROVAL_REQUEST', id).then(setHist).catch(() => setHist([]))
  }
  useEffect(load, [id])
  const p = perms(user)
  const mine = r && r.requestedById === user.id
  const doSign = async (password, comment) => {
    setBusy(true)
    try {
      await api.decide(id, sign === 'Approved', password, comment)
      toast(sign === 'Approved' ? 'Approved and applied' : 'Rejected', 'good')
      setSign(null); load(); onChanged()
    } catch (e) { toast(apiErrorMessage(e), 'bad') } finally { setBusy(false) }
  }
  const cancel = async () => {
    try { await api.cancelApproval(id); toast('Request cancelled', 'good'); load(); onChanged() } catch (e) { toast(apiErrorMessage(e), 'bad') }
  }
  return (
    <Drawer title={r ? `Request #${r.id}` : 'Request'} onClose={onClose}
            actions={r?.status === 'PENDING' && <>
              {p.approve && !mine && <><button className="btn sm primary" onClick={() => setSign('Approved')}>Approve…</button>
                <button className="btn sm danger" onClick={() => setSign('Rejected')}>Reject…</button></>}
              {mine && <button className="btn sm" onClick={cancel}>Withdraw</button>}</>}>
      {err && <ErrorState error={err} />}
      {!r && !err && <Skeleton h={240} />}
      {r && (
        <div className="stack">
          <h2>{r.title}</h2>
          {r.status === 'PENDING' && mine && p.approve && <div className="banner warn">You raised this request, so another approver must decide it (segregation of duties).</div>}
          <KV items={[['Type', TYPE_LABEL[r.requestType] || r.requestType], ['Status', <Status value={r.status} />],
            ['Entity', r.entityType === 'IMPORT_BATCH' ? <Link to={`/imports/${r.entityId}`}>Import batch {r.entityId}</Link>
              : r.entityId ? <Link to={`/master-data/${r.entityType}/${r.entityId}`}>{r.entityType} #{r.entityId}</Link> : r.entityType],
            ['Requested by', r.requestedByName], ['Requested at', dateTime(r.requestedAt)], ['Justification', r.justification],
            ['Decided by', r.decidedByName], ['Decided at', dateTime(r.decidedAt)], ['Signature meaning', r.signatureMeaning], ['Decision comment', r.decisionComment]]} />
          <h3>Proposed change</h3>
          <Changes r={r} />
          <h3>History</h3>
          <ul className="timeline">{hist.map((h) => <li key={h.id}><b>{h.action}</b> <span className="when">{dateTime(h.changedAt)} · {h.changedBy}</span>
            {h.reason && <div className="small secondary">{h.reason}</div>}</li>)}</ul>
        </div>
      )}
      {sign && <SignatureModal title={`${sign === 'Approved' ? 'Approve' : 'Reject'} request #${id}`} meaning={sign}
                               requireComment={sign === 'Rejected'} busy={busy} onSign={doSign} onClose={() => setSign(null)} />}
    </Drawer>
  )
}

export default function ApprovalsPage() {
  const { user } = useAuth()
  const [params, setParams] = useSearchParams()
  const [status, setStatus] = useState('PENDING')
  const [type, setType] = useState('')
  const [tick, setTick] = useState(0)
  const open = params.get('id')
  const approver = perms(user).approve
  return (
    <>
      <PageHead title="Approvals" sub={approver ? 'Maker-checker queue. Decisions need an electronic signature; you cannot approve your own requests.' : 'Your change requests and their status.'}>
        <Seg value={status} onChange={setStatus} options={[{ value: 'PENDING', label: 'Pending' }, { value: 'APPROVED', label: 'Approved' }, { value: 'REJECTED', label: 'Rejected' }, { value: '', label: 'All' }]} />
      </PageHead>
      <Card bodyClass="">
        <DataGrid fetch={(q) => api.approvals({ ...q, status, type })} deps={[status, type, tick]} onRowClick={(r) => setParams({ id: r.id })} fill
                  searchPlaceholder="Search title or justification…"
                  tools={<select value={type} onChange={(e) => setType(e.target.value)} style={{ width: 190 }} aria-label="Type">
                    <option value="">All request types</option>{Object.entries(TYPE_LABEL).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select>}
                  columns={[
                    { key: 'id', label: '#', num: true, sortable: false },
                    { key: 'requestType', label: 'Type', sortable: false, render: (r) => TYPE_LABEL[r.requestType] || r.requestType },
                    { key: 'title', label: 'Request', sortable: false, render: (r) => <b>{r.title}</b> },
                    { key: 'requestedByName', label: 'Requested by', sortable: false, render: (r) => r.requestedByName?.split(' <')[0] },
                    { key: 'requestedAt', label: 'Requested', sortable: false, render: (r) => dateTime(r.requestedAt) },
                    { key: 'status', label: 'Status', sortable: false, render: (r) => <Status value={r.status} /> },
                    { key: 'decidedByName', label: 'Decided by', sortable: false, render: (r) => r.decidedByName?.split(' <')[0] || '–' },
                  ]} />
      </Card>
      {open && <Detail id={open} onClose={() => setParams({})} onChanged={() => setTick((t) => t + 1)} />}
    </>
  )
}
