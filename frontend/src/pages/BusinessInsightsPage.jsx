import { useState } from 'react'
import { Card, PageHead, Seg } from '../components/ui.jsx'
import { BUSINESS_INSIGHTS } from '../content/businessInsights.js'

const TONES = { observations: 'info', opportunities: 'good', risks: 'bad', ai: 'accent', market: 'plain' }

/** Fixed reference list of business observations, opportunities, risks, AI insights and market intelligence. */
export default function BusinessInsightsPage() {
  const [show, setShow] = useState('ALL')
  const sections = BUSINESS_INSIGHTS.filter((s) => show === 'ALL' || s.id === show)

  return (
    <>
      <PageHead title="Business insights" sub="Observations, opportunities, risks, AI insights and market intelligence">
        <button className="btn" onClick={() => window.print()}>⎙ Print / PDF</button>
      </PageHead>
      <div className="bi-banner">
        <b>General reference list.</b> These points describe what can happen in a US generics business. They are not
        findings from the loaded data; use the other tabs to check which ones apply now.
      </div>
      <div className="bi-tabs">
        <Seg value={show} onChange={setShow} options={[{ value: 'ALL', label: 'All' },
          ...BUSINESS_INSIGHTS.map((s) => ({ value: s.id, label: `${s.title} (${s.items.length})` }))]} />
      </div>
      {sections.map((s) => (
        <Card key={s.id} title={s.title} sub={s.subtitle} className={`bi-card bi-${TONES[s.id]}`}>
          <ol className="bi-list">
            {s.items.map((it) => (
              <li key={it.title}>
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
