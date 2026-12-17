import { useEffect, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { api } from '../api/market.js'
import { apiErrorMessage } from '../api/errors.js'
import { useAsync } from '../hooks/useAsync.js'
import { apiFilter, useUi } from '../contexts/UiContext.jsx'
import { Badge, Card, PageHead, Skeleton } from '../components/ui.jsx'
import { dateTime } from '../lib/format.js'

const STARTERS = [
  'How are we performing overall?',
  'Where are our biggest opportunities?',
  'Which families carry the most risk?',
  'Who are our main competitors?',
  'How are we performing by channel?',
  'Forecast the next six months',
  'Are there unusual monthly movements?',
  'Show data quality issues in the latest import',
]

function ModeBadge({ mode, reason }) {
  return mode === 'LIVE'
    ? <Badge tone="good" title={reason}>● Live AI</Badge>
    : <span className="badge demo-badge" title={reason}>Demonstration mode</span>
}

function Answer({ a }) {
  return (
    <div className="msg-ai">
      <div className="row"><ModeBadge mode={a.mode} reason={a.modeReason} /><Badge>{a.intent.replace('_', ' ').toLowerCase()}</Badge>
        {Object.entries(a.entities || {}).map(([k, v]) => <Badge key={k} tone="accent">{k}: {String(v)}</Badge>)}
        <div className="spacer" /><span className="muted small">{a.latencyMs} ms</span></div>
      <h4>Interpretation {a.mode === 'LIVE' ? `(${a.provider} · ${a.model})` : '(rule-based)'}</h4>
      <div style={{ whiteSpace: 'pre-wrap' }}>{a.interpretation}</div>
      {a.data?.length > 0 && (<>
        <h4>Data from the published dataset</h4>
        <table className="data" style={{ background: 'var(--surface-1)', borderRadius: 6 }}>
          <tbody>{a.data.map((f, i) => (
            <tr key={i}><td className="secondary">{f.metric}</td><td className="tnum">{f.value}</td><td className="muted small">[{f.source}]</td></tr>
          ))}</tbody>
        </table>
      </>)}
      {a.sources?.length > 0 && (<>
        <h4>Sources</h4>
        <ul style={{ margin: 0, paddingLeft: 18 }}>
          {a.sources.map((s) => <li key={s.id} className="small"><b>[{s.id}]</b> <Link to={s.route}>{s.title}</Link> <span className="muted">· {s.description}</span></li>)}
        </ul>
      </>)}
      {a.recommendations?.length > 0 && (<>
        <h4>Suggested next steps <span className="badge warn">needs human review</span></h4>
        <ul style={{ margin: 0, paddingLeft: 18 }}>{a.recommendations.map((r, i) => <li key={i}>{r}</li>)}</ul>
      </>)}
      <div className="muted small" style={{ marginTop: 10 }}>{a.disclaimer}</div>
    </div>
  )
}

export default function AssistantPage() {
  const [params] = useSearchParams()
  const { filters } = useUi()
  const status = useAsync(() => api.aiStatus(), [])
  const history = useAsync(() => api.aiHistory({ size: 15 }), [])
  const [q, setQ] = useState('')
  const [log, setLog] = useState([])
  const [busy, setBusy] = useState(false)
  const end = useRef(null)
  const asked = useRef(false)

  const ask = async (question) => {
    const text = (question ?? q).trim()
    if (!text || busy) return
    setQ('')
    setLog((l) => [...l, { role: 'user', text }])
    setBusy(true)
    try {
      const a = await api.ask(text, apiFilter(filters))
      setLog((l) => [...l, { role: 'ai', a }])
      history.reload()
    } catch (e) {
      setLog((l) => [...l, { role: 'error', text: apiErrorMessage(e) }])
    } finally {
      setBusy(false)
    }
  }
  useEffect(() => { end.current?.scrollIntoView({ behavior: 'smooth' }) }, [log, busy])
  useEffect(() => {
    const pre = params.get('q')
    if (pre && !asked.current) { asked.current = true; ask(pre) }
  }, []) // eslint-disable-line react-hooks/exhaustive-deps

  const st = status.data
  return (
    <>
      <PageHead title="AI assistant" sub="Ask about the published IQVIA data. Read-only: it cannot approve or change records.">
        {st && <ModeBadge mode={st.mode} reason={st.reason} />}
      </PageHead>
      {st && st.mode !== 'LIVE' && (
        <div className="banner warn" style={{ marginBottom: 16 }}>
          <span>⚠</span>
          <div><b>Demonstration mode.</b> {st.reason}. Answers are assembled by rules from the same data and sources a live model would receive;
            no language model is called and no data leaves the server. An administrator can enable a live provider in Settings once credentials and
            data-sharing approval are in place.</div>
        </div>
      )}
      <div className="chat">
        <Card bodyClass="">
          <div className="chat-log" aria-live="polite">
            {log.length === 0 && (
              <div className="stack">
                <div className="secondary">Try one of these questions. Filters selected on the analytics screens are applied to the answer.</div>
                <div className="suggest">{STARTERS.map((s) => <button key={s} onClick={() => ask(s)}>{s}</button>)}</div>
              </div>
            )}
            {log.map((m, i) => m.role === 'user' ? <div key={i} className="msg-user">{m.text}</div>
              : m.role === 'error' ? <div key={i} className="banner bad">{m.text}</div>
                : <div key={i}><Answer a={m.a} />
                  <div className="suggest" style={{ marginTop: 8 }}>{m.a.suggestions?.map((s) => <button key={s} onClick={() => ask(s)}>{s}</button>)}</div></div>)}
            {busy && <div className="msg-ai"><Skeleton h={12} w="40%" /><Skeleton h={12} style={{ marginTop: 8 }} /><Skeleton h={12} w="80%" style={{ marginTop: 8 }} /></div>}
            <div ref={end} />
          </div>
          <form className="chat-input" onSubmit={(e) => { e.preventDefault(); ask() }}>
            <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Ask about sales, share, competitors, channels, risks…" maxLength={2000} aria-label="Question" />
            <button className="btn primary" disabled={busy || !q.trim()}>Ask</button>
          </form>
        </Card>
        <Card title="Your recent questions">
          {history.data?.content?.length ? (
            <div className="stack tight">
              {history.data.content.map((h) => (
                <button key={h.id} className="btn ghost" style={{ justifyContent: 'flex-start', whiteSpace: 'normal', textAlign: 'left' }} onClick={() => ask(h.question)}>
                  <span><span>{h.question}</span><br /><span className="muted small">{dateTime(h.createdAt)} · {h.mode}</span></span>
                </button>
              ))}
            </div>
          ) : <div className="muted small">No questions yet.</div>}
        </Card>
      </div>
    </>
  )
}
