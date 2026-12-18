import { useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../api/market.js'
import { apiErrorMessage } from '../api/errors.js'
import { useAuth } from '../contexts/AuthContext.jsx'
import { useUi } from '../contexts/UiContext.jsx'
import { perms } from '../lib/roles.js'
import { dateTime, num } from '../lib/format.js'
import DataGrid from '../components/DataGrid.jsx'
import { Card, PageHead, Status } from '../components/ui.jsx'

export default function ImportsPage() {
  const { user } = useAuth()
  const { toast } = useUi()
  const nav = useNavigate()
  const input = useRef(null)
  const [progress, setProgress] = useState(null)
  const [tick, setTick] = useState(0)
  const [drag, setDrag] = useState(false)

  const upload = async (file) => {
    if (!file) return
    if (!file.name.toLowerCase().endsWith('.xlsx')) { toast('Only .xlsx workbooks are accepted', 'bad'); return }
    try {
      setProgress(0)
      const b = await api.uploadImport(file, setProgress)
      toast(`Uploaded ${file.name}. Validation is running.`, 'good')
      nav(`/imports/${b.id}`)
    } catch (e) {
      toast(apiErrorMessage(e, 'Upload failed'), 'bad')
    } finally { setProgress(null); setTick((t) => t + 1) }
  }

  return (
    <>
      <PageHead title="Excel imports" sub="Upload an IQVIA extract → automatic validation and reconciliation → approval → publish. The original file is kept read-only." />
      {perms(user).upload && (
        <Card className="no-print" bodyClass="card-body tight">
          <div onDragOver={(e) => { e.preventDefault(); setDrag(true) }} onDragLeave={() => setDrag(false)}
               onDrop={(e) => { e.preventDefault(); setDrag(false); upload(e.dataTransfer.files[0]) }}
               style={{ border: `2px dashed ${drag ? 'var(--accent)' : 'var(--border-strong)'}`, borderRadius: 8, padding: '8px 12px', display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap', background: drag ? 'var(--accent-soft)' : 'var(--surface-2)' }}>
            <span style={{ fontSize: 18 }} aria-hidden>⇪</span>
            <div><b>Drop an .xlsx workbook here</b> or <button className="btn sm" onClick={() => input.current.click()}>choose a file</button></div>
            <div className="muted small" style={{ flex: 1, minWidth: 240 }}>Same layout as “IQVIA_MAT Mar26.xlsx”: one row per family, NDC, pack and channel; MAT and monthly columns. Max 50 MB.</div>
            <input ref={input} type="file" accept=".xlsx" hidden onChange={(e) => upload(e.target.files[0])} />
            {progress !== null && <div className="progress" style={{ flexBasis: '100%' }}><div style={{ width: `${Math.round(progress * 100)}%` }} /></div>}
          </div>
        </Card>
      )}
      <div style={{ height: 8 }} />
      <Card bodyClass="">
        <DataGrid fetch={(q) => api.imports(q)} deps={[tick]} onRowClick={(r) => nav(`/imports/${r.id}`)} fill searchPlaceholder="Search file name…"
                  columns={[
                    { key: 'id', label: 'Batch', num: true, sortable: false },
                    { key: 'fileName', label: 'File', sortable: false },
                    { key: 'periodLabel', label: 'Period', sortable: false },
                    { key: 'status', label: 'Status', sortable: false, render: (r) => <Status value={r.status} /> },
                    { key: 'reconciliationStatus', label: 'Reconciliation', sortable: false, render: (r) => <Status value={r.reconciliationStatus} /> },
                    { key: 'loadedRows', label: 'Rows loaded', num: true, sortable: false, render: (r) => `${num(r.loadedRows)} / ${num(r.totalRows)}` },
                    { key: 'errorRows', label: 'Rejected', num: true, sortable: false },
                    { key: 'dqScore', label: 'DQ score', num: true, sortable: false },
                    { key: 'uploadedByName', label: 'Uploaded by', sortable: false },
                    { key: 'uploadedAt', label: 'Uploaded', sortable: false, render: (r) => dateTime(r.uploadedAt) },
                  ]} />
      </Card>
    </>
  )
}
