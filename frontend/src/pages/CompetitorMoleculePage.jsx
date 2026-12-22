import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { api } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { apiFilter, useUi } from '../contexts/UiContext.jsx'
import FilterBar from '../components/FilterBar.jsx'
import DataGrid from '../components/DataGrid.jsx'
import { Card, Delta, Empty, ErrorState, Kpi, PageHead, Seg, Skeleton, SkeletonCards } from '../components/ui.jsx'
import {
  BasisToggle, CompanyLegend, CompanyStack, Observations, ShareTrend, Signals, amount, monthLabel, seriesColours,
} from '../components/competition.jsx'
import { pct, pp, share } from '../lib/format.js'

/** Molecule-level competitive analysis: Strides against every company selling this molecule. No AI is used. */
export default function CompetitorMoleculePage() {
  const { familyId } = useParams()
  const nav = useNavigate()
  const { filters } = useUi()
  const [basis, setBasis] = useState(() => sessionStorage.getItem('smi_basis') || 'VALUE')
  const changeBasis = (b) => { sessionStorage.setItem('smi_basis', b); setBasis(b) }
  const [mode4, setMode4] = useState('abs')
  const [mode6, setMode6] = useState('abs')
  const f = { ...apiFilter(filters), family: undefined, basis }
  const { data, loading, error, reload } = useAsync(() => api.competitionMolecule(familyId, f), [familyId, JSON.stringify(f)])
  const k = data?.kpis
  const fmt = amount(basis)
  const otherFmt = amount(basis === 'VALUE' ? 'VOLUME' : 'VALUE')
  const cur = data ? (data.periodLabel || `MAT ${data.year}`) : ''
  const prev = data ? (data.previousLabel || `MAT ${data.previousYear}`) : ''
  const basisWord = basis === 'VOLUME' ? 'volume' : 'value'
  const rankMove = k?.rank && k?.prevRank ? k.prevRank - k.rank : undefined

  return (
    <>
      <PageHead title={data?.family?.name || 'Molecule'}
                sub={data ? `${(data.family.molecule || '').replaceAll('!', ' + ')} · Strides versus competitors · ${cur} vs ${prev} · by ${basisWord}` : 'Loading…'}>
        <Link className="btn sm ghost" to="/competitors">← All molecules</Link>
        <BasisToggle value={basis} onChange={changeBasis} />
      </PageHead>
      <FilterBar show={['year', 'superChannel', 'channel', 'form', 'marketType']} />
      {error && <ErrorState error={error} onRetry={reload} />}

      {loading || !k ? <SkeletonCards n={8} /> : (
        <div className="kpis k8">
          <Kpi icon="%" label="Strides market share" value={share(k.sharePct)} delta={k.shareChangePp} deltaFormat={pp}
               deltaLabel={`vs ${prev}`} hint={`${prev}: ${share(k.sharePrevPct)}`} />
          <Kpi icon="Δ" label="Market share change" value={<span className={cls(k.shareChangePp)}>{pp(k.shareChangePp)}</span>}
               hint={`${share(k.sharePrevPct)} in ${prev} → ${share(k.sharePct)} in ${cur}`} />
          <Kpi icon="◆" label={basis === 'VOLUME' ? 'Strides sales volume' : 'Strides sales value'} value={fmt(k.current)}
               delta={k.growthPct ?? undefined} deltaLabel={`vs ${prev}`}
               hint={`${prev}: ${fmt(k.previous)} · ${basis === 'VOLUME' ? `value ${amount('VALUE')(k.sales)}` : `volume ${amount('VOLUME')(k.units)}`}`} />
          <Kpi icon="↗" label="Strides growth" value={<span className={cls(k.growthPct)}>{pct(k.growthPct)}</span>}
               hint={`${fmt(k.previous)} → ${fmt(k.current)}`} />
          <Kpi icon="$" label="Market growth" value={<span className={cls(k.marketGrowthPct)}>{pct(k.marketGrowthPct)}</span>}
               hint={`Market ${fmt(k.marketPrev)} → ${fmt(k.market)}`} />
          <Kpi icon="#" label="Strides market rank" value={k.rank ? `#${k.rank}` : '–'} delta={rankMove}
               deltaFormat={(n) => (n === 0 ? 'no change' : `${Math.abs(n)} place${Math.abs(n) === 1 ? '' : 's'}`)}
               hint={`${k.prevRank ? `${prev}: #${k.prevRank} · ` : ''}${k.companies} companies with sales`} />
          <Kpi icon="⚑" label="Closest competitor" value={<span style={{ fontSize: 15 }}>{k.closest?.name || '–'}</span>}
               hint={k.closest ? `${k.closestAhead ? 'Ahead of Strides' : 'Behind Strides'} · #${k.closest.rank} · ${share(k.closest.sharePct)} share (${pp(k.closest.shareChangePp)})` : 'No competitor'}
               onClick={k.closest ? () => nav(`/competitors/${k.closest.id}`) : undefined} />
          <Kpi icon="↔" label="Share gap to closest" value={<span className={cls(k.gapPp)}>{pp(k.gapPp)}</span>}
               delta={k.gapPp !== null && k.gapPrevPp !== null ? k.gapPp - k.gapPrevPp : undefined} deltaFormat={pp} deltaLabel={`vs ${prev}`}
               hint={k.gapPp === null ? '' : k.gapPp >= 0 ? `Strides is ${pp(k.gapPp)} ahead of ${k.closest?.name}` : `Strides is ${pp(-k.gapPp)} behind ${k.closest?.name}`} />
        </div>
      )}

      <div className="grid g2">
        <Card title="All companies – last 4 MAT years" sub={`Sales ${basisWord} by company · share labels · Strides in green`}
              actions={<Seg value={mode4} onChange={setMode4} options={[{ value: 'abs', label: basis === 'VOLUME' ? 'Volume' : 'Sales' }, { value: 'share', label: 'Share %' }]} />}>
          {loading || !data ? <Skeleton h={300} /> : (
            <>
              <CompanyStack points={data.annual} series={data.series} basis={basis} mode={mode4} />
              <CompanyLegend series={data.series} />
            </>
          )}
        </Card>
        <Card title="Market share trend" sub="Strides versus each competitor · click a name to show or hide it">
          {loading || !data ? <Skeleton h={300} /> : <ShareTrend points={data.annual} series={data.series} basis={basis} />}
        </Card>
      </div>

      <div style={{ height: 10 }} />
      <SixMonths data={data} loading={loading} basis={basis} mode={mode6} setMode={setMode6} />

      <div className="grid g-2-1" style={{ marginTop: 10 }}>
        <Card title="Competitor comparison" sub={`${prev} versus ${cur} · click a company to open it`} bodyClass="">
          <DataGrid rows={data?.companies} rowKey="id" initialSort={{ key: 'current', desc: true }} searchPlaceholder="Search companies…"
                    rowClass={(r) => (r.client ? 'client' : '')} onRowClick={(r) => nav(`/competitors/${r.id}`)}
                    columns={[
                      { key: 'name', label: 'Company', render: (r) => <>{r.client ? <b>{r.name}</b> : r.name}{r.client && <> <span className="badge strides">Strides</span></>}</> },
                      { key: 'rank', label: 'Rank', num: true, sortValue: (r) => r.rank ?? 9999,
                        render: (r) => (r.rank ? <>#{r.rank}{r.prevRank && r.prevRank !== r.rank && <span className={r.prevRank > r.rank ? 'up small' : 'down small'}> {r.prevRank > r.rank ? '▲' : '▼'}{Math.abs(r.prevRank - r.rank)}</span>}</> : '–') },
                      { key: 'previous', label: `${prev}`, num: true, render: (r) => fmt(r.previous) },
                      { key: 'current', label: `${cur}`, num: true, render: (r) => fmt(r.current) },
                      { key: 'sharePrevPct', label: 'Prev. share', num: true, render: (r) => share(r.sharePrevPct) },
                      { key: 'sharePct', label: 'Share', num: true, render: (r) => share(r.sharePct) },
                      { key: 'shareChangePp', label: 'Δ share', num: true, render: (r) => <Delta v={r.shareChangePp} format={pp} /> },
                      { key: 'growthPct', label: 'Growth', num: true, render: (r) => <Delta v={r.growthPct} /> },
                    ]} />
        </Card>
        <div className="stack">
          <Card title="Business observations" sub="Calculated from the data with fixed rules · hover for the rule">
            {loading || !data ? <Skeleton h={160} /> : <Observations items={data.insights} />}
          </Card>
          <Card title="Opportunities and risks" sub="Configurable business rules, not predictions">
            {loading || !data ? <Skeleton h={160} /> : (
              <Signals opportunities={data.signals.filter((s) => s.kind === 'OPPORTUNITY')} risks={data.signals.filter((s) => s.kind === 'RISK')} />
            )}
          </Card>
        </div>
      </div>
      <div className="muted small" style={{ marginTop: 8 }}>
        {otherFmt === amount('VALUE') ? 'Switch to Value (US$) above to compare by sales value.' : 'Switch to Volume (units) above to compare by units.'} All figures come from the published IQVIA dataset; no data is sent to external AI services.
      </div>
    </>
  )
}

const cls = (v) => (v === null || v === undefined || Math.abs(v) < 0.05 ? 'flat' : v > 0 ? 'up' : 'down')

/** Last 6 months: stacked monthly bars plus a table of month-on-month growth, share and rank changes. */
function SixMonths({ data, loading, basis, mode, setMode }) {
  const m = data?.monthly
  const fmt = amount(basis)
  const colours = seriesColours(data?.series)
  let rows = []
  if (m?.available) {
    const first = m.points[0]
    const last = m.points[m.points.length - 1]
    const before = m.points[m.points.length - 2]
    rows = data.series.map((s) => ({
      ...s,
      last: last[s.key] ?? 0,
      mom: last[`${s.key}_chg`] ?? null,
      sixMonth: first[s.key] ? ((last[s.key] ?? 0) - first[s.key]) / first[s.key] * 100 : null,
      share: last[`${s.key}_share`] ?? null,
      shareChange: last[`${s.key}_share`] !== undefined && first[`${s.key}_share`] !== undefined && last[`${s.key}_share`] !== null && first[`${s.key}_share`] !== null
        ? last[`${s.key}_share`] - first[`${s.key}_share`] : null,
      rankFirst: first[`${s.key}_rank`],
      rankLast: last[`${s.key}_rank`],
      rankPrev: before?.[`${s.key}_rank`],
    }))
  }
  return (
    <Card title="All companies – last 6 months" sub={m?.available ? `${monthLabel(m.from)} – ${monthLabel(m.to)} · monthly ${basis === 'VOLUME' ? 'volume' : 'sales'}, share, month-on-month growth and rank` : 'Monthly competitive performance'}
          actions={m?.available && <Seg value={mode} onChange={setMode} options={[{ value: 'abs', label: basis === 'VOLUME' ? 'Volume' : 'Sales' }, { value: 'share', label: 'Share %' }]} />}>
      {loading || !data ? <Skeleton h={260} /> : !m.available ? <Empty icon="ⓘ" title="Monthly data not available">{m.message}</Empty> : (
        <div className="six">
          <div>
            <CompanyStack points={m.points} series={data.series} basis={basis} mode={mode} xFmt={monthLabel} height={260} />
          </div>
          <div className="table-wrap" style={{ maxHeight: 280 }}>
            <table className="data compact">
              <thead><tr><th>Company</th><th className="num">{monthLabel(m.to)}</th><th className="num">MoM</th><th className="num">6-month</th><th className="num">Share</th><th className="num">Δ share (6m)</th><th className="num">Rank</th></tr></thead>
              <tbody>{rows.map((r) => (
                <tr key={r.key} className={r.client ? 'client' : ''}>
                  <td><span className="sw-dot" style={{ background: colours[r.key] }} />{r.client ? <b>{r.name}</b> : r.name}</td>
                  <td className="num">{fmt(r.last)}</td>
                  <td className="num"><Delta v={r.mom} /></td>
                  <td className="num"><Delta v={r.sixMonth} /></td>
                  <td className="num">{share(r.share)}</td>
                  <td className="num"><Delta v={r.shareChange} format={pp} /></td>
                  <td className="num">{r.key === 'others' ? '–' : r.rankLast ? <>#{r.rankLast}{r.rankFirst && r.rankFirst !== r.rankLast && <span className={r.rankFirst > r.rankLast ? 'up small' : 'down small'}> (from #{r.rankFirst})</span>}</> : '–'}</td>
                </tr>
              ))}</tbody>
            </table>
          </div>
        </div>
      )}
    </Card>
  )
}
