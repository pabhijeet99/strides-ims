const nf0 = new Intl.NumberFormat('en-US', { maximumFractionDigits: 0 })
const nf1 = new Intl.NumberFormat('en-US', { maximumFractionDigits: 1 })
const nfS = new Intl.NumberFormat('en-US', { minimumFractionDigits: 1, maximumFractionDigits: 2 })
const nfP = new Intl.NumberFormat('en-US', { minimumFractionDigits: 1, maximumFractionDigits: 1 })

export function money(v, digits) {
  if (v === null || v === undefined || Number.isNaN(v)) return '–'
  const a = Math.abs(v)
  if (a >= 1e9) return `$${(v / 1e9).toFixed(digits ?? 2)}B`
  if (a >= 1e6) return `$${(v / 1e6).toFixed(digits ?? 1)}M`
  if (a >= 1e3) return `$${(v / 1e3).toFixed(digits ?? 0)}K`
  return `$${nf0.format(v)}`
}

export function compact(v) {
  if (v === null || v === undefined) return '–'
  const a = Math.abs(v)
  if (a >= 1e9) return `${(v / 1e9).toFixed(1)}B`
  if (a >= 1e6) return `${(v / 1e6).toFixed(1)}M`
  if (a >= 1e3) return `${(v / 1e3).toFixed(0)}K`
  return nf0.format(v)
}

export const num = (v) => (v === null || v === undefined ? '–' : nf0.format(v))
export const pct = (v) => (v === null || v === undefined ? "–" : `${v > 0 ? "+" : ""}${nfP.format(v)}%`)
export const share = (v) => (v === null || v === undefined ? "–" : `${nfS.format(v)}%`)
export const pp = (v) => (v === null || v === undefined ? "–" : `${v > 0 ? "+" : ""}${nfS.format(v)} pp`)
export const trendClass = (v) => (v === null || v === undefined || Math.abs(v) < 0.05 ? 'flat' : v > 0 ? 'up' : 'down')
export const arrow = (v) => (v === null || v === undefined || Math.abs(v) < 0.05 ? '→' : v > 0 ? '▲' : '▼')

export function dateTime(v) {
  if (!v) return '–'
  const d = new Date(v)
  if (Number.isNaN(d.getTime())) return String(v)
  return d.toLocaleString(undefined, { year: 'numeric', month: 'short', day: '2-digit', hour: '2-digit', minute: '2-digit' })
}

export function monthLabel(p) {
  if (!p) return ''
  const [y, m] = String(p).split('-')
  if (!m) return p
  return new Date(Number(y), Number(m) - 1, 1).toLocaleString('en-US', { month: 'short', year: '2-digit' })
}

export const titleCase = (s) => (s ? String(s).toLowerCase().replace(/(^|[\s_-])\w/g, (c) => c.toUpperCase()).replace(/_/g, ' ') : '')

export const ROLE_LABELS = {
  ROLE_USER: 'Viewer',
  ROLE_EXECUTIVE: 'Executive',
  ROLE_ANALYST: 'Market analyst',
  ROLE_DATA_STEWARD: 'Data steward',
  ROLE_APPROVER: 'Approver (QA)',
  ROLE_ADMIN: 'Administrator',
}
