import { apiClient } from './axiosClient.js'

const data = (r) => r.data.data

/** Drops empty values so the backend sees only active filters. */
export const clean = (params = {}) => {
  const out = {}
  Object.entries(params).forEach(([k, v]) => {
    if (v === undefined || v === null || v === '' || (Array.isArray(v) && v.length === 0)) return
    out[k] = v
  })
  return out
}

const get = (url, params) => apiClient.get(url, { params: clean(params) }).then(data)

export const api = {
  // analytics
  filters: () => get('/analytics/filters'),
  dashboard: (f) => get('/analytics/dashboard', f),
  kpis: (f) => get('/analytics/kpis', f),
  monthly: (f) => get('/analytics/trend/monthly', f),
  annual: (f) => get('/analytics/trend/annual', f),
  breakdown: (dim, f) => get(`/analytics/breakdown/${dim}`, f),
  portfolio: (f) => get('/analytics/portfolio', f),
  noPresence: (f) => get('/analytics/no-presence', f),
  family: (id, f) => get(`/analytics/portfolio/${id}`, f),
  corporations: (f) => get('/analytics/corporations', f),
  corporation: (id, f) => get(`/analytics/corporations/${id}`, f),
  competition: (f) => get('/analytics/competition', f),
  competitionProducts: (f) => get('/analytics/competition/products', f),
  competitionInsights: (f) => get('/analytics/competition/business-insights', f),
  competitionVersus: (id, f) => get(`/analytics/competition/companies/${id}`, f),
  competitionMolecule: (id, f) => get(`/analytics/competition/molecules/${id}`, f),
  channels: (f) => get('/analytics/channels', f),
  calendar: (f) => get('/analytics/intelligence/calendar', f),
  anomalies: (f, limit = 50) => get('/analytics/intelligence/anomalies', { ...f, limit }),
  forecast: (f, clientOnly, horizon = 6) => get('/analytics/intelligence/forecast', { ...f, clientOnly, horizon }),
  risks: (f) => get('/analytics/intelligence/risks', f),
  dataQuality: () => get('/analytics/data-quality'),
  // records
  records: (p) => get('/records', p),
  record: (id) => get(`/records/${id}`),
  // imports
  imports: (p) => get('/imports', p),
  importBatch: (id) => get(`/imports/${id}`),
  importIssues: (id, p) => get(`/imports/${id}/issues`, p),
  uploadImport: (file, onProgress) => {
    const fd = new FormData()
    fd.append('file', file)
    return apiClient.post('/imports', fd, { onUploadProgress: (e) => onProgress?.(e.total ? e.loaded / e.total : 0) }).then(data)
  },
  submitImport: (id, justification) => apiClient.post(`/imports/${id}/submit`, { justification }).then(data),
  setIssueStatus: (id, status, note) => apiClient.patch(`/imports/issues/${id}`, { status, note }).then(data),
  // approvals
  approvals: (p) => get('/approvals', p),
  approval: (id) => get(`/approvals/${id}`),
  pendingCount: () => get('/approvals/pending-count'),
  decide: (id, approve, password, comment) => apiClient.post(`/approvals/${id}/decision`, { approve, password, comment }).then(data),
  cancelApproval: (id) => apiClient.post(`/approvals/${id}/cancel`).then(data),
  // master data
  masterCatalogue: () => get('/master-data'),
  masterList: (type, p) => get(`/master-data/${type}`, p),
  masterGet: (type, id) => get(`/master-data/${type}/${id}`),
  masterOptions: (type, q) => get(`/master-data/${type}/options`, { q, limit: 200 }),
  masterCreate: (type, values, justification) => apiClient.post(`/master-data/${type}`, { values, justification }).then(data),
  masterUpdate: (type, id, values, version, justification) =>
    apiClient.put(`/master-data/${type}/${id}`, { values, version, justification }).then(data),
  masterDelete: (type, id, justification) => apiClient.delete(`/master-data/${type}/${id}`, { data: { justification } }).then(data),
  masterBulk: (type, file, dryRun, justification) => {
    const fd = new FormData()
    fd.append('file', file)
    return apiClient.post(`/master-data/${type}/bulk`, fd, { params: clean({ dryRun, justification }) }).then(data)
  },
  // ai
  aiStatus: () => get('/ai/status'),
  ask: (question, filter) => apiClient.post('/ai/ask', { question, filter: clean(filter) }).then(data),
  aiHistory: (p) => get('/ai/history', p),
  insights: (p) => get('/ai/insights', p),
  reviewInsight: (id, accept, comment) => apiClient.post(`/ai/insights/${id}/review`, { accept, comment }).then(data),
  regenerateInsights: () => apiClient.post('/ai/insights/regenerate').then(data),
  // reports
  reports: () => get('/reports'),
  report: (id, f) => get(`/reports/${id}`, { ...f, limit: 500 }),
  // system
  notifications: (limit) => get('/notifications', limit ? { limit } : undefined),
  readNotification: (id) => apiClient.post(`/notifications/${id}/read`).then(data),
  readAllNotifications: () => apiClient.post('/notifications/read-all').then(data),
  settings: () => get('/settings'),
  updateSetting: (key, value) => apiClient.put(`/settings/${encodeURIComponent(key)}`, { value }).then(data),
  history: (p) => get('/history', p),
  entityHistory: (type, id) => get(`/history/${type}/${id}`),
  search: (q) => get('/search', { q }),
  auditLogs: (p) => get('/admin/audit-logs', p),
  // users & access
  users: (p) => get('/admin/users', p),
  roles: () => get('/admin/access/roles'),
  createUser: (u) => apiClient.post('/admin/access/users', u).then(data),
  setRole: (id, role, reason) => apiClient.patch(`/admin/access/users/${id}/role`, { role, reason }).then(data),
  setStatus: (id, active) => apiClient.patch(`/admin/users/${id}/status`, { active }).then(data),
  getScope: (id) => get(`/admin/access/users/${id}/scope`),
  setScope: (id, familyIds, reason) => apiClient.put(`/admin/access/users/${id}/scope`, { familyIds, reason }).then(data),
}

/** Downloads a binary export through the authenticated client. */
export async function download(url, params, fallbackName = 'export.xlsx') {
  const res = await apiClient.get(url, { params: clean(params), responseType: 'blob' })
  const cd = res.headers['content-disposition'] || ''
  const m = /filename="?([^";]+)"?/.exec(cd)
  const name = m ? m[1] : fallbackName
  const href = URL.createObjectURL(res.data)
  const a = document.createElement('a')
  a.href = href
  a.download = name
  document.body.appendChild(a)
  a.click()
  a.remove()
  setTimeout(() => URL.revokeObjectURL(href), 2000)
}
