import { useEffect, useState } from 'react'
import { api } from '../api/market.js'
import { Card, PageHead, Seg } from '../components/ui.jsx'

const TONES = { observations: 'info', opportunities: 'good', risks: 'bad', ai: 'accent', market: '' }

/**
 * Fixed business insights text. The content lives in public/business-insights.json
 * (kept on this PC, not in git, because it holds client figures) and does not
 * change when new data is uploaded; a banner warns when the loaded period differs.
 */
export default function BusinessInsightsPage() {
  const [doc, setDoc] = useState(undefined)
  const [loaded, setLoaded] = useState(null)
  const [show, setShow] = useState('ALL')

  useEffect(() => {
    fetch('/business-insights.json', { cache: 'no-store' })
      .then((r) => (r.ok ? r.json() : null))
      .then(setDoc)
      .catch(() => setDoc(null))
    api.kpis({}).then((k) => setLoaded(k?.periodLabel || null)).catch(() => {})
  }, [])

  if (doc === undefined) return <PageHead title="Business insights" sub="Loading…" />
  if (!doc) {
    return (
      <>
        <PageHead title="Business insights" />
        <Card><p className="muted">No insights text is installed on this PC (frontend/public/business-insights.json).</p></Card>
      </>
    )
  }
  const sections = doc.sections.filter((s) => show === 'ALL' || s.id === show)
  const stale = loaded && doc.period && loaded !== doc.period

  return (
    <>
      <PageHead title="Business insights" sub={`Observations, opportunities, risks, AI insights and market intelligence · ${doc.period}`}>
        <button className="btn" onClick={() => window.print()}>⎙ Print / PDF</button>
      </PageHead>
      <div className={`bi-banner ${stale ? 'bi-stale' : ''}`}>
        {stale
          ? <><b>This text describes {doc.period}, but the app now holds {loaded}.</b> The figures below are from the earlier data.</>
          : <><b>Fixed text for {doc.period}.</b> {doc.note}</>}
        <div className="small muted">Source: {doc.source} · prepared {doc.prepared}</div>
      </div>
      <div className="bi-tabs">
        <Seg value={show} onChange={setShow} options={[{ value: 'ALL', label: 'All' },
          ...doc.sections.map((s) => ({ value: s.id, label: `${s.title} (${s.items.length})` }))]} />
      </div>
      {sections.map((s) => (
        <Card key={s.id} title={s.title} sub={s.subtitle} className={`bi-card bi-${TONES[s.id] || 'plain'}`}>
          <ol className="bi-list">
            {s.items.map((it, i) => (
              <li key={i}>
                <div className="bi-title">{it.title}</div>
                <div className="bi-text">{it.text}</div>
              </li>
            ))}
          </ol>
        </Card>
      ))}
    </>
  )
}
