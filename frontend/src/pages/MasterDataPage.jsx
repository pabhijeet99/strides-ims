import { useEffect, useRef, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { api, download } from '../api/market.js'
import { apiErrorMessage } from '../api/errors.js'
import { useAsync } from '../hooks/useAsync.js'
import { useAuth } from '../contexts/AuthContext.jsx'
import { useUi } from '../contexts/UiContext.jsx'
import { perms } from '../lib/roles.js'
import { dateTime, num } from '../lib/format.js'
import DataGrid from '../components/DataGrid.jsx'
import { Badge, Card, Drawer, ErrorState, KV, Modal, PageHead, Skeleton, Status } from '../components/ui.jsx'

function FkSelect({ field, value, onChange }) {
  const [opts, setOpts] = useState([])
  const [q, setQ] = useState('')
  useEffect(() => { api.masterOptions(field.ref, q).then(setOpts).catch(() => setOpts([])) }, [field.ref, q])
  return (
    <div className="stack tight">
      <input type="search" placeholder="Type to filter…" value={q} onChange={(e) => setQ(e.target.value)} aria-label={`Filter ${field.label}`} />
      <select value={value ?? ''} onChange={(e) => onChange(e.target.value ? Number(e.target.value) : null)} size={Math.min(6, Math.max(2, opts.length + 1))}>
        <option value="">— select —</option>
        {opts.map((o) => <option key={o.id} value={o.id}>{o.label}</option>)}
      </select>
    </div>
  )
}

function FieldInput({ f, value, onChange }) {
  switch (f.type) {
    case 'BOOL': return <label className="row"><input type="checkbox" checked={!!value} onChange={(e) => onChange(e.target.checked)} /> {f.label}</label>
    case 'ENUM': return <select value={value ?? ''} onChange={(e) => onChange(e.target.value)}><option value="">— select —</option>{f.options.map((o) => <option key={o}>{o}</option>)}</select>
    case 'INT': case 'DECIMAL': return <input type="number" step={f.type === 'INT' ? 1 : 'any'} value={value ?? ''} onChange={(e) => onChange(e.target.value)} />
    case 'DATE': return <input type="month" value={value ? String(value).slice(0, 7) : ''} onChange={(e) => onChange(e.target.value)} />
    case 'FK': return <FkSelect field={f} value={value} onChange={onChange} />
    default: return <input value={value ?? ''} maxLength={f.maxLength || undefined} pattern={f.pattern || undefined} onChange={(e) => onChange(e.target.value)} />
  }
}

function EditModal({ meta, record, onClose, onDone }) {
  const { toast } = useUi()
  const [values, setValues] = useState(() => Object.fromEntries(meta.fields.map((f) => [f.name, record ? record[f.name] : (f.type === 'BOOL' ? f.name === 'active' : null)])))
  const [just, setJust] = useState('')
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState(null)
  const save = async () => {
    setBusy(true); setErr(null)
    try {
      const r = record
        ? await api.masterUpdate(meta.type, record.id, values, record.version, just)
        : await api.masterCreate(meta.type, values, just)
      toast(`Submitted for approval (request #${r.approvalRequestId})`, 'good')
      onDone()
    } catch (e) { setErr(apiErrorMessage(e)) } finally { setBusy(false) }
  }
  return (
    <Modal wide title={record ? `Change ${meta.singular.toLowerCase()}: ${record.label}` : `New ${meta.singular.toLowerCase()}`} onClose={onClose} footer={<>
      <button className="btn" onClick={onClose}>Cancel</button>
      <button className="btn primary" disabled={busy || !just.trim()} onClick={save}>{busy ? 'Submitting…' : 'Submit for approval'}</button></>}>
      <div className="stack">
        <div className="banner info"><span>ⓘ</span><div>Changes are not applied until an approver signs them (maker-checker). The current version is {record?.version ?? 'new'}.</div></div>
        {err && <ErrorState error={err} />}
        <div className="form-grid">
          {meta.fields.map((f) => (
            <label key={f.name} className={`field ${f.type === 'FK' ? '' : ''}`}>
              {f.type !== 'BOOL' && <span>{f.label} {f.required && <span className="req">*</span>}</span>}
              <FieldInput f={f} value={values[f.name]} onChange={(v) => setValues((s) => ({ ...s, [f.name]: v }))} />
              {f.help && f.type !== 'BOOL' && <span className="field-help">{f.help}</span>}
              {f.type === 'FK' && record?.[`${f.name}Label`] && <span className="field-help">Current: {record[`${f.name}Label`]}</span>}
            </label>
          ))}
          <label className="field full">Justification <span className="req">*</span>
            <textarea value={just} onChange={(e) => setJust(e.target.value)} placeholder="Why is this change needed? (kept in the audit trail)" />
          </label>
        </div>
      </div>
    </Modal>
  )
}

function BulkModal({ meta, onClose, onDone }) {
  const { toast } = useUi()
  const [file, setFile] = useState(null)
  const [preview, setPreview] = useState(null)
  const [just, setJust] = useState('')
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState(null)
  const run = async (dry) => {
    setBusy(true); setErr(null)
    try {
      const r = await api.masterBulk(meta.type, file, dry, dry ? undefined : just)
      if (dry) setPreview(r)
      else { toast(`Bulk change submitted for approval (request #${r.approvalRequestId})`, 'good'); onDone() }
    } catch (e) { setErr(apiErrorMessage(e)) } finally { setBusy(false) }
  }
  return (
    <Modal wide title={`Bulk upload: ${meta.label}`} onClose={onClose} footer={<>
      <button className="btn" onClick={onClose}>Cancel</button>
      {!preview ? <button className="btn primary" disabled={!file || busy} onClick={() => run(true)}>{busy ? 'Validating…' : 'Validate file'}</button>
        : <button className="btn primary" disabled={busy || preview.invalid > 0 || preview.creates + preview.updates === 0 || !just.trim()} onClick={() => run(false)}>Submit for approval</button>}</>}>
      <div className="stack">
        <div className="secondary small">1. Export the current list, 2. edit rows (keep ID and Version for changes, leave ID blank for new rows), 3. upload here. Nothing changes until an approver signs.</div>
        <div className="row"><button className="btn sm" onClick={() => download(`/master-data/${meta.type}/export`)}>⤓ Export template</button>
          <input type="file" accept=".xlsx" onChange={(e) => { setFile(e.target.files[0]); setPreview(null) }} /></div>
        {err && <ErrorState error={err} />}
        {preview && (<>
          <div className="row wrap"><Badge tone="info">{preview.rows} rows</Badge><Badge tone="good">{preview.creates} new</Badge><Badge tone="accent">{preview.updates} changed</Badge>
            <Badge>{preview.unchanged} unchanged</Badge>{preview.invalid > 0 && <Badge tone="bad">{preview.invalid} invalid</Badge>}</div>
          <div className="table-wrap" style={{ maxHeight: 260 }}>
            <table className="data"><thead><tr><th>Row</th><th>Action</th><th>ID</th><th>Values / errors</th></tr></thead>
              <tbody>{preview.details.map((d) => (
                <tr key={d.row}><td>{d.row}</td><td><Status value={d.action === 'INVALID' ? 'ERROR' : d.action === 'CREATE' ? 'NEW' : 'PENDING'} /> {d.action.toLowerCase()}</td><td>{d.id ?? '–'}</td>
                  <td className="small">{d.errors.length ? <span className="down">{d.errors.join('; ')}</span> : Object.entries(d.values).map(([k, v]) => `${k}: ${v}`).join(' · ')}</td></tr>))}
              </tbody></table>
          </div>
          {preview.invalid === 0 && <label className="field">Justification <span className="req">*</span><textarea value={just} onChange={(e) => setJust(e.target.value)} /></label>}
        </>)}
      </div>
    </Modal>
  )
}

function RecordDrawer({ meta, id, canEdit, onClose, onEdit, onDelete }) {
  const { data, loading, error } = useAsync(() => api.masterGet(meta.type, id), [meta.type, id])
  return (
    <Drawer title={data?.label || meta.singular} onClose={onClose}
            actions={canEdit && data && <><button className="btn sm" disabled={data.pendingRequests?.length > 0} onClick={() => onEdit(data)}>Edit</button>
              <button className="btn sm ghost" disabled={data.usage > 0 || data.pendingRequests?.length > 0} title={data.usage > 0 ? 'In use by published data: deactivate instead' : ''} onClick={() => onDelete(data)}>Delete</button></>}>
      {loading && <Skeleton h={200} />}
      {error && <ErrorState error={error} />}
      {data && (
        <div className="stack">
          {data.pendingRequests?.length > 0 && <div className="banner warn">A change to this record is awaiting approval (request #{data.pendingRequests[0].id}).</div>}
          <KV items={[['ID', data.id], ...meta.fields.map((f) => [f.label, f.type === 'FK' ? data[`${f.name}Label`] : f.type === 'BOOL' ? (data[f.name] ? 'Yes' : 'No') : data[f.name]]),
            ['Used by published rows', num(data.usage)], ['Version', data.version], ['Created', `${dateTime(data.createdAt)} · ${data.createdBy || ''}`],
            ['Last changed', data.updatedAt ? `${dateTime(data.updatedAt)} · ${data.updatedBy}` : '–'], ['Workbook source', meta.workbookColumn]]} />
          <h3>History</h3>
          {data.history?.length ? (
            <ul className="timeline">{data.history.map((h) => (
              <li key={h.id}><b>{h.action}</b> <span className="when">{dateTime(h.changedAt)} · {h.changedBy}</span>
                {h.reason && <div className="small secondary">{h.reason}</div>}
                {(h.before || h.after) && <div className="diff">{h.before && `before: ${JSON.stringify(h.before)}\n`}{h.after && `after:  ${JSON.stringify(h.after)}`}</div>}</li>))}</ul>
          ) : <div className="muted small">Loaded from the workbook; no changes since.</div>}
        </div>
      )}
    </Drawer>
  )
}

export default function MasterDataPage() {
  const { type = 'product-families', id } = useParams()
  const nav = useNavigate()
  const { user } = useAuth()
  const { toast } = useUi()
  const canEdit = perms(user).steward
  const cat = useAsync(() => api.masterCatalogue(), [])
  const meta = cat.data?.find((c) => c.type === type)
  const [edit, setEdit] = useState(null)
  const [bulk, setBulk] = useState(false)
  const [active, setActive] = useState('true')
  const [tick, setTick] = useState(0)
  const [del, setDel] = useState(null)
  const [just, setJust] = useState('')
  const fetchRef = useRef(null)
  fetchRef.current = (q) => api.masterList(type, { ...q, active })

  const doDelete = async () => {
    try { const r = await api.masterDelete(type, del.id, just); toast(`Delete submitted for approval (request #${r.approvalRequestId})`, 'good'); setDel(null); setJust(''); setTick((t) => t + 1) }
    catch (e) { toast(apiErrorMessage(e), 'bad') }
  }
  const listed = meta?.fields.filter((f) => f.listed && f.name !== 'active').slice(0, 6) || []
  return (
    <>
      <PageHead title="Master data" sub="Reference data derived from the workbook. Changes go through maker-checker approval.">
        {meta && <button className="btn" onClick={() => download(`/master-data/${type}/export`, { active })}>⤓ Export</button>}
        {meta && canEdit && <button className="btn" onClick={() => setBulk(true)}>⇪ Bulk upload</button>}
        {meta && canEdit && <button className="btn primary" onClick={() => setEdit({})}>+ New {meta.singular.toLowerCase()}</button>}
      </PageHead>
      {cat.error && <ErrorState error={cat.error} onRetry={cat.reload} />}
      <div className="row wrap" style={{ marginBottom: 8 }}>
        {(cat.data || []).map((c) => (
          <button key={c.type} className={`btn sm ${c.type === type ? 'primary' : ''}`} onClick={() => nav(`/master-data/${c.type}`)}>
            {c.label} <span style={{ opacity: 0.7 }}>{num(c.count)}</span>
          </button>
        ))}
      </div>
      {meta && <div className="secondary small" style={{ marginBottom: 10 }}>{meta.description} Workbook: {meta.workbookColumn}.</div>}
      <Card bodyClass="">
        {meta && <DataGrid key={type} fetch={(q) => fetchRef.current(q)} deps={[type, active, tick]} onRowClick={(r) => nav(`/master-data/${type}/${r.id}`)} fill
                  initialSort={{ key: 'label', desc: false }}
                  tools={<select value={active} onChange={(e) => setActive(e.target.value)} style={{ width: 130 }} aria-label="Status">
                    <option value="true">Active</option><option value="false">Inactive</option><option value="">All</option></select>}
                  columns={[
                    { key: 'id', label: 'ID', num: true },
                    ...listed.map((f) => ({ key: f.name, label: f.label, num: f.type === 'INT' || f.type === 'DECIMAL',
                      render: (r) => (f.type === 'FK' ? r[`${f.name}Label`] : f.type === 'BOOL' ? (r[f.name] ? '✓' : '') : r[f.name]) })),
                    { key: 'active', label: 'Status', render: (r) => <Status value={r.active ? 'ACTIVE' : 'INACTIVE'} /> },
                    { key: 'updatedAt', label: 'Last changed', render: (r) => <span className="small muted">{dateTime(r.updatedAt || r.createdAt)}</span> },
                  ]} />}
      </Card>
      {meta && id && <RecordDrawer key={`${id}-${tick}`} meta={meta} id={id} canEdit={canEdit} onClose={() => nav(`/master-data/${type}`)} onEdit={(r) => setEdit(r)} onDelete={(r) => setDel(r)} />}
      {meta && edit && <EditModal meta={meta} record={edit.id ? edit : null} onClose={() => setEdit(null)} onDone={() => { setEdit(null); setTick((t) => t + 1) }} />}
      {meta && bulk && <BulkModal meta={meta} onClose={() => setBulk(false)} onDone={() => { setBulk(false); setTick((t) => t + 1) }} />}
      {del && (
        <Modal title={`Delete ${del.label}?`} onClose={() => setDel(null)} footer={<>
          <button className="btn" onClick={() => setDel(null)}>Cancel</button>
          <button className="btn danger" disabled={!just.trim()} onClick={doDelete}>Request deletion</button></>}>
          <div className="stack"><div className="secondary">Soft delete: the record is hidden but kept for audit. An approver must sign.</div>
            <label className="field">Justification <span className="req">*</span><textarea value={just} onChange={(e) => setJust(e.target.value)} /></label></div>
        </Modal>
      )}
    </>
  )
}
