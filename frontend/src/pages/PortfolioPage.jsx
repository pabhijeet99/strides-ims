import { useNavigate } from 'react-router-dom'
import { api, download } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { apiFilter, useUi } from '../contexts/UiContext.jsx'
import FilterBar from '../components/FilterBar.jsx'
import DataGrid from '../components/DataGrid.jsx'
import { Card, Delta, ErrorState, PageHead, Status } from '../components/ui.jsx'
import { Sparkline } from '../components/charts.jsx'
import { money, pp, share } from '../lib/format.js'

export default function PortfolioPage() {
  const { filters } = useUi()
  const f = apiFilter(filters)
  const nav = useNavigate()
  const { data, error, reload } = useAsync(() => api.portfolio(f), [JSON.stringify(f)])
  const counts = (data || []).reduce((a, r) => ({ ...a, [r.position]: (a[r.position] || 0) + 1 }), {})
  const cols = [
    { key: 'name', label: 'Product family', render: (r) => <b>{r.name}</b> },
    { key: 'marketSales', label: 'Market sales', num: true, render: (r) => money(r.marketSales) },
    { key: 'marketGrowthPct', label: 'Mkt growth', num: true, render: (r) => <Delta v={r.marketGrowthPct} /> },
    { key: 'clientSales', label: 'Strides sales', num: true, render: (r) => money(r.clientSales) },
    { key: 'sharePct', label: 'Share', num: true, render: (r) => share(r.sharePct) },
    { key: 'shareChangePp', label: 'Δ share', num: true, render: (r) => <Delta v={r.shareChangePp} format={pp} /> },
    { key: 'clientRank', label: 'Rank', num: true, render: (r) => (r.clientRank ? `#${r.clientRank}` : '–') },
    { key: 'leader', label: 'Leader', render: (r) => <span className="small">{r.leader}</span> },
    { key: 'competitors', label: 'Comp.', num: true },
    { key: 'priceChangePct', label: 'Price Δ', num: true, render: (r) => <Delta v={r.priceChangePct} /> },
    { key: 'sparkline', label: 'Strides 12m', sortable: false, render: (r) => <Sparkline values={r.sparkline} /> },
    { key: 'opportunityScore', label: 'Opportunity', num: true, title: '35% market size, 25% growth, 25% share headroom, 15% client momentum',
      render: (r) => <div className="bar-cell" style={{ justifyContent: 'flex-end' }}><div className="bar" style={{ width: `${r.opportunityScore * 0.6}px` }} />{r.opportunityScore.toFixed(0)}</div> },
    { key: 'position', label: 'Position', render: (r) => <Status value={r.position} /> },
  ]
  return (
    <>
      <PageHead title="Product portfolio" sub="Strides position in each tracked product family (Product Mapping)">
        <button className="btn" onClick={() => download('/reports/portfolio/export', f)}>⤓ Export Excel</button>
      </PageHead>
      <FilterBar show={['year', 'superChannel', 'channel', 'form', 'marketType']} />
      {error && <ErrorState error={error} onRetry={reload} />}
      <div className="row wrap small" style={{ marginBottom: 6, gap: 10 }}>
        {['LEADER', 'CHALLENGER', 'FOLLOWER', 'NOT_PRESENT', 'EXITED'].map((p) => (
          <span key={p} className="row small"><Status value={p} /><b className="tnum">{counts[p] || 0}</b></span>
        ))}
      </div>
      <Card bodyClass="">
        <DataGrid columns={cols} rows={data} initialSort={{ key: 'marketSales', desc: true }} fill
                  onRowClick={(r) => nav(`/portfolio/${r.id}`)} searchPlaceholder="Search families…" />
      </Card>
    </>
  )
}
