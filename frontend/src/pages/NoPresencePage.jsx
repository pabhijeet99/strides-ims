import { useMemo, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { apiFilter, useUi } from '../contexts/UiContext.jsx'
import FilterBar from '../components/FilterBar.jsx'
import DataGrid from '../components/DataGrid.jsx'
import { Badge, Card, Delta, ErrorState, Kpi, PageHead, Seg } from '../components/ui.jsx'
import { money, share } from '../lib/format.js'

const TYPES = {
  MISSING_STRENGTH: { label: 'missing strength / form', tone: 'warn', hint: 'Strides sells this molecule, but not this form and strength' },
  MOLECULE_NOT_SOLD: { label: 'molecule not sold', tone: 'info', hint: 'Strides does not sell this molecule at all' },
}

function csvCell(v) {
  const s = v === null || v === undefined ? '' : String(v)
  return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s
}

function exportCsv(rows, period) {
  const head = ['Molecule', 'Form', 'Strength', 'Gap type', 'Strides sold it before', `Market sales ${period} (US$)`, 'Market growth %',
    'Units', 'Suppliers', 'Leader', 'Leader share %', 'Pack sizes', 'NDCs']
  const lines = [head.join(',')]
  rows.forEach((r) => lines.push([r.family, r.form, r.strength, TYPES[r.type]?.label, r.stridesSoldBefore ? 'yes' : 'no',
    Math.round(r.marketSales), r.marketGrowthPct == null ? '' : r.marketGrowthPct.toFixed(1), Math.round(r.units), r.suppliers,
    r.leader, r.leaderSharePct == null ? '' : r.leaderSharePct.toFixed(1), r.packSizes, r.ndcs].map(csvCell).join(',')))
  const blob = new Blob(['\ufeff' + lines.join('\r\n')], { type: 'text/csv;charset=utf-8' })
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = `no-presence-skus-${period.replace(/[^A-Za-z0-9]+/g, '-')}.csv`
  a.click()
  URL.revokeObjectURL(a.href)
}

export default function NoPresencePage() {
  const { filters } = useUi()
  const f = apiFilter(filters)
  const nav = useNavigate()
  const [type, setType] = useState('ALL')
  const { data, error, reload, loading } = useAsync(() => api.noPresence(f), [JSON.stringify(f)])
  const rows = useMemo(() => (data?.rows || []).filter((r) => type === 'ALL' || r.type === type), [data, type])
  const k = data?.kpis
  const period = data?.periodLabel || ''

  const cols = [
    { key: 'family', label: 'Molecule', render: (r) => <b>{r.family}</b> },
    { key: 'form', label: 'Form', render: (r) => <span className="small">{r.form}</span> },
    { key: 'strength', label: 'Strength', render: (r) => r.strength || <span className="muted">–</span> },
    { key: 'type', label: 'Gap', render: (r) => <span title={TYPES[r.type]?.hint}><Badge tone={TYPES[r.type]?.tone}>{TYPES[r.type]?.label}</Badge></span> },
    { key: 'marketSales', label: `Market ${period}`, num: true, render: (r) => money(r.marketSales) },
    { key: 'marketGrowthPct', label: 'Mkt growth', num: true, render: (r) => <Delta v={r.marketGrowthPct} /> },
    { key: 'suppliers', label: 'Suppliers', num: true },
    { key: 'leader', label: 'Leader', render: (r) => <span className="small">{r.leader || '–'}</span> },
    { key: 'leaderSharePct', label: 'Leader share', num: true, render: (r) => share(r.leaderSharePct) },
    { key: 'packSizes', label: 'Pack sizes', sortable: false, render: (r) => <span className="small muted">{r.packSizes || '–'}</span> },
    { key: 'ndcs', label: 'NDCs', num: true },
    { key: 'stridesSoldBefore', label: 'Strides before', title: 'Strides sold this in the previous period but not now',
      render: (r) => (r.stridesSoldBefore ? <Badge tone="bad">exited</Badge> : <span className="muted">–</span>) },
  ]

  return (
    <>
      <PageHead title="No presence SKUs"
                sub={`Products sold in the market that Strides does not sell · molecule x form x strength · ${period}`}>
        <button className="btn" disabled={!rows.length} onClick={() => exportCsv(rows, period)}>⤓ Export CSV</button>
      </PageHead>
      <FilterBar show={['year', 'family', 'superChannel', 'channel', 'form', 'marketType']} />
      {error && <ErrorState error={error} onRetry={reload} />}
      <div className="kpis">
        <Kpi icon="#" label="No presence SKUs" value={k ? k.skus : '…'} hint="Molecule x form x strength combinations with market sales and no Strides sales" />
        <Kpi icon="$" label="Market value not served" value={k ? money(k.marketSales) : '…'} />
        <Kpi icon="◐" label="Gaps in Strides molecules" value={k ? `${k.inStridesMolecules} · ${money(k.inStridesMoleculesSales)}` : '…'}
             hint="Strengths or forms missing in molecules Strides already sells" />
        <Kpi icon="○" label="Molecules Strides does not sell" value={k ? `${k.moleculesNotSold} · ${money(k.moleculesNotSoldSales)}` : '…'} />
        <Kpi icon="↘" label="Exited (sold before)" value={k ? k.soldBefore : '…'} hint={data?.comparable ? `Sold by Strides in ${data.previousLabel}, not in ${period}` : 'The file has no earlier period'} />
      </div>
      <Card bodyClass="" title="No presence SKUs" sub="Largest markets first · click a row to open the molecule"
            actions={<Seg value={type} onChange={setType} options={[
              { value: 'ALL', label: 'All' },
              { value: 'MISSING_STRENGTH', label: 'In Strides molecules' },
              { value: 'MOLECULE_NOT_SOLD', label: 'Molecules not sold' },
            ]} />}>
        <DataGrid columns={cols} rows={loading && !data ? null : rows} initialSort={{ key: 'marketSales', desc: true }} fill
                  onRowClick={(r) => nav(`/competitors/molecule/${r.familyId}`)} searchPlaceholder="Search molecule, form, strength or leader…" />
      </Card>
    </>
  )
}
