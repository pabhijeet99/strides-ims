import { useState } from 'react'
import { api, download } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { apiFilter, useUi } from '../contexts/UiContext.jsx'
import FilterBar from '../components/FilterBar.jsx'
import { Card, Empty, ErrorState, PageHead, Skeleton } from '../components/ui.jsx'
import { money, num, pct } from '../lib/format.js'

const fmtCell = (fmt, v) => {
  if (v === null || v === undefined) return '–'
  if (typeof v !== 'number') return String(v)
  if (fmt === 'MONEY') return money(v)
  if (fmt === 'PCT') return pct(v)
  if (fmt === 'NUMBER') return num(v)
  return Math.abs(v) >= 1000 ? num(v) : Number.isInteger(v) ? v : v.toFixed(2)
}

export default function ReportsPage() {
  const { filters } = useUi()
  const f = apiFilter(filters)
  const list = useAsync(() => api.reports(), [])
  const [sel, setSel] = useState('executive-summary')
  const rep = useAsync(() => api.report(sel, f), [sel, JSON.stringify(f)])
  const meta = list.data?.find((r) => r.id === sel)
  const cats = [...new Set((list.data || []).map((r) => r.category))]
  return (
    <>
      <PageHead title="Reports" sub="Preview on screen, export to Excel. Every export records its source file and checksum, and is logged.">
        {meta && <button className="btn primary" onClick={() => download(`/reports/${sel}/export`, f)}>⤓ Export to Excel</button>}
        <button className="btn" onClick={() => window.print()}>⎙ Print</button>
      </PageHead>
      <div className="grid g-1-3">
        <Card title="Report catalogue" bodyClass="card-body tight">
          {list.loading && <Skeleton h={200} />}
          {cats.map((c) => (
            <div key={c} style={{ marginBottom: 10 }}>
              <div className="nav-section" style={{ color: 'var(--text-muted)', padding: '4px 4px' }}>{c}</div>
              {list.data.filter((r) => r.category === c).map((r) => (
                <button key={r.id} className={`btn ghost ${sel === r.id ? 'active-item' : ''}`} style={{ width: '100%', justifyContent: 'flex-start', textAlign: 'left', whiteSpace: 'normal', background: sel === r.id ? 'var(--accent-soft)' : undefined }}
                        onClick={() => setSel(r.id)}>
                  <span><b>{r.title}</b><br /><span className="muted small">{r.description}</span></span>
                </button>
              ))}
            </div>
          ))}
        </Card>
        <div className="stack">
          {meta?.usesFilters && <FilterBar />}
          <Card title={rep.data?.title || meta?.title} sub={rep.data?.subtitle} bodyClass="">
            {rep.error && <ErrorState error={rep.error} onRetry={rep.reload} />}
            {rep.loading && <div className="card-body"><Skeleton h={300} /></div>}
            {rep.data && !rep.loading && (rep.data.rows.length === 0 ? <Empty title="No rows for this selection" /> : (
              <div className="table-wrap" style={{ maxHeight: 600 }}>
                <table className="data">
                  <thead><tr>{rep.data.columns.map((c) => <th key={c.key} className={c.fmt !== 'TEXT' ? 'num' : ''}>{c.label}</th>)}</tr></thead>
                  <tbody>{rep.data.rows.map((r, i) => (
                    <tr key={i}>{rep.data.columns.map((c) => <td key={c.key} className={c.fmt !== 'TEXT' ? 'num' : ''}>{fmtCell(c.fmt, r[c.key])}</td>)}</tr>
                  ))}</tbody>
                </table>
              </div>
            ))}
            {rep.data && rep.data.totalRows > rep.data.rows.length && <div className="grid-foot">Preview shows the first {rep.data.rows.length} rows; the Excel export contains all {num(rep.data.totalRows)}.</div>}
          </Card>
        </div>
      </div>
    </>
  )
}
