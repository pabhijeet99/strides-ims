import { useNavigate } from 'react-router-dom'
import { api, download } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { apiFilter, useUi } from '../contexts/UiContext.jsx'
import FilterBar from '../components/FilterBar.jsx'
import DataGrid from '../components/DataGrid.jsx'
import { Card, Delta, ErrorState, PageHead } from '../components/ui.jsx'
import { RankBars } from '../components/charts.jsx'
import { money, pp, share } from '../lib/format.js'

export default function CompetitorsPage() {
  const { filters } = useUi()
  const f = apiFilter(filters)
  const nav = useNavigate()
  const { data, error, reload } = useAsync(() => api.corporations(f), [JSON.stringify(f)])
  const gainers = [...(data || [])].filter((c) => c.shareChangePp !== null).sort((a, b) => b.shareChangePp - a.shareChangePp)
  return (
    <>
      <PageHead title="Competitor landscape" sub="Corporations ranked by MAT sales in Strides' tracked families">
        <button className="btn" onClick={() => download('/reports/competitors/export', f)}>⤓ Export Excel</button>
      </PageHead>
      <FilterBar />
      {error && <ErrorState error={error} onRetry={reload} />}
      <Card bodyClass="">
        <DataGrid fill rows={data} initialSort={{ key: 'sales', desc: true }} onRowClick={(r) => nav(`/competitors/${r.id}`)}
                  rowClass={(r) => (r.client ? 'client' : '')} searchPlaceholder="Search corporations…"
                  columns={[
                    { key: 'rank', label: '#', num: true },
                    { key: 'name', label: 'Corporation', render: (r) => <>{r.name}{r.client && <> <span className="badge accent">client</span></>}</> },
                    { key: 'sales', label: 'Sales', num: true, render: (r) => money(r.sales) },
                    { key: 'growthPct', label: 'Growth', num: true, render: (r) => <Delta v={r.growthPct} /> },
                    { key: 'sharePct', label: 'Share', num: true, render: (r) => share(r.sharePct) },
                    { key: 'shareChangePp', label: 'Δ share', num: true, render: (r) => <Delta v={r.shareChangePp} format={pp} /> },
                    { key: 'families', label: 'Families', num: true },
                    { key: 'overlapFamilies', label: 'Shared with Strides', num: true },
                    { key: 'salesInClientFamilies', label: 'Sales in Strides families', num: true, render: (r) => money(r.salesInClientFamilies) },
                  ]} />
      </Card>
      <div className="grid g2" style={{ marginTop: 10 }}>
        <Card title="Top 12 by sales" sub="Strides highlighted · click to open">
          {data && <RankBars data={data.slice(0, 12).map((c) => ({ ...c, value: c.sales }))} highlight={(d) => d.client} onClick={(d) => nav(`/competitors/${d.id}`)} />}
        </Card>
        <Card title="Biggest share movers" sub="Percentage-point change vs prior MAT (gainers and losers)">
          {data && <RankBars fmt={pp} data={[...gainers.slice(0, 6), ...gainers.slice(-6)].map((c) => ({ ...c, value: c.shareChangePp }))}
                             highlight={(d) => d.client} onClick={(d) => nav(`/competitors/${d.id}`)} />}
        </Card>
      </div>
    </>
  )
}
