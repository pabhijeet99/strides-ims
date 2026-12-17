import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react'

const UiContext = createContext(null)
const THEME_KEY = 'smi_theme'
const FILTER_KEY = 'smi_filters'

export const EMPTY_FILTERS = { year: '', family: [], superChannel: '', channel: '', form: '', marketType: '' }

export function UiProvider({ children }) {
  const [theme, setTheme] = useState(() => localStorage.getItem(THEME_KEY)
    || (window.matchMedia?.('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'))
  const [toasts, setToasts] = useState([])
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
  }), [theme, filters, setFilters, toast])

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
