import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { ErrorState, Seg, SkeletonCards } from './ui.jsx'

/**
 * Business Insights sub-tab of the Competitor tab. Card titles, descriptions, rules, implications and actions are
 * predefined; the backend fills in supporting figures and decides whether each rule fires, using simple
 * calculations on the published dataset. No AI service is called.
 */
const CATEGORIES = {
  OBSERVATION: { label: 'Business observations', tone: 'obs' },
  OPPORTUNITY: { label: 'Business opportunities', tone: 'opp' },
  RISK: { label: 'Business risks', tone: 'risk' },
}

const STATUS = {
  OBSERVED: ['Observed', 'Figures calculated from the loaded data'],
  TRIGGERED: ['Rule triggered', 'The business rule fires on the loaded data'],
  NOT_TRIGGERED: ['Not triggered', 'The business rule does not fire on the loaded data'],
  MONITORING: ['Monitoring area', 'The loaded data cannot support this insight; shown as an area to monitor, not a conclusion'],
}

/** Planned market intelligence capabilities: shown as future scope only, nothing is connected. */
const FUTURE = [
  ['Patent expiries', 'Loss of exclusivity dates that open new generic markets.'],
  ['Drug shortages', 'FDA and ASHP shortage lists where reliable supply wins business.'],
  ['Regulatory approvals', 'New ANDA approvals that signal future competitors.'],
  ['Competitor launches', 'New product launches by competitors in Strides molecules.'],
  ['Channel analysis', 'Competitive position by channel (retail, mail, hospital, long-term care).'],
  ['Customer dependency', 'Concentration of sales in key wholesalers and buying groups.'],
  ['Pricing policies', 'Policy and reimbursement changes that affect generic prices.'],
]

export default function CompetitorBusinessInsights({ filter }) {
  const nav = useNavigate()
  const [cat, setCat] = useState('ALL')
  const { data, error, reload, loading } = useAsync(() => api.competitionInsights(filter), [JSON.stringify(filter)])
  const cards = (data?.cards || []).filter((c) => cat === 'ALL' || c.category === cat)
  const n = (k) => data?.cards?.filter((c) => c.category === k).length ?? 0
  const fired = (k) => data?.cards?.filter((c) => c.category === k && (c.status === 'TRIGGERED' || c.status === 'OBSERVED')).length ?? 0

  return (
    <div className="cbi">
      <div className="cbi-bar">
        <Seg value={cat} onChange={setCat} options={[
          { value: 'ALL', label: `All insights (${data?.cards?.length ?? 0})` },
          { value: 'OBSERVATION', label: `Business observations (${n('OBSERVATION')})` },
          { value: 'OPPORTUNITY', label: `Opportunities (${n('OPPORTUNITY')})` },
          { value: 'RISK', label: `Risks (${n('RISK')})` },
        ]} />
        <span className="small muted">
          {data ? `${data.periodLabel}${data.comparable ? ` vs ${data.previousLabel}` : ''} · by ${data.basis} · predefined business rules, no AI` : ''}
        </span>
      </div>
      {error && <ErrorState error={error} onRetry={reload} />}
      {loading && !data ? <SkeletonCards n={6} /> : data && (
        <>
          <div className="cbi-summary">
            {Object.entries(CATEGORIES).map(([k, c]) => (
              <button key={k} className={`cbi-sum cbi-${c.tone} ${cat === k ? 'on' : ''}`} onClick={() => setCat(cat === k ? 'ALL' : k)}>
                <span className="cbi-sum-n">{k === 'OBSERVATION' ? n(k) : fired(k)}</span>
                <span>{k === 'OBSERVATION' ? c.label : `${k === 'RISK' ? 'Risks' : 'Opportunities'} flagged, of ${n(k)}`}</span>
              </button>
            ))}
          </div>
          {Object.entries(CATEGORIES).filter(([k]) => cat === 'ALL' || cat === k).map(([k, c]) => (
            <section key={k}>
              <h3 className={`cbi-h cbi-${c.tone}`}>{c.label}</h3>
              <div className="cbi-grid">
                {cards.filter((x) => x.category === k).map((x) => <InsightCard key={x.id} c={x} tone={c.tone} onOpen={(id) => nav(`/competitors/molecule/${id}`)} />)}
              </div>
            </section>
          ))}
        </>
      )}
      <section>
        <h3 className="cbi-h cbi-future">Future scope: market intelligence</h3>
        <p className="small muted" style={{ margin: '0 0 8px' }}>Planned capabilities. Not connected in this version; no external data is fetched.</p>
        <div className="cbi-grid cbi-grid-sm">
          {FUTURE.map(([t, d]) => (
            <div key={t} className="cbi-card cbi-planned"><div className="cbi-top"><b>{t}</b><span className="cbi-status">Planned</span></div><div className="small muted">{d}</div></div>
          ))}
        </div>
      </section>
    </div>
  )
}

function InsightCard({ c, tone, onOpen }) {
  const [label, hint] = STATUS[c.status] || [c.status, '']
  const muted = c.status === 'NOT_TRIGGERED' || c.status === 'MONITORING'
  return (
    <div className={`cbi-card cbi-${tone} ${muted ? 'cbi-muted' : ''}`}>
      <div className="cbi-top">
        <b className="cbi-title">{c.title}</b>
        <span className={`cbi-status s-${c.status.toLowerCase()}`} title={hint}>{label}</span>
      </div>
      <div className="cbi-desc">{c.description}</div>
      <div className="cbi-metric">
        {c.metric ? <span className="cbi-value">{c.metric}</span> : <span className="muted small">General monitoring area</span>}
        {c.metricNote && <div className="small muted">{c.metricNote}</div>}
      </div>
      {c.items?.length > 0 && (
        <ul className="cbi-items">
          {c.items.map((i, idx) => (
            <li key={idx}>
              {i.familyId ? <a href={`/competitors/molecule/${i.familyId}`} onClick={(e) => { e.preventDefault(); onOpen(i.familyId) }}>{i.name}</a> : <b>{i.name}</b>}
              <span className="muted"> · {i.detail}</span>
            </li>
          ))}
        </ul>
      )}
      <div className="cbi-kv"><span>Implication</span>{c.implication}</div>
      <div className="cbi-kv"><span>Action</span>{c.action}</div>
      <div className="cbi-rule small muted" title="Predefined business rule">Rule: {c.rule}</div>
    </div>
  )
}
