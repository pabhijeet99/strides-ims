import { useEffect, useState } from 'react'
import { createPortal } from 'react-dom'
import { api } from '../api/market.js'
import { useUi } from '../contexts/UiContext.jsx'
import { useToolbarSlot } from './ui.jsx'

let cache = null
export function useFilterOptions() {
  const [opts, setOpts] = useState(cache)
  useEffect(() => { if (!cache) api.filters().then((o) => { cache = o; setOpts(o) }).catch(() => {}) }, [])
  return opts
}
export const invalidateFilterOptions = () => { cache = null }

/**
 * Shared filter control for every analytics screen.
 * - A compact "Show filters / Hide filters" button (with the active-filter count and a Clear button) sits in the
 *   page header toolbar on every screen.
 * - The filter panel is hidden by default and is not rendered at all while hidden, so it takes no space.
 * - Filter values live in UiContext, so showing or hiding the panel never resets them or reloads data.
 */
export default function FilterBar({ show = ['year', 'family', 'superChannel', 'channel', 'form', 'marketType'] }) {
  const { filters, setFilters, resetFilters, filtersOpen, toggleFilters } = useUi()
  const slot = useToolbarSlot()
  const o = useFilterOptions()
  const famName = (id) => o?.families.find((f) => String(f.id) === String(id))?.name || id
  const nameOf = (list, id) => (list || []).find((x) => String(x.id) === String(id))?.name || id
  const summary = o ? [
    show.includes('year') && filters.year && `MAT ${filters.year}`,
    show.includes('family') && filters.family.length > 0 && (filters.family.length === 1 ? famName(filters.family[0]) : `${filters.family.length} families`),
    show.includes('superChannel') && filters.superChannel && nameOf(o.superChannels, filters.superChannel),
    show.includes('channel') && filters.channel && nameOf(o.channels, filters.channel),
    show.includes('form') && filters.form && nameOf(o.forms, filters.form),
    show.includes('marketType') && filters.marketType && filters.marketType.toLowerCase(),
  ].filter(Boolean) : []
  const activeCount = summary.length
  const active = Object.values(filters).some((v) => (Array.isArray(v) ? v.length : v))

  const toolbar = (
    <div className="fb-tools" role="group" aria-label="Filters">
      <button type="button" className={`btn sm fb-toggle ${filtersOpen ? 'on' : ''}`} onClick={toggleFilters}
        aria-expanded={filtersOpen} aria-controls="filter-panel"
        title={summary.length ? `Active: ${summary.join(' · ')}` : 'No filters applied'}>
        <span aria-hidden className="chev">{filtersOpen ? "▾" : "▸"}</span> {filtersOpen ? 'Hide filters' : 'Show filters'}
        {activeCount > 0 && <span className="fb-count" aria-label={`${activeCount} active`}>{activeCount}</span>}
      </button>
      {active && <button type="button" className="btn sm ghost fb-clear" onClick={resetFilters} title="Clear all filters">✕ Clear</button>}
    </div>
  )
  const placed = slot ? createPortal(toolbar, slot) : toolbar
  if (!filtersOpen) return placed
  if (!o) return <>{placed}<div className="card filterbar" id="filter-panel"><span className="muted small">Loading filters…</span></div></>
  const channels = (o.channels || []).filter((c) => !filters.superChannel || String(c.superChannelId) === String(filters.superChannel))
  return (
    <>{placed}
    <div className="card filterbar" role="search" aria-label="Analytics filters" id="filter-panel">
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
    </>
  )
}
