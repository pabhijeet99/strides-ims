import { useState } from 'react'
import { api } from '../api/market.js'
import { apiErrorMessage } from '../api/errors.js'
import { useAsync } from '../hooks/useAsync.js'
import { useUi } from '../contexts/UiContext.jsx'
import { Badge, Card, ErrorState, PageHead, Skeleton } from '../components/ui.jsx'
import { dateTime } from '../lib/format.js'

function Row({ s, onSaved }) {
  const { toast } = useUi()
  const [v, setV] = useState(s.value)
  const save = async (value) => {
    try { await api.updateSetting(s.key, value); toast('Setting saved', 'good'); onSaved() } catch (e) { toast(apiErrorMessage(e), 'bad'); setV(s.value) }
  }
  return (
    <tr>
      <td><div className="mono small">{s.key}</div><div className="secondary small">{s.description}</div></td>
      <td style={{ width: 240 }}>
        {s.valueType === 'BOOLEAN'
          ? <label className="row"><input type="checkbox" checked={v === 'true'} onChange={(e) => { const nv = String(e.target.checked); setV(nv); save(nv) }} /> {v === 'true' ? 'On' : 'Off'}</label>
          : <div className="row"><input value={v} onChange={(e) => setV(e.target.value)} type={s.valueType === 'NUMBER' ? 'number' : 'text'} />
            <button className="btn sm" disabled={v === s.value} onClick={() => save(v)}>Save</button></div>}
      </td>
      <td className="small muted">{s.updatedBy}<br />{dateTime(s.updatedAt)}</td>
    </tr>
  )
}

export default function SettingsPage() {
  const { data, loading, error, reload } = useAsync(() => api.settings(), [])
  const ai = useAsync(() => api.aiStatus(), [])
  const cats = [...new Set((data || []).map((s) => s.category))]
  return (
    <>
      <PageHead title="Settings" sub="Application configuration. Every change is recorded in the audit trail." />
      {ai.data && (
        <Card title="AI provider" sub="Credentials are read from server environment variables only and are never stored or shown here">
          <div className="row wrap">
            <Badge tone={ai.data.mode === 'LIVE' ? 'good' : 'warn'}>{ai.data.mode === 'LIVE' ? 'Live' : 'Demonstration mode'}</Badge>
            <span>Provider: <b>{ai.data.provider}</b></span><span>Model: <b>{ai.data.model}</b></span>
            <span>Credentials: <b>{ai.data.providerConfigured ? 'present' : 'missing'}</b></span>
            <span>External sharing approved: <b>{ai.data.externalSharingAuthorised ? 'yes' : 'no'}</b></span>
          </div>
          <div className="secondary small" style={{ marginTop: 8 }}>{ai.data.reason}. Live mode needs both a key (for example ANTHROPIC_API_KEY) and the setting
            <span className="mono"> ai.external.data.sharing</span> switched on after the client has approved sending aggregated data to that provider.</div>
        </Card>
      )}
      <div style={{ height: 16 }} />
      {error && <ErrorState error={error} onRetry={reload} />}
      {loading && <Skeleton h={300} />}
      {cats.map((c) => (
        <Card key={c} title={c.charAt(0) + c.slice(1).toLowerCase()} bodyClass="" className="">
          <table className="data"><tbody>{data.filter((s) => s.category === c).map((s) => <Row key={s.key} s={s} onSaved={() => { reload(); ai.reload() }} />)}</tbody></table>
          <div style={{ height: 12 }} />
        </Card>
      ))}
    </>
  )
}
