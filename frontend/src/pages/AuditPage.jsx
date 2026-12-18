import { useState } from 'react'
import { api, download } from '../api/market.js'
import { useAuth } from '../contexts/AuthContext.jsx'
import { perms } from '../lib/roles.js'
import { dateTime } from '../lib/format.js'
import DataGrid from '../components/DataGrid.jsx'
import { Card, PageHead, Status, Tabs } from '../components/ui.jsx'

const ENTITY_TYPES = ['IMPORT_BATCH', 'APPROVAL_REQUEST', 'USER', 'SETTING', 'INSIGHT', 'REPORT', 'product-families', 'molecules', 'corporations', 'manufacturers', 'channels', 'skus']

export default function AuditPage() {
  const { user } = useAuth()
  const admin = perms(user).admin
  const [tab, setTab] = useState('history')
  const [entity, setEntity] = useState('')
  const [days, setDays] = useState(7)
  const to = new Date()
  const from = new Date(to.getTime() - days * 86400000)
  const iso = (d) => d.toISOString().slice(0, 19)
  return (
    <>
      <PageHead title="Audit trail" sub="Who changed what, when and why (record history), plus every API call (access log). Entries cannot be edited.">
        <button className="btn" onClick={() => download('/reports/audit-history/export')}>⤓ Export</button>
      </PageHead>
      <Card bodyClass="">
        <div style={{ padding: '6px 16px 0' }}>
          <Tabs value={tab} onChange={setTab} tabs={[{ id: 'history', label: 'Record history' }, ...(admin ? [{ id: 'access', label: 'API access log' }] : [])]} />
        </div>
        {tab === 'history' ? (
          <DataGrid fetch={(q) => api.history({ ...q, entityType: entity })} deps={[entity]} fill searchPlaceholder="Search user, action or reason…"
                    tools={<select value={entity} onChange={(e) => setEntity(e.target.value)} style={{ width: 190 }} aria-label="Entity type">
                      <option value="">All entity types</option>{ENTITY_TYPES.map((t) => <option key={t}>{t}</option>)}</select>}
                    columns={[
                      { key: 'changedAt', label: 'When', sortable: false, render: (r) => <span className="small">{dateTime(r.changedAt)}</span> },
                      { key: 'changedBy', label: 'Who', sortable: false },
                      { key: 'entityType', label: 'Entity', sortable: false, render: (r) => <span className="mono small">{r.entityType} #{r.entityId}</span> },
                      { key: 'action', label: 'Action', sortable: false, render: (r) => <b>{r.action}</b> },
                      { key: 'reason', label: 'Reason', sortable: false, render: (r) => <span className="small">{r.reason}</span> },
                      { key: 'after', label: 'Change', sortable: false, render: (r) => <span className="mono small" title={JSON.stringify({ before: r.before, after: r.after })}>
                        {r.after ? JSON.stringify(r.after).slice(0, 80) : ''}</span> },
                    ]} />
        ) : (
          <DataGrid fetch={(q) => api.auditLogs({ page: q.page, size: q.size, from: iso(from), to: iso(to) })} deps={[days]} fill searchable={false}
                    tools={<select value={days} onChange={(e) => setDays(Number(e.target.value))} style={{ width: 150 }} aria-label="Period">
                      <option value={1}>Last 24 hours</option><option value={7}>Last 7 days</option><option value={30}>Last 30 days</option></select>}
                    columns={[
                      { key: 'timestamp', label: 'When', sortable: false, render: (r) => <span className="small">{dateTime(r.timestamp)}</span> },
                      { key: 'email', label: 'User', sortable: false },
                      { key: 'action', label: 'Action', sortable: false, render: (r) => <span className="mono small">{r.action}</span> },
                      { key: 'requestUri', label: 'Request', sortable: false, render: (r) => <span className="mono small">{r.httpMethod} {r.requestUri}</span> },
                      { key: 'statusCode', label: 'Status', num: true, sortable: false, render: (r) => <Status value={r.statusCode < 400 ? 'OK' : 'ERROR'} /> },
                      { key: 'durationMs', label: 'ms', num: true, sortable: false },
                      { key: 'ipAddress', label: 'IP', sortable: false },
                    ]} />
        )}
      </Card>
    </>
  )
}
