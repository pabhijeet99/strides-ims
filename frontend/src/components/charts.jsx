import { useState } from 'react'
import {
  Area, Bar, BarChart, CartesianGrid, Cell, ComposedChart, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis,
} from 'recharts'
import { compact, money, monthLabel, share } from '../lib/format.js'
import { Card, Empty, Seg, Skeleton } from './ui.jsx'

// Series colours by entity (never by rank): client = slot 1, market = slot 2.
export const C = {
  client: 'var(--strides)', market: 'var(--series-2)', s3: 'var(--series-3)', s4: 'var(--series-4)',
  s5: 'var(--series-5)', s6: 'var(--series-6)', s7: 'var(--series-7)', s8: 'var(--series-8)',
}
export const SERIES = ['var(--series-1)', C.market, C.s3, C.s4, C.s5, C.s6, C.s7, C.s8]
const axisProps = { stroke: 'var(--axis)', tickLine: false, axisLine: false, fontSize: 11.5 }

export function Tip({ active, payload, label, fmt = money, labelFmt = (l) => l }) {
  if (!active || !payload?.length) return null
  return (
    <div className="tooltip">
      <div className="t-title">{labelFmt(label)}</div>
      {payload.filter((p) => p.value !== null && p.value !== undefined && p.name !== 'band').map((p) => (
        <div className="t-row" key={p.dataKey}>
          <span><span className="sw" style={{ background: p.color || p.fill || p.stroke }} />{p.name}</span>
          <b className="tnum">{(p.payload?.__fmt?.[p.dataKey] || fmt)(p.value)}</b>
        </div>
      ))}
    </div>
  )
}

export function Legend({ items }) {
  return (
    <div className="legend">
      {items.map((i) => <span key={i.label}><span className="sw" style={{ background: i.color, ...(i.dashed ? { background: 'transparent', border: `2px dashed ${i.color}` } : {}) }} />{i.label}</span>)}
    </div>
  )
}

/** Card with a chart/table switch so every chart has an accessible table view. */
export function ChartCard({ title, sub, actions, loading, empty, table, children, height = 'chart-box' }) {
  const [view, setView] = useState('chart')
  return (
    <Card title={title} sub={sub} actions={
      <div className="row">
        {actions}
        {table && <Seg options={[{ value: 'chart', label: 'Chart' }, { value: 'table', label: 'Table' }]} value={view} onChange={setView} />}
      </div>
    }>
      {loading ? <Skeleton h={240} /> : empty ? <Empty title="No data for this selection" /> : view === 'table' && table ? (
        <div className="table-wrap" style={{ maxHeight: 300 }}>
          <table className="data">
            <thead><tr>{table.columns.map((c) => <th key={c.key} className={c.num ? 'num' : ''}>{c.label}</th>)}</tr></thead>
            <tbody>{table.rows.map((r, i) => (
              <tr key={i}>{table.columns.map((c) => <td key={c.key} className={c.num ? 'num' : ''}>{c.fmt ? c.fmt(r[c.key]) : r[c.key]}</td>)}</tr>
            ))}</tbody>
          </table>
        </div>
      ) : <div className={height}>{children}</div>}
    </Card>
  )
}

/** Single-measure trend (one axis): bars for MAT years, line for months. */
export function TrendChart({ data, series, kind = 'line', fmt = money, xFmt = (x) => x, onClick }) {
  const Chart = kind === 'bar' ? BarChart : LineChart
  return (
    <ResponsiveContainer>
      <Chart data={data} margin={{ top: 8, right: 12, left: 4, bottom: 0 }} barGap={2} barCategoryGap="28%"
             onClick={(e) => onClick && e?.activeLabel && onClick(e.activeLabel)}>
        <CartesianGrid stroke="var(--grid)" vertical={false} />
        <XAxis dataKey="period" tickFormatter={xFmt} {...axisProps} />
        <YAxis tickFormatter={(v) => (fmt === share ? `${v}%` : compact(v))} width={52} {...axisProps} />
        <Tooltip content={<Tip fmt={fmt} labelFmt={xFmt} />} cursor={kind === 'bar' ? { fill: 'var(--surface-3)' } : { stroke: 'var(--border-strong)' }} />
        {series.map((s) => kind === 'bar'
          ? <Bar isAnimationActive={false} key={s.key} dataKey={s.key} name={s.name} fill={s.color} radius={[4, 4, 0, 0]} maxBarSize={44} cursor={onClick ? 'pointer' : undefined} />
          : <Line isAnimationActive={false} key={s.key} dataKey={s.key} name={s.name} stroke={s.color} strokeWidth={2} dot={{ r: 3, strokeWidth: 0, fill: s.color }}
                  activeDot={{ r: 5, stroke: 'var(--surface-1)', strokeWidth: 2 }} strokeDasharray={s.dashed ? '5 4' : undefined} connectNulls />)}
      </Chart>
    </ResponsiveContainer>
  )
}

/** Horizontal ranked bars with optional client highlight and drill-down. */
export function RankBars({ data, valueKey = 'value', labelKey = 'name', fmt = money, onClick, highlight, color = C.market, height }) {
  const h = height || Math.max(180, data.length * 30 + 20)
  return (
    <div style={{ width: '100%', height: h }}>
      <ResponsiveContainer>
        <BarChart data={data} layout="vertical" margin={{ top: 0, right: 56, left: 0, bottom: 0 }} barCategoryGap={6}>
          <CartesianGrid stroke="var(--grid)" horizontal={false} />
          <XAxis type="number" tickFormatter={(v) => (fmt === share ? `${v}%` : compact(v))} {...axisProps} />
          <YAxis type="category" dataKey={labelKey} width={170} {...axisProps} tick={{ fill: 'var(--text-secondary)', fontSize: 11.5 }}
                 tickFormatter={(v) => (String(v).length > 26 ? `${String(v).slice(0, 25)}…` : v)} />
          <Tooltip content={<Tip fmt={fmt} />} cursor={{ fill: 'var(--surface-3)' }} />
          <Bar isAnimationActive={false} dataKey={valueKey} name="Value" radius={[0, 4, 4, 0]} maxBarSize={20} cursor={onClick ? 'pointer' : undefined}
               onClick={(d) => onClick?.(d)} label={{ position: 'right', formatter: fmt, fill: 'var(--text-secondary)', fontSize: 11 }}>
            {data.map((d, i) => <Cell key={i} fill={highlight?.(d) ? C.client : color} />)}
          </Bar>
        </BarChart>
      </ResponsiveContainer>
    </div>
  )
}

/** Actuals, forecast and 95% band on one axis. */
export function ForecastChart({ forecast }) {
  const rows = forecast.points.map((p) => ({
    period: p.period, actual: p.actual, forecast: p.forecast,
    band: p.lower !== null && p.upper !== null ? [p.lower, p.upper] : null,
  }))
  const last = rows.findLastIndex((r) => r.actual !== null)
  if (last >= 0) rows[last].forecast = rows[last].actual
  return (
    <ResponsiveContainer>
      <ComposedChart data={rows} margin={{ top: 8, right: 12, left: 4, bottom: 0 }}>
        <CartesianGrid stroke="var(--grid)" vertical={false} />
        <XAxis dataKey="period" tickFormatter={monthLabel} {...axisProps} />
        <YAxis tickFormatter={compact} width={52} {...axisProps} />
        <Tooltip content={<Tip labelFmt={monthLabel} />} />
        <Area dataKey="band" name="band" stroke="none" fill="var(--series-1)" fillOpacity={0.14} isAnimationActive={false} />
        <Line isAnimationActive={false} dataKey="actual" name="Actual" stroke="var(--series-1)" strokeWidth={2} dot={{ r: 3, fill: 'var(--series-1)', strokeWidth: 0 }} />
        <Line isAnimationActive={false} dataKey="forecast" name="Forecast" stroke="var(--series-1)" strokeWidth={2} strokeDasharray="5 4" dot={false} connectNulls />
      </ComposedChart>
    </ResponsiveContainer>
  )
}

export function Sparkline({ values, color = 'var(--strides)', w = 80, h = 22 }) {
  const v = (values || []).filter((x) => x !== null && x !== undefined)
  if (v.length < 2) return <span className="muted">–</span>
  const min = Math.min(...v); const max = Math.max(...v); const r = max - min || 1
  const pts = v.map((x, i) => `${(i / (v.length - 1)) * (w - 4) + 2},${h - 2 - ((x - min) / r) * (h - 4)}`).join(' ')
  const lastY = h - 2 - ((v[v.length - 1] - min) / r) * (h - 4)
  return (
    <svg width={w} height={h} role="img" aria-label="trend">
      <polyline points={pts} fill="none" stroke={color} strokeWidth="1.6" strokeLinejoin="round" />
      <circle cx={w - 2} cy={lastY} r="2.2" fill={color} />
    </svg>
  )
}
