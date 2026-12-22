import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import {
  Bar, BarChart, CartesianGrid, LabelList, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis,
} from 'recharts'
import { api } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { apiFilter, useUi } from '../contexts/UiContext.jsx'
import FilterBar from '../components/FilterBar.jsx'
import DataGrid from '../components/DataGrid.jsx'
import { Card, Delta, Empty, ErrorState, PageHead, Seg, Skeleton, SkeletonCards } from '../components/ui.jsx'
import { BasisToggle, STRIDES, amount, monthLabel } from '../components/competition.jsx'
import { compact, pct, pp, share } from '../lib/format.js'
import CompetitorPage from './CompetitorPage.jsx'

// The competitor always takes the first competitor colour used on the molecule dashboard.
const RIVAL = '#257de0'

/**
 * Strides versus one competitor. Strides is always the primary company; the competitor comes from the URL.
 * Every figure and every observation, opportunity and risk is calculated by the backend from the published
 * dataset with fixed rules. No AI service is called.
 */
export default function CompetitorVsPage() {
  const { id } = useParams()
  const nav = useNavigate()
  const { filters } = useUi()
  const [basis, setBasis] = useState(() => sessionStorage.getItem('smi_basis') || 'VALUE')
  const changeBasis = (b) => { sessionStorage.setItem('smi_basis', b); setBasis(b) }
  const [mode4, setMode4] = useState('abs')
  const [mode6, setMode6] = useState('abs')
  const [scope, setScope] = useState('BOTH')
  const f = { ...apiFilter(filters), basis }
  const { data, loading, error, reload } = useAsync(() => api.competitionVersus(id, f), [id, JSON.stringify(f)])

  if (data?.self) return <CompetitorPage />

  const rival = data?.competitor?.name || 'Competitor'
  const s = data?.strides
  const k = data?.rival
  const fmt = amount(basis)
  const cur = data ? (data.periodLabel || `MAT ${data.year}`) : ''
  const prev = data ? (data.previousLabel || `MAT ${data.previousYear}`) : ''
  const word = basis === 'VOLUME' ? 'volume' : 'sales'
  const counts = data?.counts
  const mols = (data?.molecules || []).filter((m) => scope === 'ALL' || (scope === 'S_LEADS' ? m.presence === 'BOTH' && m.leads === 'STRIDES'
    : scope === 'C_LEADS' ? m.presence === 'BOTH' && m.leads === 'COMPETITOR' : m.presence === scope))

  return (
    <>
      <PageHead title={<>Strides <span className="muted" style={{ fontWeight: 400 }}>vs</span> {rival}</>}
                sub={data ? `Strides is the primary company · ${cur} vs ${prev} · by ${basis === 'VOLUME' ? 'volume (units)' : 'value (US$)'} · across the selected molecules` : 'Loading…'}>
        <Link className="btn sm ghost" to="/competitors">← Competitors</Link>
        <Link className="btn sm ghost" to={`/competitors/${id}/profile`}>Company profile</Link>
        <BasisToggle value={basis} onChange={changeBasis} />
      </PageHead>
      <FilterBar show={['year', 'family', 'superChannel', 'channel', 'form', 'marketType']} />
      {error && <ErrorState error={error} onRetry={reload} />}

      {loading || !data ? <SkeletonCards n={6} /> : (
        <div className="vs-kpis">
          <VsKpi label={basis === 'VOLUME' ? 'Sales volume' : 'Sales value'} rival={rival}
                 a={fmt(s?.current)} b={fmt(k?.current)} aSub={`${prev}: ${fmt(s?.previous)}`} bSub={`${prev}: ${fmt(k?.previous)}`}
                 winner={(s?.current ?? 0) - (k?.current ?? 0)} />
          <VsKpi label="Market share" rival={rival} a={share(s?.sharePct)} b={share(k?.sharePct)}
                 aSub={<Delta v={s?.shareChangePp} format={pp} />} bSub={<Delta v={k?.shareChangePp} format={pp} />}
                 winner={(s?.sharePct ?? 0) - (k?.sharePct ?? 0)} />
          <VsKpi label="Growth" rival={rival} a={<Delta v={s?.growthPct} />} b={<Delta v={k?.growthPct} />}
                 aSub={`market ${pct(data.market.growthPct)}`} bSub={`vs ${prev}`}
                 winner={s?.growthPct === null || s?.growthPct === undefined || k?.growthPct === null || k?.growthPct === undefined ? 0 : s.growthPct - k.growthPct} />
          <VsKpi label="Market rank" rival={rival} a={s?.rank ? `#${s.rank}` : '–'} b={k?.rank ? `#${k.rank}` : '–'}
                 aSub={s?.prevRank ? `${prev}: #${s.prevRank}` : ''} bSub={k?.prevRank ? `${prev}: #${k.prevRank}` : ''}
                 winner={(k?.rank ?? 9999) - (s?.rank ?? 9999)} />
          <VsKpi label="Share gap" rival={rival} single
                 a={<span className={data.gapPp >= 0 ? 'up' : 'down'}>{data.gapPp >= 0 ? `Strides ahead by ${gp(data.gapPp)}` : `Strides behind by ${gp(data.gapPp)}`}</span>}
                 aSub={`${prev}: ${data.gapPrevPp >= 0 ? 'ahead' : 'behind'} by ${gp(data.gapPrevPp)} · ${data.gapPp - data.gapPrevPp >= 0 ? 'gap moved in Strides\' favour' : `${rival} closing in`}`} />
          <VsKpi label="Common molecules" rival={rival} single
                 a={<><b>{counts.common}</b> <span className="small muted">common ·</span> <span className="up">{counts.stridesLeads} Strides leads</span> <span className="small muted">·</span> <span className="down">{counts.competitorLeads} {rival.split(' ')[0]} leads</span></>}
                 aSub={`${rival} only: ${counts.competitorOnly} · Strides only: ${counts.stridesOnly}`} />
        </div>
      )}

      <div className="grid g2">
        <Card title="Last 4 MAT years" sub={`${word === 'volume' ? 'Volume' : 'Sales'} and market share, Strides in green`}
              actions={<Seg value={mode4} onChange={setMode4} options={[{ value: 'abs', label: word === 'volume' ? 'Volume' : 'Sales' }, { value: 'share', label: 'Share %' }]} />}>
          {loading || !data ? <Skeleton h={260} /> : <PairBars points={data.annual} rival={rival} basis={basis} mode={mode4} />}
        </Card>
        <Card title="Market share trend" sub={`Strides versus ${rival} over the last 4 MAT years`}>
          {loading || !data ? <Skeleton h={260} /> : <PairShare points={data.annual} rival={rival} basis={basis} />}
        </Card>
      </div>

      <Card title="Last 6 months" className="mt10"
            sub={data?.monthly?.available ? `${monthLabel(data.monthly.from)} – ${monthLabel(data.monthly.to)} · monthly ${word}, share, month-on-month growth and rank` : 'Recent monthly performance'}
            actions={data?.monthly?.available && <Seg value={mode6} onChange={setMode6} options={[{ value: 'abs', label: word === 'volume' ? 'Volume' : 'Sales' }, { value: 'share', label: 'Share %' }]} />}>
        {loading || !data ? <Skeleton h={240} /> : !data.monthly.available
          ? <Empty icon="ⓘ" title="Monthly data not available">{data.monthly.message}</Empty> : (
            <div className="six">
              <div><PairBars points={data.monthly.points} rival={rival} basis={basis} mode={mode6} xFmt={monthLabel} height={240} /></div>
              <div className="table-wrap">
                <table className="data compact">
                  <thead><tr><th>Month</th><th className="num">Strides</th><th className="num">MoM</th><th className="num">Share</th><th className="num">{rival}</th><th className="num">MoM</th><th className="num">Share</th><th className="num">Rank (S / {rival.split(' ')[0]})</th></tr></thead>
                  <tbody>{data.monthly.points.map((p) => (
                    <tr key={p.period}>
                      <td>{monthLabel(p.period)}</td>
                      <td className="num"><b>{fmt(p.s)}</b></td><td className="num"><Delta v={p.s_chg} /></td><td className="num">{share(p.s_share)}</td>
                      <td className="num">{fmt(p.c)}</td><td className="num"><Delta v={p.c_chg} /></td><td className="num">{share(p.c_share)}</td>
                      <td className="num">{p.s_rank ? `#${p.s_rank}` : '–'} / {p.c_rank ? `#${p.c_rank}` : '–'}</td>
                    </tr>
                  ))}</tbody>
                </table>
              </div>
            </div>
          )}
      </Card>

      <div className="grid g3" style={{ marginTop: 10 }}>
        <Card title="Business observations" sub="Fixed rules applied to the data · hover for the rule">
          {loading || !data ? <Skeleton h={180} /> : <RuleList items={data.observations.map((o) => ({ tone: o.tone, title: o.text, rule: o.rule }))} />}
        </Card>
        <Card title="Business opportunities" sub="Largest markets first · click to open the molecule" bodyClass="card-body scroll-box tall">
          {loading || !data ? <Skeleton h={180} /> : <RuleList kind="opp" onOpen={(fid) => nav(`/competitors/molecule/${fid}`)}
                                                          items={data.opportunities.map((o) => ({ tone: 'positive', title: o.title, detail: o.detail, rule: o.rule, familyId: o.familyId }))} />}
        </Card>
        <Card title="Business risks" sub="Largest markets first · click to open the molecule" bodyClass="card-body scroll-box tall">
          {loading || !data ? <Skeleton h={180} /> : <RuleList kind="risk" onOpen={(fid) => nav(`/competitors/molecule/${fid}`)}
                                                          items={data.risks.map((o) => ({ tone: 'negative', title: o.title, detail: o.detail, rule: o.rule, familyId: o.familyId }))} />}
        </Card>
      </div>

      <Card title="Molecule-wise comparison" bodyClass="" className="mt10"
            sub={`Share and growth of Strides and ${rival} in each molecule · click a molecule for its full market view`}
            actions={counts && <Seg value={scope} onChange={setScope} options={[
              { value: 'BOTH', label: `Common (${counts.common})` },
              { value: 'S_LEADS', label: `Strides leads (${counts.stridesLeads})` },
              { value: 'C_LEADS', label: `${rival.split(' ')[0]} leads (${counts.competitorLeads})` },
              { value: 'COMPETITOR_ONLY', label: `${rival.split(' ')[0]} only (${counts.competitorOnly})` },
              { value: 'STRIDES_ONLY', label: `Strides only (${counts.stridesOnly})` },
              { value: 'ALL', label: 'All' },
            ]} />}>
          <DataGrid key={scope + basis} rows={loading ? undefined : mols} rowKey="id" initialSort={{ key: 'market', desc: true }} pageSize={25}
                    searchPlaceholder="Search molecules…" onRowClick={(r) => nav(`/competitors/molecule/${r.id}`)}
                    columns={[
                      { key: 'name', label: 'Molecule', render: (r) => <b>{r.name}</b> },
                      { key: 'market', label: `Market ${cur}`, num: true, render: (r) => fmt(r.market) },
                      { key: 'marketGrowthPct', label: 'Mkt growth', num: true, render: (r) => <Delta v={r.marketGrowthPct} /> },
                      { key: 'sShare', label: 'Strides share', num: true, render: (r) => <span className="strides-txt">{share(r.sShare)}</span> },
                      { key: 'sShareChg', label: 'Δ', num: true, render: (r) => <Delta v={r.sShareChg} format={pp} /> },
                      { key: 'sGrowth', label: 'Strides growth', num: true, render: (r) => <Growth v={r.sGrowth} /> },
                      { key: 'cShare', label: `${rival.split(' ')[0]} share`, num: true, render: (r) => share(r.cShare) },
                      { key: 'cShareChg', label: 'Δ', num: true, render: (r) => <Delta v={r.cShareChg} format={pp} /> },
                      { key: 'cGrowth', label: `${rival.split(' ')[0]} growth`, num: true, render: (r) => <Growth v={r.cGrowth} /> },
                      { key: 'gapPp', label: 'Gap', num: true, render: (r) => <Delta v={r.gapPp} format={pp} /> },
                      { key: 'gapChangePp', label: 'Gap change', num: true, render: (r) => <Delta v={r.gapChangePp} format={pp} /> },
                      { key: 'leads', label: 'Ahead', render: (r) => (r.leads === 'STRIDES'
                        ? <span className="badge strides">Strides</span> : <span className="badge rival">{rival.split(' ')[0]}</span>) },
                      { key: 'leader', label: 'Market leader', render: (r) => <span className="small">{r.leader || '–'}</span> },
                    ]} />
      </Card>
      <div className="muted small" style={{ marginTop: 8 }}>
        Gap = Strides share minus {rival} share in percentage points (positive means Strides is ahead). All figures come from the published IQVIA dataset; no data is sent to external AI services.
      </div>
    </>
  )
}

const gp = (v) => `${Math.abs(v ?? 0).toFixed(2)} pp`

/** Growth from a very small base is shown as a capped figure so it does not dominate the table. */
function Growth({ v }) {
  if (v !== null && v !== undefined && Math.abs(v) > 999) return <span className={v > 0 ? 'up' : 'down'} title={pct(v)}>{v > 0 ? '>+999%' : '<-999%'}</span>
  return <Delta v={v} />
}

function VsKpi({ label, rival, a, b, aSub, bSub, winner = 0, single }) {
  return (
    <div className="card vs-kpi">
      <div className="vs-label">{label}</div>
      {single ? (
        <div className="vs-row"><div className="vs-val">{a}</div><div className="vs-sub">{aSub}</div></div>
      ) : (
        <div className="vs-pair">
          <div className={`vs-side s ${winner > 0 ? 'win' : ''}`}>
            <div className="vs-who"><span className="sw-dot" style={{ background: STRIDES }} />Strides</div>
            <div className="vs-val">{a}</div><div className="vs-sub">{aSub}</div>
          </div>
          <div className={`vs-side c ${winner < 0 ? 'win' : ''}`}>
            <div className="vs-who"><span className="sw-dot" style={{ background: RIVAL }} />{rival}</div>
            <div className="vs-val">{b}</div><div className="vs-sub">{bSub}</div>
          </div>
        </div>
      )}
    </div>
  )
}

const axis = { stroke: 'var(--axis)', tickLine: false, axisLine: false, fontSize: 11.5 }

function PairTip({ active, payload, label, rival, basis, xFmt = (x) => x }) {
  if (!active || !payload?.length) return null
  const p = payload[0].payload
  const fmt = amount(basis)
  const row = (name, colour, v, sh, chg, rank, bold) => (
    <div className="t-row" style={bold ? { fontWeight: 700 } : undefined}>
      <span><span className="sw" style={{ background: colour }} />{name}</span>
      <span className="tnum">{fmt(v)} · {share(sh)}{chg !== undefined && chg !== null && <span className={chg >= 0 ? 'up' : 'down'}> · {pct(chg)}</span>}{rank ? <span className="muted"> · #{rank}</span> : ''}</span>
    </div>
  )
  return (
    <div className="tooltip" style={{ minWidth: 260 }}>
      <div className="t-title">{xFmt(label)} · market {fmt(p.total)}</div>
      {row('Strides', STRIDES, p.s, p.s_share, p.s_chg, p.s_rank, true)}
      {row(rival, RIVAL, p.c, p.c_share, p.c_chg, p.c_rank)}
    </div>
  )
}

/** Side-by-side bars per period: Strides (green) and the competitor, by value/volume or by share. */
function PairBars({ points, rival, basis, mode, xFmt = (x) => x, height = 260 }) {
  const ks = mode === 'share' ? 's_share' : 's'
  const kc = mode === 'share' ? 'c_share' : 'c'
  const lbl = (v) => (mode === 'share' ? `${(v ?? 0).toFixed(1)}%` : basis === 'VOLUME' ? compact(v) : `$${compact(v)}`)
  return (
    <>
      <div style={{ width: '100%', height }}>
        <ResponsiveContainer>
          <BarChart data={points} margin={{ top: 18, right: 8, left: 4, bottom: 0 }} barCategoryGap="24%" barGap={3}>
            <CartesianGrid stroke="var(--grid)" vertical={false} />
            <XAxis dataKey="period" tickFormatter={xFmt} {...axis} />
            <YAxis width={54} {...axis} tickFormatter={(v) => (mode === 'share' ? `${v}%` : basis === 'VOLUME' ? compact(v) : `$${compact(v)}`)} />
            <Tooltip content={<PairTip rival={rival} basis={basis} xFmt={xFmt} />} cursor={{ fill: 'var(--surface-3)' }} />
            <Bar dataKey={ks} name="Strides" fill={STRIDES} radius={[4, 4, 0, 0]} isAnimationActive={false}>
              <LabelList dataKey={ks} position="top" formatter={lbl} fontSize={10.5} fill="var(--text-secondary)" />
            </Bar>
            <Bar dataKey={kc} name={rival} fill={RIVAL} radius={[4, 4, 0, 0]} isAnimationActive={false}>
              <LabelList dataKey={kc} position="top" formatter={lbl} fontSize={10.5} fill="var(--text-secondary)" />
            </Bar>
          </BarChart>
        </ResponsiveContainer>
      </div>
      <PairLegend rival={rival} />
    </>
  )
}

function PairShare({ points, rival, basis }) {
  return (
    <>
      <div style={{ width: '100%', height: 260 }}>
        <ResponsiveContainer>
          <LineChart data={points} margin={{ top: 18, right: 16, left: 4, bottom: 0 }}>
            <CartesianGrid stroke="var(--grid)" vertical={false} />
            <XAxis dataKey="period" {...axis} />
            <YAxis width={44} {...axis} tickFormatter={(v) => `${v}%`} />
            <Tooltip content={<PairTip rival={rival} basis={basis} />} />
            <Line dataKey="s_share" name="Strides" stroke={STRIDES} strokeWidth={3.5} dot={{ r: 4, strokeWidth: 0, fill: STRIDES }} isAnimationActive={false}>
              <LabelList dataKey="s_share" position="top" formatter={(v) => `${(v ?? 0).toFixed(1)}%`} fontSize={10.5} fill="var(--text-secondary)" />
            </Line>
            <Line dataKey="c_share" name={rival} stroke={RIVAL} strokeWidth={2} dot={{ r: 3, strokeWidth: 0, fill: RIVAL }} isAnimationActive={false}>
              <LabelList dataKey="c_share" position="top" formatter={(v) => `${(v ?? 0).toFixed(1)}%`} fontSize={10.5} fill="var(--text-secondary)" />
            </Line>
          </LineChart>
        </ResponsiveContainer>
      </div>
      <PairLegend rival={rival} />
    </>
  )
}

function PairLegend({ rival }) {
  return (
    <div className="legend co-legend">
      <span style={{ fontWeight: 700 }}><span className="sw" style={{ background: STRIDES }} />Strides</span>
      <span><span className="sw" style={{ background: RIVAL }} />{rival}</span>
    </div>
  )
}

/** One list style for observations, opportunities and risks; green for positive, red for negative. */
function RuleList({ items, onOpen }) {
  if (!items?.length) return <div className="muted small">Nothing triggered under the current rules.</div>
  return (
    <ul className="obs">
      {items.map((o, i) => (
        <li key={i} className={`${o.tone} ${onOpen && o.familyId ? 'clickable' : ''}`} title={`Rule: ${o.rule}`}
            onClick={onOpen && o.familyId ? () => onOpen(o.familyId) : undefined}>
          <span className="obs-ico" aria-hidden>{o.tone === 'positive' ? '▲' : o.tone === 'negative' ? '▼' : '●'}</span>
          <span>{o.detail ? <><b>{o.title}</b><div className="secondary small">{o.detail}</div></> : o.title}</span>
        </li>
      ))}
    </ul>
  )
}
