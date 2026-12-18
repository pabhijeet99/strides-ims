import { useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { api, download } from '../api/market.js'
import { apiErrorMessage } from '../api/errors.js'
import { useAsync } from '../hooks/useAsync.js'
import { useAuth } from '../contexts/AuthContext.jsx'
import { useUi } from '../contexts/UiContext.jsx'
import { invalidateFilterOptions } from '../components/FilterBar.jsx'
import { perms } from '../lib/roles.js'
import { dateTime, money, num } from '../lib/format.js'
import DataGrid from '../components/DataGrid.jsx'
import { Card, ErrorState, KV, Kpi, Modal, PageHead, SkeletonCards, Status, Tabs } from '../components/ui.jsx'

export default function ImportDetailPage() {
  const { id } = useParams()
  const { user } = useAuth()
  const { toast } = useUi()
  const p = perms(user)
  const { data, loading, error, reload } = useAsync(() => api.importBatch(id), [id])
  const [tab, setTab] = useState('recon')
  const [sev, setSev] = useState('')
  const [submit, setSubmit] = useState(false)
  const [just, setJust] = useState('')
  const b = data?.batch
  useEffect(() => {
    if (b?.status === 'VALIDATING') { const t = setTimeout(reload, 3000); return () => clearTimeout(t) }
    if (b?.status === 'PUBLISHED') invalidateFilterOptions()
  }, [b?.status]) // eslint-disable-line react-hooks/exhaustive-deps

  const doSubmit = async () => {
    try { await api.submitImport(id, just); toast('Submitted for approval', 'good'); setSubmit(false); reload() } catch (e) { toast(apiErrorMessage(e), 'bad') }
  }
  const src = data?.sourceTotals?.periods || {}
  const dst = data?.loadedTotals?.periods || {}
  const recon = Object.keys(src).map((k) => ({
    period: k, srcSales: src[k]?.sales, dbSales: dst[k]?.sales, srcUnits: src[k]?.units, dbUnits: dst[k]?.units,
    ok: Math.abs((src[k]?.sales || 0) - (dst[k]?.sales || 0)) < 1 && Math.abs((src[k]?.units || 0) - (dst[k]?.units || 0)) < 1,
  }))
  return (
    <>
      <PageHead title={b ? `Import batch ${b.id}` : 'Import batch'} sub={b ? `${b.fileName} · ${b.sheetName || ''} · ${b.periodLabel || ''}` : ''}>
        {b && <Status value={b.status} />}
        {b && p.governance && <button className="btn" onClick={() => download(`/imports/${id}/file`, {}, b.fileName)}>⤓ Original file</button>}
        {b && p.upload && b.status === 'VALIDATED' && <button className="btn primary" onClick={() => setSubmit(true)}>Submit for approval</button>}
        {data?.approvalRequestId && <Link className="btn" to={`/approvals?id=${data.approvalRequestId}`}>View approval</Link>}
      </PageHead>
      {error && <ErrorState error={error} onRetry={reload} />}
      {b?.status === 'VALIDATING' && <div className="banner info" style={{ marginBottom: 8 }}>Validation is running. This page refreshes automatically.</div>}
      {data?.duplicateFile && <div className="banner warn" style={{ marginBottom: 8 }}>An earlier batch has an identical file (same SHA-256). Check that this is not a duplicate upload.</div>}
      {loading || !b ? <SkeletonCards n={5} /> : (
        <div className="kpis">
          <Kpi icon="▤" label="Rows in workbook" value={num(b.totalRows)} />
          <Kpi icon="↧" label="Rows loaded" value={num(b.loadedRows)} />
          <Kpi icon="✕" label="Rows rejected" value={num(b.errorRows)} hint="Excluded from analytics" />
          <Kpi icon="!" label="Rows with warnings" value={num(b.warningRows)} hint="Loaded and flagged" />
          <Kpi icon="✓" label="Data quality score" value={b.dqScore ?? '–'} hint="100 × (1 − (errors + 0.25 × warnings) / rows)" />
          <Kpi icon="⇄" label="Reconciliation" value={<Status value={b.reconciliationStatus} />} hint="Workbook totals vs database totals" />
        </div>
      )}
      <div style={{ height: 8 }} />
      <Card bodyClass="">
        <div style={{ padding: '6px 16px 0' }}>
          <Tabs value={tab} onChange={setTab} tabs={[{ id: 'recon', label: 'Reconciliation' }, { id: 'issues', label: 'Validation issues' }, { id: 'meta', label: 'File & audit' }]} />
        </div>
        {tab === 'recon' && (
          <div className="table-wrap">
            <table className="data">
              <thead><tr><th>Period</th><th className="num">Sales in workbook (valid rows)</th><th className="num">Sales in database</th><th className="num">Units in workbook</th><th className="num">Units in database</th><th>Result</th></tr></thead>
              <tbody>{recon.map((r) => (
                <tr key={r.period}><td>{r.period}</td><td className="num">{money(r.srcSales, 2)}</td><td className="num">{money(r.dbSales, 2)}</td>
                  <td className="num">{num(r.srcUnits)}</td><td className="num">{num(r.dbUnits)}</td><td>{r.ok ? <Status value="MATCHED" /> : <Status value="MISMATCH" />}</td></tr>
              ))}</tbody>
            </table>
          </div>
        )}
        {tab === 'issues' && (
          <DataGrid fetch={(q) => api.importIssues(id, { ...q, severity: sev })} deps={[sev]} searchPlaceholder="Search message or value…"
                    tools={<select value={sev} onChange={(e) => setSev(e.target.value)} style={{ width: 150 }} aria-label="Severity">
                      <option value="">All severities</option><option>ERROR</option><option>WARNING</option><option>INFO</option></select>}
                    columns={[
                      { key: 'rowNo', label: 'Row', num: true, sortable: false },
                      { key: 'severity', label: 'Severity', sortable: false, render: (r) => <Status value={r.severity} /> },
                      { key: 'ruleCode', label: 'Rule', sortable: false, render: (r) => <span className="mono">{r.ruleCode}</span> },
                      { key: 'fieldName', label: 'Field', sortable: false },
                      { key: 'fieldValue', label: 'Value', sortable: false, render: (r) => <span className="small">{r.fieldValue}</span> },
                      { key: 'message', label: 'Message', sortable: false },
                      { key: 'status', label: 'Status', sortable: false, render: (r) => <Status value={r.status} /> },
                    ]} />
        )}
        {tab === 'meta' && b && (
          <div className="card-body">
            <KV items={[['File name', b.fileName], ['Size', `${num(b.fileSize)} bytes`], ['SHA-256', <span className="mono">{b.fileSha256}</span>],
              ['Worksheet', b.sheetName], ['Uploaded by', b.uploadedByName], ['Uploaded at', dateTime(b.uploadedAt)], ['Processing time', `${num(b.processingMs)} ms`],
              ['Approved by', b.approvedByName], ['Approved at', dateTime(b.approvedAt)], ['Published at', dateTime(b.publishedAt)], ['Message', b.message]]} />
          </div>
        )}
      </Card>
      {submit && (
        <Modal title="Submit for publication approval" onClose={() => setSubmit(false)} footer={<>
          <button className="btn" onClick={() => setSubmit(false)}>Cancel</button>
          <button className="btn primary" disabled={!just.trim()} onClick={doSubmit}>Submit</button></>}>
          <div className="stack">
            <div className="secondary">An approver (not you) must sign before this batch replaces the published dataset. Dashboards switch to it after approval.</div>
            <label className="field">Justification <span className="req">*</span><textarea value={just} onChange={(e) => setJust(e.target.value)} autoFocus /></label>
          </div>
        </Modal>
      )}
    </>
  )
}
