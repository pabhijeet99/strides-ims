import { useState } from 'react'
import {
  Bar, BarChart, CartesianGrid, LabelList, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis,
} from 'recharts'
import { compact, money, monthLabel, pct, pp, share } from '../lib/format.js'
import { Seg } from './ui.jsx'

/**
 * Shared pieces of the Competitor tab. Everything here only displays numbers the backend calculated from the
 * published dataset; nothing is sent to an AI model.
 */

// Strides is always brand green. Competitors get fixed colours by their position in the series list, which the
// backend keeps in the same order for every period, so a company keeps its colour across years and months.
export const STRIDES = 'var(--strides)'
const COMPETITOR_COLOURS = ['#257de0', '#f47230', '#f2a600', '#6a4ce2', '#ee7fac', '#8c6d46', '#3a9bbd', '#b0558f', '#5c7080']
const OTHERS = 'var(--others)'

export function seriesColours(series = []) {
  let i = 0
  return Object.fromEntries(series.map((s) => [s.key, s.client ? STRIDES : s.key === 'others' ? OTHERS : COMPETITOR_COLOURS[i++ % COMPETITOR_COLOURS.length]]))
}

export const BASIS = [{ value: 'VALUE', label: 'Value (US$)' }, { value: 'VOLUME', label: 'Volume (units)' }]
export const volume = (v) => (v === null || v === undefined ? '–' : `${compact(v)} units`)
export const amount = (basis) => (basis === 'VOLUME' ? volume : money)

export function BasisToggle({ value, onChange }) {
  return <Seg options={BASIS} value={value} onChange={onChange} />
}

const axis = { stroke: 'var(--axis)', tickLine: false, axisLine: false, fontSize: 11.5 }

/** Tooltip listing each company with its value, share and US$ / units, Strides marked. */
function CompanyTip({ active, payload, label, series, labelFmt = (l) => l, basis, mode }) {
  if (!active || !payload?.length) return null
  const p = payload[0].payload
  const rows = [...series].reverse().filter((s) => p[s.key] !== undefined && p[s.key] !== null)
  return (
    <div className="tooltip" style={{ minWidth: 280 }}>
      <div className="t-title">{labelFmt(label)} · total {amount(basis)(p.total)}</div>
      {rows.map((s) => (
        <div className="t-row" key={s.key} style={s.client ? { fontWeight: 700 } : undefined}>
          <span><span className="sw" style={{ background: payload.find((x) => x.dataKey === s.key || x.dataKey === `${s.key}_share`)?.color }} />{s.name}</span>
          <span className="tnum" style={{ textAlign: 'right' }}>
            {mode === 'share' ? share(p[`${s.key}_share`]) : amount(basis)(p[s.key])}
            <span className="muted"> · {mode === 'share' ? amount(basis)(p[s.key]) : share(p[`${s.key}_share`])}</span>
            {p[`${s.key}_chg`] !== undefined && p[`${s.key}_chg`] !== null && <span className={p[`${s.key}_chg`] >= 0 ? 'up' : 'down'}> · {pct(p[`${s.key}_chg`])} MoM</span>}
            {p[`${s.key}_rank`] && <span className="muted"> · #{p[`${s.key}_rank`]}</span>}
          </span>
        </div>
      ))}
    </div>
  )
}

/** Stacked bars by company (fixed stacking order, Strides at the bottom) with share labels; absolute or 100%. */
export function CompanyStack({ points, series, basis, mode, xFmt = (x) => x, height = 300 }) {
  const colours = seriesColours(series)
  const key = (s) => (mode === 'share' ? `${s.key}_share` : s.key)
  return (
    <div style={{ width: '100%', height }}>
      <ResponsiveContainer>
        <BarChart data={points} margin={{ top: 8, right: 8, left: 4, bottom: 0 }} barCategoryGap="22%">
          <CartesianGrid stroke="var(--grid)" vertical={false} />
          <XAxis dataKey="period" tickFormatter={xFmt} {...axis} />
          <YAxis width={54} {...axis} domain={mode === 'share' ? [0, 100] : [0, 'auto']}
                 tickFormatter={(v) => (mode === 'share' ? `${v}%` : basis === 'VOLUME' ? compact(v) : `$${compact(v)}`)} />
          <Tooltip content={<CompanyTip series={series} basis={basis} mode={mode} labelFmt={xFmt} />} cursor={{ fill: 'var(--surface-3)' }} />
          {series.map((s) => (
            <Bar key={s.key} dataKey={key(s)} name={s.name} stackId="a" fill={colours[s.key]} isAnimationActive={false}
                 stroke={s.client ? 'var(--strides-strong)' : 'var(--surface-1)'} strokeWidth={s.client ? 2 : 1}>
              <LabelList dataKey={`${s.key}_share`} position="center"
                         content={({ x, y, width, height: h, value }) => (value >= 4 && h >= 14
                           ? <text x={x + width / 2} y={y + h / 2 + 4} textAnchor="middle" fontSize={11} fontWeight={s.client ? 700 : 500}
                                   fill={s.client ? '#fff' : '#fff'}>{`${Math.round(value)}%`}</text> : null)} />
            </Bar>
          ))}
        </BarChart>
      </ResponsiveContainer>
    </div>
  )
}

/** Market share lines: Strides thick green, competitors thin; legend toggles companies on and off. */
export function ShareTrend({ points, series, xFmt = (x) => x, height = 300, basis }) {
  const colours = seriesColours(series)
  const [hidden, setHidden] = useState({})
  return (
    <>
      <div style={{ width: '100%', height }}>
        <ResponsiveContainer>
          <LineChart data={points} margin={{ top: 8, right: 12, left: 4, bottom: 0 }}>
            <CartesianGrid stroke="var(--grid)" vertical={false} />
            <XAxis dataKey="period" tickFormatter={xFmt} {...axis} />
            <YAxis width={44} {...axis} tickFormatter={(v) => `${v}%`} />
            <Tooltip content={<CompanyTip series={series} basis={basis} mode="share" labelFmt={xFmt} />} />
            {series.filter((s) => s.key !== 'others' && !hidden[s.key]).map((s) => (
              <Line key={s.key} dataKey={`${s.key}_share`} name={s.name} stroke={colours[s.key]} isAnimationActive={false}
                    strokeWidth={s.client ? 3.5 : 1.75} dot={{ r: s.client ? 4 : 3, strokeWidth: 0, fill: colours[s.key] }} connectNulls />
            ))}
          </LineChart>
        </ResponsiveContainer>
      </div>
      <CompanyLegend series={series.filter((s) => s.key !== 'others')} hidden={hidden} onToggle={(k) => setHidden((h) => ({ ...h, [k]: !h[k] }))} />
    </>
  )
}

export function CompanyLegend({ series, hidden = {}, onToggle }) {
  const colours = seriesColours(series)
  return (
    <div className="legend co-legend">
      {series.map((s) => (
        <button type="button" key={s.key} className={hidden[s.key] ? 'off' : ''} onClick={onToggle ? () => onToggle(s.key) : undefined}
                aria-pressed={!hidden[s.key]} title={onToggle ? 'Show or hide' : undefined} style={s.client ? { fontWeight: 700 } : undefined}>
          <span className="sw" style={{ background: colours[s.key] }} />{s.name}
        </button>
      ))}
    </div>
  )
}

/** Rule-based observations: green for positive, red for negative. The rule behind each one shows on hover. */
export function Observations({ items }) {
  if (!items?.length) return <div className="muted small">No observations for this selection.</div>
  return (
    <ul className="obs">
      {items.map((o, i) => (
        <li key={i} className={o.tone} title={`Rule: ${o.rule}`}>
          <span className="obs-ico" aria-hidden>{o.tone === 'positive' ? '▲' : o.tone === 'negative' ? '▼' : '●'}</span>
          <span>{o.text}</span>
        </li>
      ))}
    </ul>
  )
}

/** Opportunities and risks as two short lists. */
export function Signals({ opportunities = [], risks = [], onOpen, showFamily }) {
  const block = (title, list, kind) => (
    <div className={`sig-col ${kind}`}>
      <div className="sig-head">{title} <span className="muted">({list.length})</span></div>
      {list.length === 0 ? <div className="muted small">None under the current rules.</div> : (
        <ul className="sig">
          {list.map((s, i) => (
            <li key={i} className={onOpen && s.familyId ? 'clickable' : ''} onClick={onOpen && s.familyId ? () => onOpen(s.familyId) : undefined}
                title={`Rule: ${s.rule}`}>
              <b>{showFamily && s.family ? `${s.family}: ` : ''}{s.title}</b>
              <div className="secondary small">{s.detail}</div>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
  return (
    <div className="sig-grid">
      {block('Opportunities', opportunities, 'opp')}
      {block('Risks', risks, 'risk')}
    </div>
  )
}

export const rankText = (r, pr) => (r ? `#${r}${pr && pr !== r ? ` (was #${pr})` : ''}` : '–')
export const ppText = pp
export { monthLabel }
