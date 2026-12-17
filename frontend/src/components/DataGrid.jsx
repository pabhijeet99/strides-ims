import { useEffect, useMemo, useState } from 'react'
import { Empty, ErrorState, Skeleton, useDebounced } from './ui.jsx'
import { apiErrorMessage } from '../api/errors.js'

/**
 * Data grid with search, sorting, paging and row click.
 * - Client mode: pass `rows`.
 * - Server mode: pass `fetch({page,size,sort,dir,q})` returning a PagedResponse.
 */
export default function DataGrid({
  columns, rows, fetch, deps = [], pageSize = 25, searchable = true, searchPlaceholder = 'Search…',
  onRowClick, rowClass, tools, initialSort, emptyTitle = 'No matching records', emptyText, rowKey = 'id', dense,
}) {
  const [q, setQ] = useState('')
  const dq = useDebounced(q, 300)
  const [sort, setSort] = useState(initialSort || null)
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(pageSize)
  const [remote, setRemote] = useState({ loading: !!fetch, error: null, data: null })

  useEffect(() => { setPage(0) }, [dq, ...deps]) // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    if (!fetch) return
    let live = true
    setRemote((r) => ({ ...r, loading: true, error: null }))
    fetch({ page, size, sort: sort?.key, dir: sort ? (sort.desc ? 'desc' : 'asc') : undefined, q: dq || undefined })
      .then((d) => live && setRemote({ loading: false, error: null, data: d }))
      .catch((e) => live && setRemote({ loading: false, error: apiErrorMessage(e), data: null }))
    return () => { live = false }
  }, [fetch, page, size, sort, dq, ...deps]) // eslint-disable-line react-hooks/exhaustive-deps

  const local = useMemo(() => {
    if (fetch || !rows) return null
    let r = rows
    if (dq) {
      const needle = dq.toLowerCase()
      r = r.filter((row) => columns.some((c) => {
        const v = c.search ? c.search(row) : row[c.key]
        return v !== null && v !== undefined && String(v).toLowerCase().includes(needle)
      }))
    }
    if (sort) {
      const col = columns.find((c) => c.key === sort.key)
      const val = col?.sortValue || ((row) => row[sort.key])
      r = [...r].sort((a, b) => {
        const x = val(a); const y = val(b)
        if (x === y) return 0
        if (x === null || x === undefined) return 1
        if (y === null || y === undefined) return -1
        const c = typeof x === 'number' && typeof y === 'number' ? x - y : String(x).localeCompare(String(y))
        return sort.desc ? -c : c
      })
    }
    return { total: r.length, content: r.slice(page * size, page * size + size) }
  }, [rows, dq, sort, page, size, columns, fetch])

  const content = fetch ? remote.data?.content : local?.content
  const total = fetch ? remote.data?.totalElements ?? 0 : local?.total ?? 0
  const loading = fetch ? remote.loading : !rows
  const pages = Math.max(1, Math.ceil(total / size))

  const toggleSort = (c) => {
    if (c.sortable === false) return
    setSort((s) => (s?.key === c.key ? (s.desc ? { key: c.key, desc: false } : null) : { key: c.key, desc: !!c.num }))
  }

  return (
    <div>
      {(searchable || tools) && (
        <div className="grid-tools">
          {searchable && <input type="search" placeholder={searchPlaceholder} value={q} onChange={(e) => setQ(e.target.value)} aria-label="Search table" />}
          <div className="spacer" />
          {tools}
        </div>
      )}
      {remote.error && <div style={{ padding: '0 14px 12px' }}><ErrorState error={remote.error} /></div>}
      <div className="table-wrap" style={{ maxHeight: 640 }}>
        <table className="data" style={dense ? { fontSize: 12.5 } : undefined}>
          <thead>
            <tr>
              {columns.map((c) => (
                <th key={c.key} className={`${c.num ? 'num' : ''} ${c.sortable === false ? '' : 'sortable'}`} style={{ width: c.width }}
                    onClick={() => toggleSort(c)} aria-sort={sort?.key === c.key ? (sort.desc ? 'descending' : 'ascending') : 'none'}
                    title={c.title}>
                  {c.label}{sort?.key === c.key && <span aria-hidden> {sort.desc ? '↓' : '↑'}</span>}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {loading && Array.from({ length: 6 }).map((_, i) => (
              <tr key={`s${i}`}>{columns.map((c) => <td key={c.key}><Skeleton h={12} /></td>)}</tr>
            ))}
            {!loading && content?.map((row, i) => (
              <tr key={row[rowKey] ?? i} className={`${onRowClick ? 'clickable' : ''} ${rowClass?.(row) || ''}`}
                  onClick={onRowClick ? () => onRowClick(row) : undefined}>
                {columns.map((c) => (
                  <td key={c.key} className={c.num ? 'num' : c.className}>{c.render ? c.render(row) : row[c.key] ?? <span className="muted">–</span>}</td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
        {!loading && !content?.length && <Empty title={emptyTitle}>{emptyText}</Empty>}
      </div>
      <div className="grid-foot">
        <span className="tnum">{total.toLocaleString()} rows</span>
        <div className="spacer" />
        <label className="row small">Rows
          <select value={size} onChange={(e) => { setSize(Number(e.target.value)); setPage(0) }} style={{ width: 70, padding: '3px 6px' }}>
            {[10, 25, 50, 100].map((n) => <option key={n}>{n}</option>)}
          </select>
        </label>
        <button className="btn sm" disabled={page === 0} onClick={() => setPage(0)} aria-label="First page">«</button>
        <button className="btn sm" disabled={page === 0} onClick={() => setPage((p) => p - 1)} aria-label="Previous page">‹</button>
        <span className="tnum">{page + 1} / {pages}</span>
        <button className="btn sm" disabled={page + 1 >= pages} onClick={() => setPage((p) => p + 1)} aria-label="Next page">›</button>
        <button className="btn sm" disabled={page + 1 >= pages} onClick={() => setPage(pages - 1)} aria-label="Last page">»</button>
      </div>
    </div>
  )
}
