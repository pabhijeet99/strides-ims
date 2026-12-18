import { Link } from 'react-router-dom'
import { api, download } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { Card, ErrorState, Kpi, PageHead, SkeletonCards, Status } from '../components/ui.jsx'
import { RankBars } from '../components/charts.jsx'
import { num } from '../lib/format.js'

const RULE_HELP = {
  NDC_PACK_MISMATCH: 'Pack text inside the NDC column differs from the Pack column (IQVIA naming); loaded, Pack column is used.',
  MAPPING_DERIVED: 'Mapping column (formula) was blank; recomputed as Combined Molecule & Form.',
  NDC_RELABELER: 'IQVIA proprietary code with a letter prefix (R = relabeler, P = pseudo-NDC) rather than an FDA NDC.',
  MANUFACTURER_CORP: 'A manufacturer appears under more than one corporation; each row keeps its source corporation.',
  MAT_MONTHLY_RECON: 'The 12 monthly values do not add up to the latest MAT value for this row.',
  MISSING_STRENGTH: 'Strength is blank (for example kits).',
}

export default function DataQualityPage() {
  const { data, loading, error, reload } = useAsync(() => api.dataQuality(), [])
  const b = data?.batch
  return (
    <>
      <PageHead title="Data quality" sub="Validation results of the published dataset. Rules are documented in EXCEL_MAPPING.md.">
        <button className="btn" onClick={() => download('/reports/data-quality/export')}>⤓ Issue list</button>
        {b && <Link className="btn" to={`/imports/${b.id}`}>Open batch {b.id}</Link>}
      </PageHead>
      {error && <ErrorState error={error} onRetry={reload} />}
      {loading || !b ? <SkeletonCards n={5} /> : (
        <div className="kpis">
          <Kpi icon="✓" label="DQ score" value={b.dqScore} />
          <Kpi icon="▤" label="Rows loaded" value={`${num(b.loadedRows)} / ${num(b.totalRows)}`} />
          <Kpi icon="✕" label="Rejected rows" value={num(b.errorRows)} />
          <Kpi icon="!" label="Rows with warnings" value={num(b.warningRows)} />
          <Kpi icon="⇄" label="Reconciliation" value={<Status value={b.reconciliation} />} />
          <Kpi icon="≡" label="NDC+channel repeats" value={num(data.duplicates.ndcChannelRepeats)} hint="Same NDC and channel with different packs (expected)" />
        </div>
      )}
      {data && (
        <div className="grid g-2-1" style={{ marginTop: 10 }}>
          <Card title="Issues by rule" bodyClass="">
            <div className="table-wrap">
              <table className="data">
                <thead><tr><th>Severity</th><th>Rule</th><th className="num">Rows</th><th className="num">Open</th><th>Meaning</th></tr></thead>
                <tbody>{data.issuesByRule.map((r) => (
                  <tr key={r.ruleCode}><td><Status value={r.severity} /></td><td className="mono">{r.ruleCode}</td><td className="num">{num(r.count)}</td>
                    <td className="num">{num(r.open)}</td><td className="small secondary">{RULE_HELP[r.ruleCode] || r.example}</td></tr>
                ))}</tbody>
              </table>
            </div>
          </Card>
          <div className="stack">
            <Card title="Completeness">
              <RankBars fmt={num} data={Object.entries(data.completeness).filter(([k]) => k !== 'records').map(([name, value]) => ({ name: name.replace(/([A-Z])/g, ' $1').toLowerCase(), value }))} />
            </Card>
            {data.calendar?.detected && <div className="banner info"><span>ⓘ</span><div>{data.calendar.description}</div></div>}
          </div>
        </div>
      )}
    </>
  )
}
