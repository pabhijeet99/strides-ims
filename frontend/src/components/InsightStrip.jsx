import { Link } from 'react-router-dom'
import { api } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { Badge, Card, Status } from './ui.jsx'

/** Top insights awaiting or after human review, clearly labelled as generated suggestions. */
export default function InsightStrip() {
  const { data } = useAsync(() => api.insights({ size: 4 }), [])
  if (!data?.content?.length) return null
  return (
    <Card title="AI insights" sub="Generated suggestions; each needs review by an analyst before it is acted on"
          actions={<Link to="/insights" className="btn sm">Review all</Link>}>
      <div className="grid g2">
        {data.content.map((i) => (
          <div key={i.id} className="row" style={{ alignItems: 'flex-start', gap: 10 }}>
            <Status value={i.severity} />
            <div className="spacer">
              <div style={{ fontWeight: 600 }}>{i.title}</div>
              <div className="secondary small">{i.detail}</div>
              <div className="row small" style={{ marginTop: 4 }}><Badge>{i.category.toLowerCase()}</Badge><Status value={i.status} />
                <span className="muted">{i.generatedBy === 'RULES' ? 'Rule-based' : i.generatedBy}</span></div>
            </div>
          </div>
        ))}
      </div>
    </Card>
  )
}
