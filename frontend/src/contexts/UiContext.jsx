import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react'

const UiContext = createContext(null)
const THEME_KEY = 'smi_theme'
const FILTER_KEY = 'smi_filters'
const FILTER_OPEN_KEY = 'smi_filters_open'

export const EMPTY_FILTERS = { year: '', family: [], superChannel: '', channel: '', form: '', marketType: '' }

export function UiProvider({ children }) {
  const [theme, setTheme] = useState(() => localStorage.getItem(THEME_KEY)
    || (window.matchMedia?.('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'))
  const [toasts, setToasts] = useState([])
  // Filter panel is hidden by default. The choice is kept for this browser session only, so it is the same on
  // every screen while you work and starts hidden again next time. Toggling never refetches: filter values live
  // in `filters`, which is independent of whether the panel is shown.
  const [filtersOpen, setFiltersOpen] = useState(() => sessionStorage.getItem(FILTER_OPEN_KEY) === 'true')
  useEffect(() => { sessionStorage.setItem(FILTER_OPEN_KEY, String(filtersOpen)) }, [filtersOpen])
  useEffect(() => { localStorage.removeItem(FILTER_OPEN_KEY) }, [])
  const [filters, setFiltersState] = useState(() => {
    try { return { ...EMPTY_FILTERS, ...JSON.parse(sessionStorage.getItem(FILTER_KEY) || '{}') } } catch { return EMPTY_FILTERS }
  })

  useEffect(() => {
    document.documentElement.dataset.theme = theme
    localStorage.setItem(THEME_KEY, theme)
  }, [theme])

  const setFilters = useCallback((patch) => {
    setFiltersState((f) => {
      const next = typeof patch === 'function' ? patch(f) : { ...f, ...patch }
      sessionStorage.setItem(FILTER_KEY, JSON.stringify(next))
      return next
    })
  }, [])

  const toast = useCallback((message, tone = 'info') => {
    const id = Math.random().toString(36).slice(2)
    setToasts((t) => [...t, { id, message, tone }])
    setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), tone === 'bad' ? 7000 : 4000)
  }, [])

  const value = useMemo(() => ({
    theme, toggleTheme: () => setTheme((t) => (t === 'dark' ? 'light' : 'dark')),
    filters, setFilters, resetFilters: () => setFilters(EMPTY_FILTERS), toast,
    filtersOpen, toggleFilters: () => setFiltersOpen((o) => !o),
  }), [theme, filters, setFilters, toast, filtersOpen])

  return (
    <UiContext.Provider value={value}>
      {children}
      <div className="toasts" role="status" aria-live="polite">
        {toasts.map((t) => <div key={t.id} className={`toast ${t.tone}`}>{t.message}</div>)}
      </div>
    </UiContext.Provider>
  )
}

export const useUi = () => useContext(UiContext)

/** Filters in the shape the analytics API expects. */
export function apiFilter(f) {
  return {
    year: f.year || undefined,
    family: f.family?.length ? f.family : undefined,
    superChannel: f.superChannel || undefined,
    channel: f.channel || undefined,
    form: f.form || undefined,
    marketType: f.marketType || undefined,
  }
}
