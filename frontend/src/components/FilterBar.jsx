import { useEffect, useState } from 'react'
import { api } from '../api/market.js'
import { useUi } from '../contexts/UiContext.jsx'

let cache = null
export function useFilterOptions() {
  const [opts, setOpts] = useState(cache)
  useEffect(() => { if (!cache) api.filters().then((o) => { cache = o; setOpts(o) }).catch(() => {}) }, [])
  return opts
}
export const invalidateFilterOptions = () => { cache = null }

/** One row of filters above the charts; state is shared across analytics screens. */
export default function FilterBar({ show = ['year', 'family', 'superChannel', 'channel', 'form', 'marketType'] }) {
  const { filters, setFilters, resetFilters } = useUi()
  const o = useFilterOptions()
  if (!o) return <div className="card filterbar"><span className="muted small">Loading filters…</span></div>
  const channels = (o.channels || []).filter((c) => !filters.superChannel || String(c.superChannelId) === String(filters.superChannel))
  const famName = (id) => o.families.find((f) => String(f.id) === String(id))?.name || id
  const active = Object.entries(filters).some(([, v]) => (Array.isArray(v) ? v.length : v))
  return (
    <div className="card filterbar" role="search" aria-label="Analytics filters">
      {show.includes('year') && (
        <label className="field">MAT period
          <select value={filters.year} onChange={(e) => setFilters({ year: e.target.value })}>
            <option value="">Latest (MAT {o.years?.[o.years.length - 1]})</option>
            {[...(o.years || [])].reverse().map((y) => <option key={y} value={y}>MAT {y}</option>)}
          </select>
        </label>
      )}
      {show.includes('family') && (
        <label className="field">Product family
          <select value="" onChange={(e) => e.target.value && setFilters((f) => ({ ...f, family: [...new Set([...f.family, e.target.value])] }))}>
            <option value="">{filters.family.length ? 'Add another…' : 'All families'}</option>
            {o.families.map((f) => <option key={f.id} value={f.id}>{f.name}</option>)}
          </select>
        </label>
      )}
      {show.includes('superChannel') && (
        <label className="field">Super channel
          <select value={filters.superChannel} onChange={(e) => setFilters({ superChannel: e.target.value, channel: '' })}>
            <option value="">All</option>
            {o.superChannels.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
          </select>
        </label>
      )}
      {show.includes('channel') && (
        <label className="field">Channel
          <select value={filters.channel} onChange={(e) => setFilters({ channel: e.target.value })}>
            <option value="">All</option>
            {channels.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
          </select>
        </label>
      )}
      {show.includes('form') && (
        <label className="field">Dosage form
          <select value={filters.form} onChange={(e) => setFilters({ form: e.target.value })}>
            <option value="">All</option>
            {o.forms.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
          </select>
        </label>
      )}
      {show.includes('marketType') && (
        <label className="field">Brand / generic
          <select value={filters.marketType} onChange={(e) => setFilters({ marketType: e.target.value })}>
            <option value="">All</option>
            {o.marketTypes.map((m) => <option key={m} value={m}>{m.toLowerCase()}</option>)}
          </select>
        </label>
      )}
      <div className="spacer" />
      {active && <button className="btn sm ghost" onClick={resetFilters}>Clear filters</button>}
      {filters.family.length > 0 && (
        <div className="chips" style={{ flexBasis: '100%' }}>
          {filters.family.map((id) => (
            <span key={id} className="chip">{famName(id)}
              <button aria-label={`Remove ${famName(id)}`} onClick={() => setFilters((f) => ({ ...f, family: f.family.filter((x) => x !== id) }))}>×</button>
            </span>
          ))}
        </div>
      )}
    </div>
  )
}
