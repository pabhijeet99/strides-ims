import { useParams, useNavigate } from 'react-router-dom'
import { AI_PAGES } from '../lib/features.js'
import { api } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { apiFilter, useUi } from '../contexts/UiContext.jsx'
import { Card, Delta, ErrorState, Kpi, PageHead, SkeletonCards, Status } from '../components/ui.jsx'
import { C, ChartCard, ForecastChart, Legend, RankBars, TrendChart } from '../components/charts.jsx'
import { money, monthLabel, num, pct, pp, share } from '../lib/format.js'

export default function FamilyPage() {
  const { id } = useParams()
  const nav = useNavigate()
  const { filters } = useUi()
  const f = { ...apiFilter(filters), family: undefined }
  const { data, loading, error, reload } = useAsync(() => api.family(id, f), [id, JSON.stringify(f)])
  const fc = useAsync(() => api.forecast({ ...f, family: [id] }, true, 6), [id, JSON.stringify(f)])
  const fam = data?.family
  return (
    <>
      <PageHead title={fam?.name || 'Product family'} sub={fam ? `${fam.molecule.replaceAll('!', ' + ')} · ${data.kpis.periodLabel}` : ''}>
        {fam && <Status value={fam.position} />}
        
        {AI_PAGES && <button className="btn primary" onClick={() => nav(`/assistant?q=${encodeURIComponent(`How is ${fam?.name} performing?`)}`)}>✦ Ask AI</button>}
      </PageHead>
      {error && <ErrorState error={error} onRetry={reload} />}
      {loading || !fam ? <SkeletonCards n={5} /> : (
        <div className="kpis">
          <Kpi icon="$" label="Market sales" value={money(fam.marketSales)} delta={fam.marketGrowthPct} deltaLabel="YoY" />
          <Kpi icon="◆" label="Strides sales" value={money(fam.clientSales)} delta={fam.clientGrowthPct ?? undefined} deltaLabel="YoY" />
          <Kpi icon="%" label="Strides share" value={share(fam.sharePct)} delta={fam.shareChangePp} deltaFormat={pp} hint={fam.clientRank ? `Rank #${fam.clientRank} of ${fam.competitors}` : 'Not present'} />
          <Kpi icon="★" label="Market leader" value={<span style={{ fontSize: 15 }}>{fam.leader}</span>} hint={`${share(fam.leaderSharePct)} share`} />
          <Kpi icon="¢" label="Price per unit" value={fam.pricePerUnit ? `$${fam.pricePerUnit.toFixed(3)}` : '–'} delta={fam.priceChangePct} deltaLabel="YoY" />
          <Kpi icon="◎" label="Opportunity score" value={fam.opportunityScore.toFixed(0)} hint="35% size · 25% growth · 25% headroom · 15% momentum" />
        </div>
      )}
      <div className="grid g2" style={{ marginTop: 10 }}>
        <ChartCard title="Sales by MAT year" loading={loading} empty={!data?.annualTrend?.length}
                   actions={<Legend items={[{ label: 'Market', color: C.market }, { label: 'Strides', color: C.client }]} />}
                   table={data && { columns: [{ key: 'period', label: 'Period' }, { key: 'market', label: 'Market', num: true, fmt: money }, { key: 'client', label: 'Strides', num: true, fmt: money }, { key: 'sharePct', label: 'Share', num: true, fmt: share }], rows: data.annualTrend }}>
          {data && <TrendChart kind="bar" data={data.annualTrend} series={[{ key: 'market', name: 'Market', color: C.market }, { key: 'client', name: 'Strides', color: C.client }]} />}
        </ChartCard>
        <ChartCard title="Strides monthly sales and forecast" sub={fc.data ? `${fc.data.method}${fc.data.weekAdjusted ? ' · week-adjusted' : ''} · R² ${fc.data.rSquared.toFixed(2)} · 95% band` : ''}
                   loading={fc.loading} empty={!fc.data?.points?.length}
                   actions={<Legend items={[{ label: 'Actual', color: C.client }, { label: 'Forecast', color: C.client, dashed: true }]} />}
                   table={fc.data && { columns: [{ key: 'period', label: 'Month', fmt: monthLabel }, { key: 'actual', label: 'Actual', num: true, fmt: money }, { key: 'forecast', label: 'Forecast', num: true, fmt: money }, { key: 'lower', label: 'Low', num: true, fmt: money }, { key: 'upper', label: 'High', num: true, fmt: money }], rows: fc.data.points }}>
          {fc.data && <ForecastChart forecast={fc.data} />}
        </ChartCard>
      </div>
      <div className="grid g-2-1" style={{ marginTop: 10 }}>
        <Card title="Competitors in this family" bodyClass="">
          <div className="table-wrap">
            <table className="data">
              <thead><tr><th className="num">#</th><th>Corporation</th><th className="num">Sales</th><th className="num">Growth</th><th className="num">Share</th><th className="num">Δ share</th></tr></thead>
              <tbody>{(data?.competitors || []).map((c) => (
                <tr key={c.id} className={`clickable ${c.client ? 'client' : ''}`} onClick={() => nav(`/competitors/${c.id}`)}>
                  <td className="num">{c.rank}</td><td>{c.name}{c.client && <> <span className="badge accent">client</span></>}</td>
                  <td className="num">{money(c.sales)}</td><td className="num"><Delta v={c.growthPct} /></td>
                  <td className="num">{share(c.sharePct)}</td><td className="num"><Delta v={c.shareChangePp} format={pp} /></td>
                </tr>))}</tbody>
            </table>
          </div>
        </Card>
        <div className="stack">
          <Card title="By channel" sub="Market sales · Strides share in table view">
            {data && <RankBars data={data.channels} />}
          </Card>
          <Card title="Record lifecycle">
            {data && <RankBars fmt={num} data={Object.entries(data.lifecycle || {}).map(([name, value]) => ({ name, value }))} />}
          </Card>
        </div>
      </div>
      {data?.topSkus?.length > 0 && (
        <Card title="Top SKUs" className="" bodyClass="" >
          <div className="table-wrap" style={{ marginTop: 10 }}>
            <table className="data">
              <thead><tr>{Object.keys(data.topSkus[0]).filter((k) => k !== 'id').map((k) => <th key={k}>{k}</th>)}</tr></thead>
              <tbody>{data.topSkus.map((s, i) => (
                <tr key={i}>{Object.entries(s).filter(([k]) => k !== 'id').map(([k, v]) => <td key={k} className={typeof v === 'number' ? 'num' : ''}>{typeof v === 'number' ? (/sales/i.test(k) ? money(v) : /pct|share/i.test(k) ? pct(v) : num(v)) : String(v ?? '–')}</td>)}</tr>
              ))}</tbody>
            </table>
          </div>
        </Card>
      )}
    </>
  )
}
