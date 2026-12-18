import { useEffect, useState } from 'react'
import { api, download } from '../api/market.js'
import { apiFilter, useUi } from '../contexts/UiContext.jsx'
import FilterBar, { useFilterOptions } from '../components/FilterBar.jsx'
import DataGrid from '../components/DataGrid.jsx'
import { Card, Drawer, ErrorState, KV, PageHead, Skeleton, Status } from '../components/ui.jsx'
import { TrendChart } from '../components/charts.jsx'
import { money, monthLabel, num } from '../lib/format.js'

export function RecordDrawer({ id, onClose }) {
  const [r, setR] = useState(null)
  const [err, setErr] = useState(null)
  useEffect(() => { api.record(id).then(setR).catch((e) => setErr(e?.response?.data?.message || 'Could not load record')) }, [id])
  return (
    <Drawer title={r ? `Source row ${r.rowNo}` : 'Record'} onClose={onClose}>
      {err && <ErrorState error={err} />}
      {!r && !err && <Skeleton h={300} />}
      {r && (
        <div className="stack">
          <div className="row wrap"><Status value={r.lifecycle} />{r.client && <span className="badge accent">Strides</span>}
            {r.mappingDerived && <span className="badge warn" title="Mapping column was blank in the workbook and was recomputed">mapping derived</span>}
            {r.dqFlags && <span className="badge warn">{r.dqFlags}</span>}</div>
          <KV items={[
            ['Product family', r.family], ['Molecule', r.molecule], ['Salt', r.salt], ['Form', r.form], ['Corporation', r.corporation],
            ['Manufacturer', r.manufacturer], ['Product', r.product], ['Product group', r.productGroup], ['Brand / generic', r.marketType],
            ['NDC', <span className="mono">{r.ndc}</span>], ['Pack', r.pack], ['Strength', r.strength], ['Pack size × qty', `${r.packSize} × ${r.packQuantity}`],
            ['Channel', `${r.superChannel} › ${r.channel}`], ['Launch', r.launchMonth], ['Labeler', r.labelerCode], ['Mapping key', r.mappingKey],
            ['Source', `Batch ${r.batchId}, worksheet row ${r.rowNo}`],
          ]} />
          <h3>Sales by MAT year</h3>
          <div className="chart-box short"><TrendChart kind="bar" data={r.annual.map((a) => ({ period: `MAT ${a.year}`, sales: a.sales }))} series={[{ key: 'sales', name: 'Sales', color: 'var(--series-1)' }]} /></div>
          <table className="data"><thead><tr><th>Period</th><th className="num">Sales</th><th className="num">Units</th><th className="num">Eaches</th></tr></thead>
            <tbody>{r.annual.map((a) => <tr key={a.year}><td>MAT {a.year}</td><td className="num">{money(a.sales)}</td><td className="num">{num(a.units)}</td><td className="num">{num(a.eaches)}</td></tr>)}</tbody></table>
          <h3>Monthly</h3>
          <table className="data"><thead><tr><th>Month</th><th className="num">Sales</th><th className="num">Units</th></tr></thead>
            <tbody>{r.monthly.map((m) => <tr key={m.period}><td>{monthLabel(m.period)}</td><td className="num">{money(m.sales)}</td><td className="num">{num(m.units)}</td></tr>)}</tbody></table>
          {r.issues?.length > 0 && (<><h3>Validation notes</h3>
            <ul>{r.issues.map((i, k) => <li key={k}><Status value={i.severity} /> {i.ruleCode}: {i.message}</li>)}</ul></>)}
        </div>
      )}
    </Drawer>
  )
}

export default function RecordsPage() {
  const { filters } = useUi()
  const f = apiFilter(filters)
  const o = useFilterOptions()
  const [lifecycle, setLifecycle] = useState('')
  const [dq, setDq] = useState('')
  const [clientOnly, setClientOnly] = useState(false)
  const [open, setOpen] = useState(null)
  const years = o?.years || []
  const y = filters.year || years[years.length - 1]
  const extra = { lifecycle, dq, clientOnly: clientOnly || undefined }
  const cols = [
    { key: 'rowNo', label: 'Row', num: true },
    { key: 'family', label: 'Family' },
    { key: 'corporation', label: 'Corporation', render: (r) => <>{r.corporation}{r.client && <> <span className="badge accent">S</span></>}</> },
    { key: 'manufacturer', label: 'Manufacturer' },
    { key: 'ndc', label: 'NDC / pack', render: (r) => <span className="mono small">{r.ndc}</span> },
    { key: 'channel', label: 'Channel' },
    { key: 'marketType', label: 'Type', render: (r) => r.marketType?.toLowerCase() },
    { key: `sales${y}`, label: `Sales MAT ${y}`, num: true, render: (r) => money(r[`sales${y}`]) },
    { key: `sales${y - 1}`, label: `MAT ${y - 1}`, num: true, render: (r) => money(r[`sales${y - 1}`]) },
    { key: 'lifecycle', label: 'Lifecycle', render: (r) => <Status value={r.lifecycle} /> },
  ]
  return (
    <>
      <PageHead title="Record explorer" sub="Row-level IQVIA records (one per product family, NDC, pack and channel), traceable to the source worksheet row">
        <button className="btn" onClick={() => download('/records/export', { ...f, ...extra })}>⤓ Export Excel</button>
      </PageHead>
      <FilterBar />
      <Card bodyClass="">
        {o && <DataGrid fetch={(q) => api.records({ ...f, ...extra, ...q })} deps={[JSON.stringify(f), lifecycle, dq, clientOnly]}
                  columns={cols} onRowClick={(r) => setOpen(r.id)} searchPlaceholder="Search family, company, NDC, product…" dense fill
                  tools={<>
                    <label className="row small"><input type="checkbox" checked={clientOnly} onChange={(e) => setClientOnly(e.target.checked)} /> Strides only</label>
                    <select value={lifecycle} onChange={(e) => setLifecycle(e.target.value)} style={{ width: 150 }} aria-label="Lifecycle">
                      <option value="">All lifecycles</option>{['NEW', 'GROWING', 'STABLE', 'DECLINING', 'DISCONTINUED', 'INACTIVE'].map((l) => <option key={l}>{l}</option>)}
                    </select>
                    <select value={dq} onChange={(e) => setDq(e.target.value)} style={{ width: 170 }} aria-label="Data quality flag">
                      <option value="">All quality states</option><option value="ANY">Any warning</option>
                      <option value="NDC_PACK_MISMATCH">NDC/pack mismatch</option><option value="MISSING_STRENGTH">Missing strength</option>
                      <option value="MAPPING_DERIVED">Mapping derived</option><option value="NDC_RELABELER">IQVIA letter code</option>
                    </select>
                  </>} />}
      </Card>
      {open && <RecordDrawer id={open} onClose={() => setOpen(null)} />}
    </>
  )
}
