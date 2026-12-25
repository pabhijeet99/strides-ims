import { useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { api, download } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { apiFilter, useUi } from '../contexts/UiContext.jsx'
import FilterBar from '../components/FilterBar.jsx'
import DataGrid from '../components/DataGrid.jsx'
import { Badge, Card, Delta, ErrorState, Kpi, PageHead, Skeleton, SkeletonCards, Tabs } from '../components/ui.jsx'
import CompetitorBusinessInsights from '../components/CompetitorBusinessInsights.jsx'
import CompetitorProducts from '../components/CompetitorProducts.jsx'
import { BasisToggle, Observations, Signals, amount } from '../components/competition.jsx'
import { money, pct, pp, share } from '../lib/format.js'

const STATUS = {
  LEADER: ['good', 'leader'], GAINING: ['good', 'gaining share'], LOSING: ['bad', 'losing share'],
  STABLE: [undefined, 'stable'], EXITED: ['bad', 'exited'], NOT_PRESENT: [undefined, 'not present'],
}

/**
 * Competitor tab: where Strides stands, who the strongest competitors are, who is gaining share, and the
 * rule-based opportunities and risks per molecule. All figures and observations are calculated by the backend
 * from the published dataset; no AI service is called.
 */
export default function CompetitorsPage() {
  const { filters } = useUi()
  const nav = useNavigate()
  const [basis, setBasis] = useState(() => sessionStorage.getItem('smi_basis') || 'VALUE')
  const changeBasis = (b) => { sessionStorage.setItem('smi_basis', b); setBasis(b) }
  const [tab, setTab] = useState('molecules')
  const [params, setParams] = useSearchParams()
  const view = ['insights', 'products'].includes(params.get('view')) ? params.get('view') : 'overview'
  const setView = (v) => setParams(v === 'overview' ? {} : { view: v }, { replace: true })
  const f = apiFilter(filters)
  const ov = useAsync(() => (view === 'overview' ? api.competition({ ...f, basis }) : Promise.resolve(null)), [JSON.stringify(f), basis, view])
  const corps = useAsync(() => (view === 'overview' ? api.corporations(f) : Promise.resolve(null)), [JSON.stringify(f), view])
  const subTabs = <div className="ci-view"><Tabs value={view} onChange={setView} tabs={[
    { id: 'overview', label: 'Competitor overview' }, { id: 'products', label: 'Products and companies' },
    { id: 'insights', label: 'Business Insights' }]} /></div>

  if (view === 'products') {
    return (
      <>
        <PageHead title="Competitor intelligence" sub="Products and companies · molecule › product (dosage form) › strength › variant › SKU, with treemaps and opportunity scores" />
        {subTabs}
        <FilterBar />
        <CompetitorProducts filter={f} />
      </>
    )
  }

  if (view === 'insights') {
    return (
      <>
        <PageHead title="Competitor intelligence" sub="Business Insights · predefined insight cards with figures calculated from the loaded data" />
        {subTabs}
        <FilterBar />
        <CompetitorBusinessInsights filter={f} />
      </>
    )
  }
  const d = ov.data
  const p = d?.position
  const fmt = amount(basis)
  const cur = d ? (d.periodLabel || `MAT ${d.year}`) : ''
  const prev = d ? (d.previousLabel || `MAT ${d.previousYear}`) : ''
  const openMolecule = (id) => nav(`/competitors/molecule/${id}`)
  const rankMove = p?.rank && p?.prevRank ? p.prevRank - p.rank : undefined

  return (
    <>
      <PageHead title="Competitor intelligence"
                sub={d ? `How Strides performs against its competitors · ${cur} vs ${prev} · by ${basis === 'VOLUME' ? 'volume (units)' : 'value (US$)'}` : 'Loading…'}>
        <BasisToggle value={basis} onChange={changeBasis} />
        <button className="btn" onClick={() => download('/reports/competitors/export', f)}>⤓ Export Excel</button>
      </PageHead>
      {subTabs}
      <FilterBar />
      {ov.error && <ErrorState error={ov.error} onRetry={ov.reload} />}

      {ov.loading || !p ? <SkeletonCards n={6} /> : (
        <div className="kpis">
          <Kpi icon="#" label="Strides market rank" value={p.rank ? `#${p.rank}` : '–'} delta={rankMove}
               deltaFormat={(n) => (n === 0 ? 'no change' : `${Math.abs(n)} place${Math.abs(n) === 1 ? '' : 's'}`)}
               hint={`${p.prevRank ? `${prev}: #${p.prevRank} · ` : ''}of ${p.companies} companies · leader: ${p.leader}`} />
          <Kpi icon="%" label="Strides market share" value={share(p.sharePct)} delta={p.shareChangePp} deltaFormat={pp}
               deltaLabel={`vs ${prev}`} hint={`${prev}: ${share(p.sharePrevPct)}`} />
          <Kpi icon="↗" label="Strides vs market growth" value={<span className={cls(p.growthPct)}>{pct(p.growthPct)}</span>}
               delta={p.growthPct !== null && p.marketGrowthPct !== null ? p.growthPct - p.marketGrowthPct : undefined}
               deltaFormat={(v) => `${v > 0 ? '+' : ''}${v.toFixed(1)} pts`} deltaLabel={`market ${pct(p.marketGrowthPct)}`}
               hint={`Strides ${fmt(p.previous)} → ${fmt(p.current)}; market ${pct(p.marketGrowthPct)}`} />
          <Kpi icon="★" label="Molecules led" value={`${p.moleculesLed} / ${p.moleculesPresent}`}
               hint={`Strides is #1 in ${p.moleculesLed} of the ${p.moleculesPresent} molecules where it sells (${p.moleculesTracked} tracked)`} />
          <Kpi icon="▲" label="Molecules gaining share" value={<><span className="up">{p.moleculesGaining}</span><span className="muted" style={{ fontSize: 13 }}> / </span><span className="down">{p.moleculesLosing}</span></>}
               hint={`Gaining ${p.moleculesGaining}, losing ${p.moleculesLosing} (±${d.rules.shareChangePp} pp or more)`} />
          <Kpi icon="⇡" label="Outgrowing the market" value={`${p.moleculesOutgrowing} / ${p.moleculesPresent}`}
               hint="Molecules where Strides grows faster than the molecule market" />
        </div>
      )}

      <div className="grid g3 ci-top">
        <Card title="Where Strides ranks" sub={`Molecules by Strides rank · change vs ${prev}`}>
          {!p ? <Skeleton h={150} /> : (
            <>
              <table className="data compact">
                <thead><tr><th>Position</th><th className="num">{cur}</th><th className="num">{prev}</th><th className="num">Change</th></tr></thead>
                <tbody>{p.rankMix.map((r) => (
                  <tr key={r.label}><td>{r.label}</td><td className="num"><b>{r.current}</b></td><td className="num">{r.previous}</td>
                    <td className="num"><Delta v={r.current - r.previous} format={(v) => `${v > 0 ? '+' : ''}${v}`} invert={r.label.includes('4')} /></td></tr>
                ))}</tbody>
              </table>
              {d.fasterThanStrides.length > 0 && (
                <div className="small" style={{ marginTop: 8 }}>
                  <b>Growing faster than Strides ({pct(p.growthPct)}):</b>{' '}
                  {d.fasterThanStrides.map((c, i) => (
                    <span key={c.id}>{i > 0 && ', '}<a href={`/competitors/${c.id}`} onClick={(e) => { e.preventDefault(); nav(`/competitors/${c.id}`) }}>{c.name}</a> <span className="up">{pct(c.growthPct)}</span></span>
                  ))}
                </div>
              )}
            </>
          )}
        </Card>
        <Card title="Business observations" sub="Calculated from the data with fixed rules · hover for the rule" bodyClass="card-body scroll-box">
          {!d ? <Skeleton h={150} /> : <Observations items={d.insights} />}
        </Card>
        <Card title="Opportunities and risks" sub="Largest molecules first · click to open the molecule" bodyClass="card-body scroll-box">
          {!d ? <Skeleton h={150} /> : <Signals opportunities={d.opportunities} risks={d.risks} onOpen={openMolecule} showFamily />}
        </Card>
      </div>

      <Card bodyClass="" className="ci-tabs">
        <div style={{ padding: '4px 10px 0' }}>
          <Tabs value={tab} onChange={setTab} tabs={[
            { id: 'molecules', label: 'Molecules: Strides vs competition', count: d?.molecules.length },
            { id: 'strongest', label: 'Strongest competitors', count: d?.strongest.length },
            { id: 'movers', label: 'Share gainers and losers' },
            { id: 'all', label: 'All companies', count: corps.data?.length },
          ]} />
        </div>
        {tab === 'molecules' && (
          <DataGrid key={`m${basis}`} fill rows={d?.molecules} initialSort={{ key: 'market', desc: true }} onRowClick={(r) => openMolecule(r.id)}
                    rowClass={(r) => (r.status === 'LEADER' ? 'client' : '')} searchPlaceholder="Search molecules or competitors…"
                    columns={[
                      { key: 'name', label: 'Molecule', render: (r) => <b>{r.name}</b>, search: (r) => `${r.name} ${r.molecule} ${r.closest} ${r.leader}` },
                      { key: 'market', label: `Market ${cur}`, num: true, render: (r) => fmt(r.market) },
                      { key: 'marketGrowthPct', label: 'Mkt growth', num: true, render: (r) => <Delta v={r.marketGrowthPct} /> },
                      { key: 'client', label: 'Strides', num: true, render: (r) => fmt(r.client) },
                      { key: 'clientGrowthPct', label: 'Strides growth', num: true, render: (r) => <Delta v={r.clientGrowthPct} /> },
                      { key: 'sharePct', label: 'Share', num: true, render: (r) => share(r.sharePct) },
                      { key: 'shareChangePp', label: 'Δ share', num: true, render: (r) => <Delta v={r.shareChangePp} format={pp} /> },
                      { key: 'rank', label: 'Rank', num: true, sortValue: (r) => r.rank ?? 999,
                        render: (r) => (r.rank ? <>#{r.rank}{r.prevRank && r.prevRank !== r.rank && <span className={r.prevRank > r.rank ? 'up small' : 'down small'}> {r.prevRank > r.rank ? '▲' : '▼'}{Math.abs(r.prevRank - r.rank)}</span>}</> : '–') },
                      { key: 'closest', label: 'Closest competitor', render: (r) => <span className="small">{r.closest || '–'}</span> },
                      { key: 'gapPp', label: 'Gap', num: true, title: 'Strides share minus the closest competitor (positive = ahead)', render: (r) => <Delta v={r.gapPp} format={pp} /> },
                      { key: 'status', label: 'Position', render: (r) => <Badge tone={STATUS[r.status]?.[0]}>{STATUS[r.status]?.[1] || r.status}</Badge> },
                      { key: 'opportunityScore', label: 'Opp. score', num: true, title: 'Opportunity score (0-100, by value): 35% market size, 25% market growth, 25% share headroom, 15% low competition. Same score as the Product portfolio page.',
                        sortValue: (r) => r.opportunityScore ?? -1, render: (r) => (r.opportunityScore === null || r.opportunityScore === undefined ? '–' : r.opportunityScore.toFixed(0)) },
                      { key: 'signals', label: 'Opp. / risks', num: true, sortValue: (r) => r.risks * 10 + r.opportunities,
                        render: (r) => <span className="small"><span className="up">{r.opportunities}</span> / <span className="down">{r.risks}</span></span> },
                    ]} />
        )}
        {tab === 'strongest' && (
          <DataGrid key={`s${basis}`} fill rows={d?.strongest} initialSort={{ key: 'inClientMolecules', desc: true }} onRowClick={(r) => nav(`/competitors/${r.id}`)}
                    searchPlaceholder="Search competitors…"
                    columns={[
                      { key: 'name', label: 'Competitor', render: (r) => <b>{r.name}</b> },
                      { key: 'inClientMolecules', label: `In Strides molecules (${cur})`, num: true, render: (r) => fmt(r.inClientMolecules) },
                      { key: 'sharePct', label: 'Share of those markets', num: true, render: (r) => share(r.sharePct) },
                      { key: 'shareChangePp', label: 'Δ share', num: true, render: (r) => <Delta v={r.shareChangePp} format={pp} /> },
                      { key: 'growthPct', label: 'Growth', num: true, render: (r) => <Delta v={r.growthPct} /> },
                      { key: 'aheadIn', label: 'Ranks above Strides in', num: true, render: (r) => `${r.aheadIn} molecule${r.aheadIn === 1 ? '' : 's'}` },
                      { key: 'overallRank', label: 'Overall rank', num: true, render: (r) => (r.overallRank ? `#${r.overallRank}` : '–') },
                    ]} />
        )}
        {tab === 'movers' && (
          <div className="grid g2" style={{ padding: 10 }}>
            <MoverTable title={`Gaining share (${prev} → ${cur})`} rows={d?.gainers} fmt={fmt} nav={nav} />
            <MoverTable title={`Losing share (${prev} → ${cur})`} rows={d?.losers} fmt={fmt} nav={nav} />
          </div>
        )}
        {tab === 'all' && (
          <DataGrid fill rows={corps.data} initialSort={{ key: 'sales', desc: true }} onRowClick={(r) => nav(`/competitors/${r.id}`)}
                    rowClass={(r) => (r.client ? 'client' : '')} searchPlaceholder="Search corporations…"
                    columns={[
                      { key: 'rank', label: '#', num: true, sortValue: (r) => r.rank || 9999, render: (r) => (r.rank ? r.rank : '–') },
                      { key: 'name', label: 'Corporation', render: (r) => <>{r.name}{r.client && <> <span className="badge strides">Strides</span></>}</> },
                      { key: 'sales', label: 'Sales', num: true, render: (r) => money(r.sales) },
                      { key: 'growthPct', label: 'Growth', num: true, render: (r) => <Delta v={r.growthPct} /> },
                      { key: 'sharePct', label: 'Share', num: true, render: (r) => share(r.sharePct) },
                      { key: 'shareChangePp', label: 'Δ share', num: true, render: (r) => <Delta v={r.shareChangePp} format={pp} /> },
                      { key: 'families', label: 'Families', num: true },
                      { key: 'overlapFamilies', label: 'Shared with Strides', num: true },
                      { key: 'salesInClientFamilies', label: 'Sales in Strides families', num: true, render: (r) => money(r.salesInClientFamilies) },
                    ]} />
        )}
      </Card>
    </>
  )
}

const cls = (v) => (v === null || v === undefined || Math.abs(v) < 0.05 ? 'flat' : v > 0 ? 'up' : 'down')

function MoverTable({ title, rows, fmt, nav }) {
  return (
    <div>
      <div className="sig-head">{title}</div>
      <table className="data compact">
        <thead><tr><th>Company</th><th className="num">Share</th><th className="num">Δ share</th><th className="num">Growth</th><th className="num">Sales</th></tr></thead>
        <tbody>{(rows || []).map((r) => (
          <tr key={r.id} className="clickable" onClick={() => nav(`/competitors/${r.id}`)}>
            <td>{r.name}</td><td className="num">{share(r.sharePct)}</td><td className="num"><Delta v={r.shareChangePp} format={pp} /></td>
            <td className="num"><Delta v={r.growthPct} /></td><td className="num">{fmt(r.current)}</td>
          </tr>
        ))}</tbody>
      </table>
    </div>
  )
}
