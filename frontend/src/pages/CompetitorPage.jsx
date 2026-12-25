import { useNavigate, useParams } from 'react-router-dom'
import { api } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { apiFilter, useUi } from '../contexts/UiContext.jsx'
import { Card, Delta, ErrorState, Kpi, PageHead, SkeletonCards } from '../components/ui.jsx'
import { C, ChartCard, RankBars, TrendChart } from '../components/charts.jsx'
import { money, monthLabel, pp, share } from '../lib/format.js'
import DataGrid from '../components/DataGrid.jsx'

export default function CompetitorPage() {
  const { id } = useParams()
  const nav = useNavigate()
  const { filters } = useUi()
  const f = apiFilter(filters)
  const { data, loading, error, reload } = useAsync(() => api.corporation(id, f), [id, JSON.stringify(f)])
  const c = data?.corporation
  return (
    <>
      <PageHead title={c?.name || 'Corporation'} sub={data ? `Manufacturers: ${data.manufacturers.join(', ')}` : ''}>
        {c?.client && <span className="badge accent">Client</span>}
      </PageHead>
      {error && <ErrorState error={error} onRetry={reload} />}
      {loading || !c ? <SkeletonCards n={5} /> : (
        <div className="kpis">
          <Kpi icon="$" label="Sales (MAT)" value={money(c.sales)} delta={c.growthPct} deltaLabel="YoY" />
          <Kpi icon="%" label="Market share" value={share(c.sharePct)} delta={c.shareChangePp} deltaFormat={pp} />
          <Kpi icon="#" label="Rank" value={c.rank ? `#${c.rank}` : '–'} hint={c.rank ? undefined : 'No sales in this period'} />
          <Kpi icon="▦" label="Families" value={c.families} hint={c.client ? undefined : `${c.overlapFamilies} shared with Strides`} />
          <Kpi icon="◆" label="Sales in Strides families" value={money(c.salesInClientFamilies)} />
        </div>
      )}
      <div className="grid g2" style={{ marginTop: 10 }}>
        <ChartCard title="Sales by MAT year" loading={loading} empty={!data?.annualTrend?.length}
                   table={data && { columns: [{ key: 'period', label: 'Period' }, { key: 'sales', label: 'Sales', num: true, fmt: money }], rows: data.annualTrend }}>
          {data && <TrendChart kind="bar" data={data.annualTrend} series={[{ key: 'sales', name: c?.name, color: c?.client ? C.client : C.market }]} />}
        </ChartCard>
        <ChartCard title="Monthly sales" loading={loading} empty={!data?.monthlyTrend?.length}
                   table={data && { columns: [{ key: 'period', label: 'Month', fmt: monthLabel }, { key: 'sales', label: 'Sales', num: true, fmt: money }], rows: data.monthlyTrend }}>
          {data && <TrendChart data={data.monthlyTrend} xFmt={monthLabel} series={[{ key: 'sales', name: c?.name, color: c?.client ? C.client : C.market }]} />}
        </ChartCard>
      </div>
      <div className="grid g-2-1" style={{ marginTop: 10 }}>
        <Card title="Molecules" sub="Head-to-head with Strides · click a molecule for the competitive analysis" bodyClass="">
          <DataGrid rows={data?.families} rowKey="familyId" initialSort={{ key: 'sales', desc: true }} pageSize={10}
                    onRowClick={(r) => nav(`/competitors/molecule/${r.familyId}`)}
                    columns={[
                      { key: 'family', label: 'Family' },
                      { key: 'sales', label: 'Sales', num: true, render: (r) => money(r.sales) },
                      { key: 'growthPct', label: 'Growth', num: true, render: (r) => <Delta v={r.growthPct} /> },
                      { key: 'sharePct', label: 'Share', num: true, render: (r) => share(r.sharePct) },
                      { key: 'clientSharePct', label: 'Strides share', num: true, render: (r) => share(r.clientSharePct) },
                      { key: 'marketSales', label: 'Family market', num: true, render: (r) => money(r.marketSales) },
                    ]} />
        </Card>
        <Card title="By channel">{data && <RankBars data={data.channels} />}</Card>
      </div>
    </>
  )
}
