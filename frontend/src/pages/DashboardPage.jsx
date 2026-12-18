import { useNavigate } from 'react-router-dom'
import { api } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { apiFilter, useUi } from '../contexts/UiContext.jsx'
import FilterBar from '../components/FilterBar.jsx'
import { Card, Delta, ErrorState, Kpi, PageHead, SkeletonCards, Status } from '../components/ui.jsx'
import { C, ChartCard, Legend, RankBars, TrendChart } from '../components/charts.jsx'
import { money, monthLabel, num, pct, pp, share } from '../lib/format.js'
import { useState } from 'react'
import { Seg } from '../components/ui.jsx'
import InsightStrip from '../components/InsightStrip.jsx'

export default function DashboardPage() {
  const { filters, setFilters } = useUi()
  const f = apiFilter(filters)
  const nav = useNavigate()
  const { data, loading, error, reload } = useAsync(() => api.dashboard(f), [JSON.stringify(f)])
  const [monthly, setMonthly] = useState('sales')
  const k = data?.kpis

  return (
    <>
      <PageHead title="Executive dashboard" sub={k ? `${k.periodLabel} · ${k.clientName} vs the tracked US generic market (IQVIA)` : 'Loading dataset…'} />
      {error && <ErrorState error={error} onRetry={reload} />}
      {loading || !k ? <SkeletonCards n={6} /> : (
        <div className="kpis">
          <Kpi icon="$" label="Market sales (MAT)" value={money(k.marketSales)} delta={k.marketGrowthPct} deltaLabel={`vs MAT ${k.previousYear}`}
               hint={k.marketCagrPct !== null ? `CAGR since first MAT: ${pct(k.marketCagrPct)}` : undefined} />
          <Kpi icon="◆" label={`${k.clientName} sales`} value={money(k.clientSales)} delta={k.clientGrowthPct} deltaLabel={`vs MAT ${k.previousYear}`}
               hint={`Prior year ${money(k.clientSalesPrev)}`} />
          <Kpi icon="%" label="Strides value share" value={share(k.clientSharePct)} delta={k.shareChangePp} deltaFormat={pp} deltaLabel="share change" />
          <Kpi icon="#" label="Strides rank" value={k.clientRank ? `#${k.clientRank}` : '–'} hint={`of ${num(k.corporations)} corporations with sales`} onClick={() => nav('/competitors')} />
          <Kpi icon="★" label="Families led" value={`${k.familiesLed} / ${k.familiesPresent}`} hint={`${k.familiesTotal} families tracked`} onClick={() => nav('/portfolio')} />
          <Kpi icon="¢" label="Avg price per unit" value={k.pricePerUnit ? `$${k.pricePerUnit.toFixed(3)}` : '–'} delta={k.priceChangePct} deltaLabel="price change"
               hint={`Units ${pct(k.unitGrowthPct)} YoY`} />
        </div>
      )}
      <FilterBar />
      <div style={{ height: 2 }} />
      <InsightStrip />

      <div className="grid g2" style={{ marginTop: 10 }}>
        <ChartCard title="Sales by MAT year" sub="Market and Strides, US$ — click a year to filter"
                   loading={loading} empty={!data?.annualTrend?.length}
                   actions={<Legend items={[{ label: 'Market', color: C.market }, { label: 'Strides', color: C.client }]} />}
                   table={data && { columns: [{ key: 'period', label: 'Period' }, { key: 'market', label: 'Market', num: true, fmt: money }, { key: 'client', label: 'Strides', num: true, fmt: money }, { key: 'sharePct', label: 'Share', num: true, fmt: share }], rows: data.annualTrend }}>
          {data && <TrendChart kind="bar" data={data.annualTrend} onClick={(p) => setFilters({ year: String(p).replace('MAT ', '') })}
                               series={[{ key: 'market', name: 'Market', color: C.market }, { key: 'client', name: 'Strides', color: C.client }]} />}
        </ChartCard>
        <ChartCard title="Strides value share by MAT year" sub="Share of tracked market, %" loading={loading} empty={!data?.annualTrend?.length}
                   table={data && { columns: [{ key: 'period', label: 'Period' }, { key: 'sharePct', label: 'Share', num: true, fmt: share }], rows: data.annualTrend }}>
          {data && <TrendChart data={data.annualTrend} fmt={share} series={[{ key: 'sharePct', name: 'Strides share', color: C.client }]} />}
        </ChartCard>
      </div>

      <div style={{ marginTop: 10 }}>
        <ChartCard title="Monthly trend (latest 12 months)" loading={loading} empty={!data?.monthlyTrend?.length}
                   sub="IQVIA monthly data follows a 4-4-5 week calendar: Jun, Sep, Dec and Mar contain five weeks"
                   actions={<Seg value={monthly} onChange={setMonthly} options={[{ value: 'sales', label: 'Market' }, { value: 'client', label: 'Strides' }, { value: 'share', label: 'Share' }]} />}
                   table={data && { columns: [{ key: 'period', label: 'Month', fmt: monthLabel }, { key: 'market', label: 'Market', num: true, fmt: money }, { key: 'client', label: 'Strides', num: true, fmt: money }, { key: 'sharePct', label: 'Share', num: true, fmt: share }], rows: data.monthlyTrend }}>
          {data && <TrendChart data={data.monthlyTrend} xFmt={monthLabel} fmt={monthly === 'share' ? share : money}
                               series={[monthly === 'sales' ? { key: 'market', name: 'Market', color: C.market }
                                 : monthly === 'client' ? { key: 'client', name: 'Strides', color: C.client }
                                   : { key: 'sharePct', name: 'Strides share', color: C.client }]} />}
        </ChartCard>
      </div>

      <div className="grid g2" style={{ marginTop: 10 }}>
        <Card title="Top product families" sub="By market size · click to drill down" bodyClass="">
          <div className="table-wrap">
            <table className="data">
              <thead><tr><th>Family</th><th className="num">Market</th><th className="num">Growth</th><th className="num">Strides share</th><th className="num">Δ share</th><th>Position</th></tr></thead>
              <tbody>
                {(data?.topFamilies || []).map((r) => (
                  <tr key={r.id} className="clickable" onClick={() => nav(`/portfolio/${r.id}`)}>
                    <td>{r.name}</td><td className="num">{money(r.marketSales)}</td><td className="num"><Delta v={r.marketGrowthPct} /></td>
                    <td className="num">{share(r.sharePct)}</td><td className="num"><Delta v={r.shareChangePp} format={pp} /></td><td><Status value={r.position} /></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Card>
        <Card title="Leading corporations" sub="MAT sales · Strides highlighted">
          {data && <RankBars data={data.topCompetitors.map((c) => ({ ...c, value: c.sales }))} highlight={(d) => d.client}
                             onClick={(d) => nav(`/competitors/${d.id}`)} />}
        </Card>
      </div>

      <div className="grid g3" style={{ marginTop: 10 }}>
        <Card title="Super channels" sub="Market sales">
          {data && <RankBars data={data.superChannels} onClick={(d) => setFilters({ superChannel: String(d.id), channel: '' })} />}
        </Card>
        <Card title="Brand vs generic" sub="Market sales">
          {data && <RankBars data={data.marketTypes} onClick={(d) => setFilters({ marketType: d.name })} />}
        </Card>
        <Card title="Record lifecycle" sub="SKU-channel rows by status">
          {data && <RankBars fmt={num} data={Object.entries(data.lifecycle || {}).map(([name, value]) => ({ name, value }))}
                             onClick={() => nav('/records')} />}
        </Card>
      </div>
    </>
  )
}
