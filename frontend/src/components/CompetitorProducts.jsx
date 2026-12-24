import { useEffect, useMemo, useRef, useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { api } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import DataGrid from './DataGrid.jsx'
import { Card, Delta, Empty, ErrorState, Seg, Skeleton } from './ui.jsx'
import { compact, money, num, pct, share } from '../lib/format.js'

/**
 * Competitor tab, "Products and companies" sub-tab. Product hierarchy from the source data:
 * Molecule > Strength > Product/Form description > Pack size (Pack Size-Pack Quantity, e.g. 1-100) > SKU.
 * All figures come from one backend call (/analytics/competition/products); this component only sums them up the
 * hierarchy and draws them. Opportunity scores are calculated by the backend's single scoring method.
 */
const LEVELS = ['Molecule', 'Product', 'Strength', 'Variant', 'SKU']
const LEVEL_HELP = 'Molecule › Product (molecule + dosage form) › Strength › Variant (product + strength + Pack Size-Pack Quantity, e.g. 100MG - 1-100) › SKU'
const SEP = '~'

export default function CompetitorProducts({ filter }) {
  const nav = useNavigate()
  const [params, setParams] = useSearchParams()
  const q = useAsync(() => api.competitionProducts(filter), [JSON.stringify(filter)])
  const path = useMemo(() => (params.get('p') ? params.get('p').split(SEP) : []), [params])
  const company = params.get('co') || ''
  const sizeBy = params.get('size') === 'units' ? 'units' : 'sales'
  const colorBy = ['growth', 'share', 'score', 'position'].includes(params.get('color')) ? params.get('color') : 'size'
  const setParam = (patch, push = false) => {
    const next = new URLSearchParams(params)
    Object.entries(patch).forEach(([k, v]) => (v === '' || v === null || v === undefined ? next.delete(k) : next.set(k, v)))
    setParams(next, { replace: !push })
  }
  const goTo = (p) => setParam({ p: p.length ? p.join(SEP) : '' }, true)

  const d = q.data
  const model = useMemo(() => (d ? buildModel(d) : null), [d])
  const level = Math.min(path.length, 4)
  const nodes = useMemo(() => (model ? childNodes(model, path, company, sizeBy) : []), [model, path, company, sizeBy])
  const companyName = company && model ? model.corpNames.get(Number(company)) : ''
  const fmtSize = sizeBy === 'units' ? (v) => `${compact(v)} units` : money

  if (q.error) return <ErrorState error={q.error} onRetry={q.reload} />
  if (q.loading || !model) return <><Skeleton h={60} /><Skeleton h={420} /></>

  const crumbs = [{ label: 'All molecules', path: [] }]
  if (path[0]) crumbs.push({ label: model.molName.get(Number(path[0])) || path[0], path: path.slice(0, 1) })
  const product = path.length >= 2 ? model.products.get(path.slice(0, 2).join('|')) : null
  const variant = path.length >= 4 ? model.variants.get(path.slice(0, 4).join('|')) : null
  if (path.length > 1) crumbs.push({ label: product?.name || path[1], path: path.slice(0, 2) })
  if (path.length > 2) crumbs.push({ label: path[2] || '(no strength)', path: path.slice(0, 3) })
  if (path.length > 3) crumbs.push({ label: `Variant ${variant?.name || path[3]}`, path: path.slice(0, 4) })
  const molecule = path[0] ? model.molecules.get(Number(path[0])) : null
  const drill = (n) => { if (level < 4) goTo([...path, n.id]) }
  const childLabel = LEVELS[level]
  const total = nodes.reduce((a, n) => a + n.size, 0)

  return (
    <>
      <Card title="Product treemap" bodyClass="card-body"
            sub={`${d.periodLabel}${d.comparable ? ` vs ${d.previousLabel}` : ''} · ${LEVEL_HELP} · tile size: ${sizeBy === 'units' ? 'sales volume (units)' : 'sales value (US$)'}${companyName ? ` · ${companyName} only` : ''}`}>
        <div className="tm-controls">
          <label className="tm-field">Size
            <Seg value={sizeBy} onChange={(v) => setParam({ size: v === 'units' ? 'units' : '' })}
                 options={[{ value: 'sales', label: 'Sales value' }, { value: 'units', label: 'Sales volume' }]} />
          </label>
          <label className="tm-field">Colour
            <Seg value={colorBy} onChange={(v) => setParam({ color: v === 'size' ? '' : v })}
                 options={[{ value: 'size', label: 'Size' }, { value: 'growth', label: 'Growth %' }, { value: 'share', label: 'Market share' },
                   { value: 'score', label: 'Opportunity score' }, { value: 'position', label: 'Strides position' }]} />
          </label>
          <label className="tm-field">Company
            <select value={company} onChange={(e) => setParam({ co: e.target.value })} aria-label="Company">
              <option value="">All companies (market)</option>
              {model.corpList.map((c) => <option key={c.id} value={c.id}>{c.name}{c.client ? ' (Strides)' : ''}</option>)}
            </select>
          </label>
        </div>
        <div className="small muted" style={{ marginBottom: 6 }}>In this period and filters: {model.counts.molecules} molecules · {model.counts.products} products · {model.counts.variants} variants · {num(model.counts.skus)} SKUs with sales · products are {d.productBasis}</div>
        <nav className="tm-crumbs" aria-label="Treemap level">
          {path.length > 0 && <button className="btn sm" onClick={() => goTo(path.slice(0, -1))}>← Back</button>}
          {crumbs.map((c, i) => (
            <span key={i}>{i > 0 && <span className="muted"> › </span>}
              {i === crumbs.length - 1 ? <b>{c.label}</b> : <a href="#" onClick={(e) => { e.preventDefault(); goTo(c.path) }}>{c.label}</a>}
            </span>
          ))}
          <span className="muted small"> · showing {nodes.length} {childLabel.toLowerCase()}{nodes.length === 1 ? '' : 's'}{' · hover a box for details'}{level < 4 ? ` · click a box to see its ${LEVELS[level + 1].toLowerCase()}s` : ''}</span>
        </nav>
        {nodes.length === 0 || total <= 0 ? (
          <Empty title="No sales for this selection">
            Nothing was sold {companyName ? `by ${companyName} ` : ''}at this level in the selected period and filters.{' '}
            {path.length > 0 && <a href="#" onClick={(e) => { e.preventDefault(); goTo([]) }}>Back to all molecules</a>}
          </Empty>
        ) : (
          <>
          {nodes.some((n) => n.size <= 0) && <div className="small muted" style={{ marginBottom: 6 }}>
            {nodes.filter((n) => n.size <= 0).length} with sales but no reported {sizeBy === 'units' ? 'volume' : 'value'} {nodes.filter((n) => n.size <= 0).length === 1 ? 'is' : 'are'} listed in the table below but not drawn.</div>}
          <Treemap nodes={nodes} colorBy={colorBy} level={level} onClick={level < 4 ? drill : null} fmtSize={fmtSize}
                   comparable={d.comparable} company={companyName} />
          </>
        )}
        <Legend colorBy={colorBy} level={level} company={companyName} />
      </Card>

      {molecule && (
        <div className="grid g3">
          <ScoreCard title={`Molecule score · ${molecule.name}`} score={molecule.score} b={molecule.breakdown}
                     note={`Ranked against all ${model.molecules.size} molecules in the same period and filters. Same score as the Product portfolio and product details pages.`}
                     facts={[['Market', money(molecule.market)], ['Market growth', pct(molecule.growthPct)],
                       ['Strides share', share(molecule.sharePct)], ['Strides rank', molecule.stridesRank ? `#${molecule.stridesRank}` : 'not present'],
                       ['Companies', molecule.companies], ['Products · variants', `${molecule.products} · ${molecule.variants}`]]}
                     action={<a href="#" onClick={(e) => { e.preventDefault(); nav(`/competitors/molecule/${molecule.id}`) }}>Open molecule competition →</a>} />
          {product ? <GroupScore g={product} title={`Product score · ${product.name}`}
                                 note={`Product = molecule + dosage form (${d.productBasis}). Ranked against all ${model.scored.products} products in the same period and filters.`} />
            : <HintCard text="Click a product to see its score. Products are scored against all products, variants against all variants." />}
          {variant ? <GroupScore g={variant} title={`Variant score · ${variant.name}`}
                                 note={`Variant = product + strength + size. Ranked against all ${model.scored.variants} variants in the same period and filters. A SKU belongs to one company, so it carries its variant's score.`} />
            : <HintCard text="Drill down to a variant to see its score and its SKUs by company. The strength level groups variants, so it shows sales, growth and share but no separate score." />}
        </div>
      )}

      {molecule && <StrengthTable rows={d.strengths.filter((x) => x.familyId === molecule.id)} name={molecule.name} d={d} />}

      <CompanyTreemap d={d} onOpenProduct={(productKey, corpId) => {
        setParam({ p: productKey.split('|').join(SEP), co: String(corpId) }, true)
        document.querySelector('.tm-box')?.scrollIntoView({ behavior: 'smooth', block: 'center' })
      }} />

      <Card title={`${childLabel} list`} sub={`The tiles above as a table · ${d.periodLabel}${companyName ? ` · ${companyName} only` : ''}`} bodyClass="">
        <DataGrid key={`${path.join(SEP)}|${company}|${sizeBy}`} fill rows={nodes} initialSort={{ key: 'size', desc: true }}
                  onRowClick={level < 4 ? drill : undefined} searchPlaceholder={`Search ${childLabel.toLowerCase()}…`}
                  rowClass={(r) => (r.client ? 'client' : '')}
                  columns={nodeColumns(level, sizeBy, fmtSize, companyName)} />
      </Card>
    </>
  )
}

/* ------------------------------------------------------------------ data */

function buildModel(d) {
  const products = new Map(d.products.map((p) => [p.key, p]))
  const variants = new Map(d.variants.map((v) => [v.key, v]))
  const molecules = new Map(d.molecules.map((m) => [m.id, m]))
  const molName = new Map(d.molecules.map((m) => [m.id, m.name]))
  d.products.forEach((p) => { if (!molName.has(p.familyId)) molName.set(p.familyId, p.molecule) })
  const corpNames = new Map()
  const corpTotals = new Map()
  for (const s of d.skus) {
    corpNames.set(s.corpId, s.corp)
    const t = corpTotals.get(s.corpId) || { id: s.corpId, name: s.corp, client: s.client, sales: 0 }
    t.sales += s.sales
    corpTotals.set(s.corpId, t)
  }
  const corpList = [...corpTotals.values()].filter((c) => c.sales > 0).sort((a, b) => (b.client - a.client) || a.name.localeCompare(b.name))
  const skus = d.skus.map((s) => ({ ...s, parts: s.variantKey.split('|') }))
  const counts = { molecules: new Set(d.products.filter((p) => p.market > 0).map((p) => p.familyId)).size,
    products: d.products.filter((p) => p.market > 0).length, variants: d.variants.filter((v) => v.market > 0).length,
    skus: d.skus.filter((x) => x.sales > 0).length }
  const scored = { products: d.products.filter((p) => p.score !== null).length, variants: d.variants.filter((v) => v.score !== null).length }
  return { products, variants, molecules, molName, corpNames, corpList, skus, counts, scored }
}

/** Children of the current path, summed from SKU rows so every level adds up exactly to its parent. */
function childNodes(model, path, company, sizeBy) {
  const co = company ? Number(company) : null
  const inPath = (s) => path.every((v, i) => s.parts[i] === v)
  const rows = model.skus.filter((s) => path.length === 0 || inPath(s))
  if (path.length >= 4) {
    const variant = model.variants.get(path.slice(0, 4).join('|'))
    return rows.filter((s) => !co || s.corpId === co).map((s) => ({
      id: `${s.skuId}-${s.corpId}`, name: s.ndcLabel, sub: `${s.corp} · ${s.packDesc}`, corp: s.corp, corpId: s.corpId, client: s.client,
      size: sizeBy === 'units' ? s.units : s.sales, sales: s.sales, units: s.units, salesPrev: s.salesPrev, unitsPrev: s.unitsPrev,
      growthPct: g(s.sales, s.salesPrev), volumeGrowthPct: g(s.units, s.unitsPrev),
      sharePct: variant?.market ? (s.sales / variant.market) * 100 : null, shareLabel: 'Share of variant',
      score: variant?.score ?? null, rank: null, companies: null, leaf: true,
    })).filter((n) => n.size > 0 || n.sales > 0)
  }
  const groups = new Map()
  for (const s of rows) {
    const id = s.parts[path.length]
    let n = groups.get(id)
    if (!n) {
      n = { id, mSales: 0, mPrev: 0, mUnits: 0, mUnitsPrev: 0, sSales: 0, sPrev: 0, cSales: 0, cPrev: 0, cUnits: 0, cUnitsPrev: 0, corp: new Map(), products: new Set() }
      groups.set(id, n)
    }
    n.mSales += s.sales; n.mPrev += s.salesPrev; n.mUnits += s.units; n.mUnitsPrev += s.unitsPrev
    if (s.client) { n.sSales += s.sales; n.sPrev += s.salesPrev }
    if (!co || s.corpId === co) { n.cSales += s.sales; n.cPrev += s.salesPrev; n.cUnits += s.units; n.cUnitsPrev += s.unitsPrev }
    n.corp.set(s.corpId, (n.corp.get(s.corpId) || 0) + s.sales)
    if (s.sales > 0) n.products.add(s.variantKey)
  }
  const level = path.length
  const clientId = model.corpList.find((c) => c.client)?.id
  return [...groups.values()].map((n) => {
    const ranked = [...n.corp.entries()].filter(([, v]) => v > 0).sort((a, b) => b[1] - a[1])
    const rankIdx = ranked.findIndex(([id]) => id === clientId)
    let name = n.id
    let score = null
    let breakdown = null
    if (level === 0) { const m = model.molecules.get(Number(n.id)); name = model.molName.get(Number(n.id)) || n.id; score = m?.score ?? null; breakdown = m?.breakdown }
    let uid = null
    if (level === 1) { const p = model.products.get([...path, n.id].join('|')); score = p?.score ?? null; breakdown = p?.breakdown; name = p?.name || n.id; uid = p?.id ?? null }
    if (level === 2 && !n.id) name = '(no strength)'
    if (level === 3) { const v = model.variants.get([...path, n.id].join('|')); score = v?.score ?? null; breakdown = v?.breakdown; name = v?.name || n.id; uid = v?.id ?? null }
    return {
      id: n.id, uid, name, size: sizeBy === 'units' ? n.cUnits : n.cSales,
      sales: n.cSales, units: n.cUnits, salesPrev: n.cPrev, unitsPrev: n.cUnitsPrev,
      market: n.mSales, growthPct: g(n.cSales, n.cPrev), volumeGrowthPct: g(n.cUnits, n.cUnitsPrev),
      marketGrowthPct: g(n.mSales, n.mPrev),
      sharePct: n.mSales > 0 ? ((co ? n.cSales : n.sSales) / n.mSales) * 100 : null,
      shareLabel: co ? 'Company share' : 'Strides share',
      stridesSharePct: n.mSales > 0 ? (n.sSales / n.mSales) * 100 : null,
      rank: rankIdx >= 0 ? rankIdx + 1 : null, companies: ranked.length, leader: ranked[0] ? model.corpNames.get(ranked[0][0]) : null,
      products: n.products.size, score, breakdown,
    }
  }).filter((n) => n.size > 0 || n.sales > 0)
}

const g = (cur, prev) => (prev > 0 ? ((cur - prev) / prev) * 100 : null)

function nodeColumns(level, sizeBy, fmtSize, companyName) {
  const cols = [{ key: 'name', label: LEVELS[level], render: (r) => <><b>{r.name}</b>{r.sub && <div className="small muted">{r.sub}</div>}</>,
    search: (r) => `${r.name} ${r.sub || ''}` }]
  if (level === 1 || level === 3) cols.push({ key: 'uid', label: level === 1 ? 'Product ID' : 'Variant ID', num: true, render: (r) => r.uid ?? '–' })
  if (level === 4) cols.push({ key: 'corp', label: 'Company', render: (r) => <>{r.corp}{r.client && <> <span className="badge strides">Strides</span></>}</> })
  cols.push(
    { key: 'sales', label: companyName ? `${companyName} sales` : 'Sales value', num: true, render: (r) => money(r.sales) },
    { key: 'units', label: 'Volume (units)', num: true, render: (r) => num(r.units) },
    { key: 'growthPct', label: 'Value growth', num: true, render: (r) => <Delta v={r.growthPct} /> },
    { key: 'volumeGrowthPct', label: 'Volume growth', num: true, render: (r) => <Delta v={r.volumeGrowthPct} /> },
    { key: 'sharePct', label: level === 4 ? 'Share of variant' : companyName ? 'Company share' : 'Strides share', num: true, render: (r) => share(r.sharePct) },
  )
  if (level < 4) {
    cols.push({ key: 'rank', label: 'Strides rank', num: true, sortValue: (r) => r.rank ?? 999, render: (r) => (r.rank ? `#${r.rank}` : '–') },
      { key: 'companies', label: 'Companies', num: true },
      { key: 'leader', label: 'Leader', render: (r) => <span className="small">{r.leader || '–'}</span> })
  }
  if (level !== 2 && level !== 4) cols.push({ key: 'score', label: 'Opportunity score', num: true, sortValue: (r) => r.score ?? -1, render: (r) => (r.score === null ? '–' : r.score.toFixed(1)) })
  if (level < 3) cols.push({ key: 'products', label: 'Variants', num: true })
  return cols
}

/* ------------------------------------------------------------------ treemap */

/** Squarified treemap layout (Bruls, Huizing, van Wijk). Values must be non-negative. */
export function squarify(items, x, y, w, h) {
  const total = items.reduce((a, it) => a + it.value, 0)
  if (total <= 0 || w <= 0 || h <= 0) return []
  const scale = (w * h) / total
  const queue = items.filter((it) => it.value > 0).sort((a, b) => b.value - a.value).map((it) => ({ ...it, area: it.value * scale }))
  const out = []
  let rect = { x, y, w, h }
  let row = []
  const worst = (r, side) => {
    const s = r.reduce((a, it) => a + it.area, 0)
    let max = 0
    for (const it of r) max = Math.max(max, Math.max((side * side * it.area) / (s * s), (s * s) / (side * side * it.area)))
    return max
  }
  const layoutRow = (r) => {
    const s = r.reduce((a, it) => a + it.area, 0)
    if (rect.w >= rect.h) {
      const cw = s / rect.h
      let cy = rect.y
      for (const it of r) { const ch = it.area / cw; out.push({ ...it, x: rect.x, y: cy, w: cw, h: ch }); cy += ch }
      rect = { x: rect.x + cw, y: rect.y, w: rect.w - cw, h: rect.h }
    } else {
      const ch = s / rect.w
      let cx = rect.x
      for (const it of r) { const cw = it.area / ch; out.push({ ...it, x: cx, y: rect.y, w: cw, h: ch }); cx += cw }
      rect = { x: rect.x, y: rect.y + ch, w: rect.w, h: rect.h - ch }
    }
  }
  while (queue.length) {
    const side = Math.min(rect.w, rect.h)
    const it = queue[0]
    if (row.length === 0 || worst([...row, it], side) <= worst(row, side)) { row.push(it); queue.shift() } else { layoutRow(row); row = [] }
  }
  if (row.length) layoutRow(row)
  return out
}

const GOOD = [0, 149, 94]
const BAD = [192, 57, 43]
const MID = [176, 184, 193]
const SEQ_LO = [214, 234, 248]
const SEQ_HI = [21, 67, 140]
const SCORE_LO = [230, 243, 236]
const SCORE_HI = [0, 99, 63]
const NONE = [225, 228, 232]
const mix = (a, b, t) => a.map((v, i) => Math.round(v + (b[i] - v) * Math.max(0, Math.min(1, t))))
const rgb = (c) => `rgb(${c.join(',')})`

// Soft single-colour ramps (dark for the largest tile, pale for the smallest).
const GREEN_DARK = [4, 120, 87]
const GREEN_PALE = [209, 245, 230]
const SLATE_DARK = [44, 82, 120]
const SLATE_PALE = [219, 229, 240]
/** Position of each tile in the size order: 0 = largest, 1 = smallest (square-root eased so mid-sized tiles stay distinct). */
function sizeRanks(items) {
  const order = [...items].sort((a, b) => b.size - a.size)
  const n = order.length
  const r = new Map()
  order.forEach((x, i) => r.set(x.id, n <= 1 ? 0 : Math.sqrt(i / (n - 1))))
  return r
}

function tileColor(n, colorBy, rank) {
  if (colorBy === 'size') return mix(GREEN_DARK, GREEN_PALE, rank ?? 0)
  if (colorBy === 'growth') {
    if (n.growthPct === null || n.growthPct === undefined) return NONE
    return n.growthPct >= 0 ? mix(MID, GOOD, n.growthPct / 30) : mix(MID, BAD, -n.growthPct / 30)
  }
  if (colorBy === 'share') return n.sharePct === null || n.sharePct === undefined || n.sharePct === 0 ? NONE : mix(SEQ_LO, SEQ_HI, n.sharePct / 50)
  if (colorBy === 'score') return n.score === null || n.score === undefined ? NONE : mix(SCORE_LO, SCORE_HI, (n.score - 20) / 60)
  if (n.leaf) return n.client ? GOOD : MID
  if (!n.rank) return NONE
  return n.rank === 1 ? GOOD : n.rank <= 3 ? [52, 152, 219] : [230, 150, 30]
}
const textOn = (c) => (0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2] > 150 ? '#14332a' : '#fff')

/** Measures the rendered width so the treemap is laid out in real pixels (text is never stretched). */
function useWidth(ref) {
  const [w, setW] = useState(0)
  useEffect(() => {
    if (!ref.current) return undefined
    const ro = new ResizeObserver(([e]) => setW(Math.round(e.contentRect.width)))
    ro.observe(ref.current)
    return () => ro.disconnect()
  }, [ref])
  return w
}
const treemapHeight = (w, max) => Math.round(Math.max(260, Math.min(max, w * 0.55)))

/** Centred label: bold name with the value below in smaller, lighter text; sized to the tile, hidden on tiny tiles. */
function TileLabel({ t, name, value, color }) {
  const w = t.w - 8
  const h = t.h - 6
  if (w < 34 || h < 18) return null
  let fs = Math.max(8.5, Math.min(15, h / 3.4, w / 6))
  const maxChars = Math.floor(w / (fs * 0.7))
  if (maxChars < 3) return null
  const showValue = value && h >= fs * 2.7
  const cx = t.x + t.w / 2
  const cy = t.y + t.h / 2
  return (
    <text x={cx} y={showValue ? cy - fs * 0.2 : cy + fs * 0.35} textAnchor="middle" fill={color} className="tm-label" style={{ fontSize: fs }}>
      <tspan>{clip(name, maxChars)}</tspan>
      {showValue && <tspan x={cx} dy={fs * 1.25} className="tm-sub" style={{ fontSize: fs * 0.8 }}>{clip(value, Math.floor(w / (fs * 0.5)))}</tspan>}
    </text>
  )
}

function Treemap({ nodes, colorBy, level, onClick, fmtSize, comparable, company }) {
  const box = useRef(null)
  const W = useWidth(box) || 1000
  const H = treemapHeight(W, 460)
  const tiles = useMemo(() => squarify(nodes.map((n) => ({ ...n, value: n.size })), 0, 0, W, H), [nodes, W, H])
  const ranks = useMemo(() => sizeRanks(nodes), [nodes])
  const total = nodes.reduce((a, n) => a + n.size, 0)
  const [tip, setTip] = useState(null)
  const move = (e, n) => {
    const r = box.current.getBoundingClientRect()
    setTip({ n, x: e.clientX - r.left, y: e.clientY - r.top, w: r.width })
  }
  return (
    <div className="tm-box" ref={box} onMouseLeave={() => setTip(null)}>
      <svg viewBox={`0 0 ${W} ${H}`} width={W} height={H} className="tm-svg" style={{ height: H }} role="img" aria-label="Treemap">
        {tiles.map((t) => {
          const c = tileColor(t, colorBy, ranks.get(t.id))
          return (
            <g key={t.id} className={onClick ? 'tm-tile click' : 'tm-tile'} onClick={onClick ? () => onClick(t) : undefined}
               onMouseMove={(e) => move(e, t)} tabIndex={onClick ? 0 : undefined} role={onClick ? 'button' : undefined}
               onKeyDown={onClick ? (e) => { if (e.key === 'Enter') onClick(t) } : undefined}>
              <rect x={t.x + 1} y={t.y + 1} width={Math.max(0, t.w - 2)} height={Math.max(0, t.h - 2)} rx="2" fill={rgb(c)}
                    stroke={t.client ? '#00955e' : 'none'} strokeWidth={t.client ? 3 : 0} />
              <TileLabel t={t} name={t.name} value={fmtSize(t.size)} color={textOn(c)} />
            </g>
          )
        })}
      </svg>
      {tip && (
        <div className="tm-tip" style={{ left: Math.min(tip.x + 14, tip.w - 290), top: tip.y + 14 }}>
          <b>{tip.n.name}</b>{tip.n.sub && <div className="small muted">{tip.n.sub}</div>}
          <table><tbody>
            <tr><td>Sales value</td><td>{money(tip.n.sales)}</td></tr>
            <tr><td>Volume</td><td>{num(tip.n.units)} units</td></tr>
            <tr><td>Contribution</td><td>{((tip.n.size / total) * 100).toFixed(1)}% of this level</td></tr>
            <tr><td>Value growth</td><td>{comparable ? pct(tip.n.growthPct) : 'no earlier period'}</td></tr>
            <tr><td>Volume growth</td><td>{comparable ? pct(tip.n.volumeGrowthPct) : 'no earlier period'}</td></tr>
            <tr><td>{tip.n.shareLabel}</td><td>{share(tip.n.sharePct)}</td></tr>
            {tip.n.uid && <tr><td>{level === 1 ? 'Product ID' : 'Variant ID'}</td><td>{tip.n.uid}</td></tr>}
            {!tip.n.leaf && <tr><td>Strides rank</td><td>{tip.n.rank ? `#${tip.n.rank} of ${tip.n.companies}` : `not present (${tip.n.companies} companies)`}</td></tr>}
            {!tip.n.leaf && tip.n.leader && <tr><td>Leader</td><td>{tip.n.leader}</td></tr>}
            {level !== 2 && <tr><td>{level === 4 ? 'Variant score' : 'Opportunity score'}</td><td>{tip.n.score === null ? '–' : tip.n.score.toFixed(1)}</td></tr>}
          </tbody></table>
          {company && !tip.n.leaf && <div className="small muted">Values are {company}'s; share is {company}'s share of the market.</div>}
          <div className="small tm-tip-hint">{onClick ? `Click to see its ${LEVELS[level + 1].toLowerCase()}s` : 'Lowest level: details are in the table below'}</div>
        </div>
      )}
    </div>
  )
}

const clip = (s, n) => (s.length > n ? `${s.slice(0, Math.max(1, Math.floor(n) - 1))}…` : s)

function Legend({ colorBy, level, company }) {
  const grad = (a, b, c) => ({ background: `linear-gradient(90deg, ${rgb(a)}, ${rgb(b)}${c ? `, ${rgb(c)}` : ''})` })
  return (
    <div className="tm-legend small">
      {colorBy === 'size' && <><span>largest</span><span className="tm-ramp" style={grad(GREEN_DARK, GREEN_PALE)} /><span>smallest tile at this level</span></>}
      {colorBy === 'growth' && <><span>−30% or less</span><span className="tm-ramp" style={grad(BAD, MID, GOOD)} /><span>+30% or more</span>
        <span className="tm-sw" style={{ background: rgb(NONE) }} /> no earlier period to compare</>}
      {colorBy === 'share' && <><span>0%</span><span className="tm-ramp" style={grad(SEQ_LO, SEQ_HI)} /><span>50%+ {level === 4 ? 'share of the variant' : company ? `${company} share` : 'Strides share'}</span>
        <span className="tm-sw" style={{ background: rgb(NONE) }} /> no sales</>}
      {colorBy === 'score' && <><span>score 20</span><span className="tm-ramp" style={grad(SCORE_LO, SCORE_HI)} /><span>80+</span>
        <span className="tm-sw" style={{ background: rgb(NONE) }} /> {level !== 2 ? 'no score' : 'scores exist at molecule, product and variant level'}</>}
      {colorBy === 'position' && (level === 4
        ? <><span className="tm-sw" style={{ background: rgb(GOOD) }} /> Strides SKU <span className="tm-sw" style={{ background: rgb(MID) }} /> competitor SKU</>
        : <><span className="tm-sw" style={{ background: rgb(GOOD) }} /> Strides is #1 <span className="tm-sw" style={{ background: 'rgb(52,152,219)' }} /> #2–3
          <span className="tm-sw" style={{ background: 'rgb(230,150,30)' }} /> #4 or lower <span className="tm-sw" style={{ background: rgb(NONE) }} /> Strides not present</>)}
    </div>
  )
}

/** Every strength value of a molecule exactly as stored (N/A is its own row), including ones with no sales, plus a total. */
function StrengthTable({ rows, name, d }) {
  const sorted = [...rows].sort((a, b) => a.strength.localeCompare(b.strength))
  const t = sorted.reduce((a, r) => ({ sales: a.sales + r.sales, salesPrev: a.salesPrev + r.salesPrev, units: a.units + r.units, unitsPrev: a.unitsPrev + r.unitsPrev, strides: a.strides + r.strides, skus: a.skus + r.skus }),
    { sales: 0, salesPrev: 0, units: 0, unitsPrev: 0, strides: 0, skus: 0 })
  const row = (r, total) => (
    <tr key={total ? 'total' : r.strength} className={total ? 'total' : ''}>
      <td>{total ? <b>TOTAL</b> : (r.strength || '(blank)')}</td>
      <td className="small">{total ? '' : r.forms.join(', ')}</td>
      <td className="num">{r.skus}</td>
      <td className="num">{r.sales ? money(r.sales) : <span className="muted">no sales</span>}</td>
      {d.comparable && <td className="num">{r.salesPrev ? money(r.salesPrev) : <span className="muted">no sales</span>}</td>}
      {d.comparable && <td className="num"><Delta v={g(r.sales, r.salesPrev)} /></td>}
      <td className="num">{num(r.units)}</td>
      <td className="num">{r.sales > 0 ? share((r.strides / r.sales) * 100) : '–'}</td>
    </tr>
  )
  return (
    <Card title={`Strengths · ${name}`} sub="Every strength value of this molecule as stored in the SKU master, across dosage forms, including strengths with no sales in the period" bodyClass="">
      <table className="data compact">
        <thead><tr><th>Strength</th><th>Dosage forms</th><th className="num">SKUs</th><th className="num">Sales {d.periodLabel}</th>
          {d.comparable && <th className="num">Sales {d.previousLabel}</th>}{d.comparable && <th className="num">Growth</th>}
          <th className="num">Volume (units)</th><th className="num">Strides share</th></tr></thead>
        <tbody>{sorted.map((r) => row(r, false))}{row(t, true)}</tbody>
      </table>
    </Card>
  )
}

function GroupScore({ g, title, note }) {
  return <ScoreCard title={title} score={g.score} b={g.breakdown} note={note}
                    facts={[[g.level === 'PRODUCT' ? 'Product ID' : 'Variant ID', g.id ?? 'not yet assigned'], ['Market', money(g.market)], ['Market growth', pct(g.growthPct)], ['Volume', `${num(g.units)} units`],
                      ['Strides share', share(g.sharePct)], ['Strides rank', g.stridesRank ? `#${g.stridesRank} of ${g.companies}` : `not present (${g.companies} companies)`],
                      ['Leader', g.leader ? `${g.leader} (${share(g.leaderSharePct)})` : '–']]} />
}

function HintCard({ text }) {
  return <Card title="Scores"><div className="small muted">{text}</div></Card>
}

function ScoreCard({ title, score, b, note, facts, action }) {
  const parts = b ? [['Market size', b.sizePts, 35], ['Market growth', b.growthPts, 25], ['Share headroom', b.headroomPts, 25], ['Low competition', b.competitionPts, 15]] : []
  return (
    <Card title={title} sub={note}>
      <div className="sc-head"><span className="sc-score">{score === null || score === undefined ? '–' : score.toFixed(1)}</span><span className="muted">/ 100 opportunity score</span>{action && <span className="spacer" />}{action}</div>
      {parts.map(([label, v, max]) => (
        <div key={label} className="sc-row">
          <span>{label}</span>
          <span className="sc-bar"><span style={{ width: `${(v / max) * 100}%` }} /></span>
          <span className="num">{v.toFixed(1)} / {max}</span>
        </div>
      ))}
      <table className="data compact" style={{ marginTop: 8 }}><tbody>
        {facts.map(([k, v]) => <tr key={k}><td className="muted">{k}</td><td className="num">{v}</td></tr>)}
      </tbody></table>
    </Card>
  )
}

/* ------------------------------------------------------------------ company treemap */


/**
 * Company treemap: every company sized by value, volume or share; Strides in brand green, competitors shaded dark to pale.
 * Click a company to see its molecules, a molecule to see that company's products, and a product to open it in the
 * product treemap filtered to that company.
 */
function CompanyTreemap({ d, onOpenProduct }) {
  const nav = useNavigate()
  const [sizeBy, setSizeBy] = useState('sales')
  const [cPath, setCPath] = useState([])
  const names = useMemo(() => new Map((d?.molecules || []).map((x) => [String(x.id), x.name])), [d])
  const productNames = useMemo(() => new Map((d?.products || []).map((x) => [x.key, x.name])), [d])
  const corpInfo = useMemo(() => {
    const m = new Map()
    for (const s of d?.skus || []) if (!m.has(s.corpId)) m.set(s.corpId, { id: s.corpId, name: s.corp, client: s.client })
    return m
  }, [d])
  const corp = cPath[0] !== undefined ? corpInfo.get(cPath[0]) : null
  const level = cPath.length

  const items = useMemo(() => {
    if (!d) return []
    const m = new Map()
    const keyOf = (s) => (level === 0 ? s.corpId : level === 1 ? s.variantKey.split('|')[0] : s.productKey)
    for (const s of d.skus) {
      if (level >= 1 && s.corpId !== cPath[0]) continue
      if (level === 2 && s.variantKey.split('|')[0] !== cPath[1]) continue
      const k = keyOf(s)
      const name = level === 0 ? s.corp : level === 1 ? (names.get(k) || k) : (productNames.get(k) || k)
      const c = m.get(k) || { id: k, name, client: level === 0 ? s.client : corp?.client, sales: 0, salesPrev: 0, units: 0, unitsPrev: 0, mol: new Map() }
      c.sales += s.sales; c.salesPrev += s.salesPrev; c.units += s.units; c.unitsPrev += s.unitsPrev
      const fam = s.variantKey.split('|')[0]
      c.mol.set(fam, (c.mol.get(fam) || 0) + s.sales)
      m.set(k, c)
    }
    const total = [...m.values()].reduce((a, c) => a + c.sales, 0)
    const totalUnits = [...m.values()].reduce((a, c) => a + c.units, 0)
    return [...m.values()].filter((c) => c.sales > 0 || c.units > 0).map((c) => ({
      ...c, sharePct: total > 0 ? (c.sales / total) * 100 : null, volumeSharePct: totalUnits > 0 ? (c.units / totalUnits) * 100 : null,
      growthPct: g(c.sales, c.salesPrev), volumeGrowthPct: g(c.units, c.unitsPrev), molecules: [...c.mol.values()].filter((v) => v > 0).length,
      top: [...c.mol.entries()].sort((a, b) => b[1] - a[1]).slice(0, 3).map(([k]) => names.get(k) || k),
      size: sizeBy === 'units' ? c.units : c.sales,
    }))
  }, [d, sizeBy, level, cPath, names, productNames, corp])

  const [tip, setTip] = useState(null)
  const box = useRef(null)
  const W = useWidth(box) || 1000
  const H = treemapHeight(W, 420)
  const drawn = items.filter((c) => c.size > 0)
  const tiles = squarify(drawn.map((c) => ({ ...c, value: c.size })), 0, 0, W, H)
  const ranks = sizeRanks(level === 0 ? drawn.filter((c) => !c.client) : drawn)
  const colorOf = (c) => (level === 0 && c.client ? [0, 149, 94] : mix(level > 0 && corp?.client ? GREEN_DARK : SLATE_DARK,
    level > 0 && corp?.client ? GREEN_PALE : SLATE_PALE, ranks.get(c.id) ?? 0))
  const valueOf = (c) => (sizeBy === 'units' ? `${compact(c.units)} units` : sizeBy === 'share' ? share(c.sharePct) : money(c.sales))
  const click = (t) => {
    setTip(null)
    if (level === 0) setCPath([t.id])
    else if (level === 1) setCPath([cPath[0], t.id])
    else onOpenProduct(t.id, cPath[0])
  }
  const shareWord = level === 0 ? 'Market share' : `Share of ${corp?.name || 'company'}`
  const what = drawn.length === 1 ? ['company', 'molecule', 'product'][level] : ['companies', 'molecules', 'products'][level]
  const hint = ['Click a company to see its molecules', 'Click a molecule to see this company\'s products',
    'Click a product to open it in the product treemap, filtered to this company'][level]
  const crumbs = [{ label: 'All companies', path: [] }]
  if (corp) crumbs.push({ label: corp.name, path: cPath.slice(0, 1) })
  if (level > 1) crumbs.push({ label: names.get(cPath[1]) || cPath[1], path: cPath.slice(0, 2) })
  return (
    <Card title="Company treemap" bodyClass="card-body"
          sub={`${d.periodLabel} · every company in the selected filters · Companies › Molecules › Products · tile size: ${sizeBy === 'units' ? 'sales volume' : sizeBy === 'share' ? 'value share' : 'sales value'} · Strides in brand green, competitors shaded dark (largest) to pale (smallest)`}>
      <div className="tm-controls">
        <label className="tm-field">Size
          <Seg value={sizeBy} onChange={setSizeBy} options={[{ value: 'sales', label: 'Sales value' }, { value: 'units', label: 'Sales volume' }, { value: 'share', label: 'Market share' }]} />
        </label>
        {corp && <button className="btn sm" onClick={() => nav(corp.client ? `/competitors/${corp.id}/profile` : `/competitors/${corp.id}`)}>
          {corp.client ? 'Open the Strides profile' : `Strides vs ${corp.name}`}</button>}
      </div>
      <nav className="tm-crumbs" aria-label="Company treemap level">
        {level > 0 && <button className="btn sm" onClick={() => { setTip(null); setCPath(cPath.slice(0, -1)) }}>← Back</button>}
        {crumbs.map((c, i) => (
          <span key={i}>{i > 0 && <span className="muted"> › </span>}
            {i === crumbs.length - 1 ? <b>{c.label}</b> : <a href="#" onClick={(e) => { e.preventDefault(); setTip(null); setCPath(c.path) }}>{c.label}</a>}
          </span>
        ))}
        <span className="muted small"> · showing {drawn.length} {what} · hover a box for details · {hint.charAt(0).toLowerCase() + hint.slice(1)}</span>
      </nav>
      {tiles.length === 0 ? <Empty title="No sales for this selection" /> : (
        <div className="tm-box" ref={box} onMouseLeave={() => setTip(null)}>
          <svg viewBox={`0 0 ${W} ${H}`} width={W} height={H} className="tm-svg" style={{ height: H }} role="img" aria-label="Company treemap">
            {tiles.map((t) => {
              const c = colorOf(t)
              return (
                <g key={t.id} className="tm-tile click" onClick={() => click(t)} tabIndex={0} role="button" aria-label={`${t.name}, ${valueOf(t)}`}
                   onKeyDown={(e) => { if (e.key === 'Enter') click(t) }}
                   onMouseMove={(e) => { const r = box.current.getBoundingClientRect(); setTip({ c: t, x: e.clientX - r.left, y: e.clientY - r.top, w: r.width, h: r.height }) }}>
                  <rect x={t.x + 1} y={t.y + 1} width={Math.max(0, t.w - 2)} height={Math.max(0, t.h - 2)} rx="2" fill={rgb(c)} />
                  <TileLabel t={t} name={t.name} value={valueOf(t)} color={textOn(c)} />
                </g>
              )
            })}
          </svg>
          {tip && (
            <div className="tm-tip" style={{ left: Math.max(0, Math.min(tip.x + 14, tip.w - 290)), top: tip.y + 14 }}>
              <b>{tip.c.name}</b>{level === 0 && tip.c.client && <> <span className="badge strides">Strides</span></>}
              {level > 0 && <div className="small muted">{corp?.name}</div>}
              <table><tbody>
                <tr><td>{shareWord} (value)</td><td>{share(tip.c.sharePct)}</td></tr>
                <tr><td>{shareWord} (volume)</td><td>{share(tip.c.volumeSharePct)}</td></tr>
                <tr><td>Sales value</td><td>{money(tip.c.sales)}</td></tr>
                <tr><td>Volume</td><td>{num(tip.c.units)} units</td></tr>
                <tr><td>Value growth</td><td>{d.comparable ? pct(tip.c.growthPct) : 'no earlier period'}</td></tr>
                <tr><td>Volume growth</td><td>{d.comparable ? pct(tip.c.volumeGrowthPct) : 'no earlier period'}</td></tr>
                {level === 0 && <tr><td>Molecules</td><td>{tip.c.molecules}</td></tr>}
              </tbody></table>
              {level === 0 && <div className="small muted">Largest: {tip.c.top.join(', ')}</div>}
              <div className="small tm-tip-hint">{level === 0 ? 'Click to see its molecules' : level === 1 ? 'Click to see its products' : 'Click to open in the product treemap'}</div>
            </div>
          )}
        </div>
      )}
      {items.length > drawn.length && <div className="small muted" style={{ marginTop: 6 }}>{items.length - drawn.length} with no reported {sizeBy === 'units' ? 'volume' : 'value'} not drawn.</div>}
    </Card>
  )
}
