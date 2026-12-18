import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { apiFilter, useUi } from '../contexts/UiContext.jsx'
import FilterBar from '../components/FilterBar.jsx'
import DataGrid from '../components/DataGrid.jsx'
import { Card, PageHead, Seg, Status, Tabs } from '../components/ui.jsx'
import { C, ChartCard, ForecastChart, Legend } from '../components/charts.jsx'
import { money, monthLabel, pct } from '../lib/format.js'

export default function IntelligencePage() {
  const { filters } = useUi()
  const f = apiFilter(filters)
  const key = JSON.stringify(f)
  const nav = useNavigate()
  const [tab, setTab] = useState('risks')
  const [series, setSeries] = useState('client')
  const risks = useAsync(() => api.risks(f), [key])
  const anomalies = useAsync(() => api.anomalies(f, 100), [key])
  const fc = useAsync(() => api.forecast(f, series === 'client', 6), [key, series])
  const cal = useAsync(() => api.calendar(f), [key])
  return (
    <>
      <PageHead title="Market intelligence" sub="Statistical signals computed from the published data. They are prompts for review, not conclusions." />
      <FilterBar />
      {cal.data?.detected && (
        <div className="banner info" style={{ marginBottom: 8 }}><span>ⓘ</span><div>{cal.data.description}</div></div>
      )}
      <ChartCard title="Sales forecast (next 6 months)" loading={fc.loading} empty={!fc.data?.points?.length}
                 sub={fc.data ? `${fc.data.method} · R² ${fc.data.rSquared.toFixed(2)} · shaded = 95% range${fc.data.note ? ` · ${fc.data.note}` : ''}` : ''}
                 actions={<><Legend items={[{ label: 'Actual', color: C.client }, { label: 'Forecast', color: C.client, dashed: true }]} />
                   <Seg value={series} onChange={setSeries} options={[{ value: 'client', label: 'Strides' }, { value: 'market', label: 'Market' }]} /></>}
                 table={fc.data && { columns: [{ key: 'period', label: 'Month', fmt: monthLabel }, { key: 'actual', label: 'Actual', num: true, fmt: money }, { key: 'forecast', label: 'Forecast', num: true, fmt: money }, { key: 'lower', label: 'Low', num: true, fmt: money }, { key: 'upper', label: 'High', num: true, fmt: money }], rows: fc.data.points }}>
        {fc.data && <ForecastChart forecast={fc.data} />}
      </ChartCard>
      <div style={{ height: 8 }} />
      <Card bodyClass="">
        <div style={{ padding: '6px 16px 0' }}>
          <Tabs value={tab} onChange={setTab} tabs={[
            { id: 'risks', label: 'Risk signals', count: risks.data?.length },
            { id: 'anomalies', label: 'Monthly anomalies', count: anomalies.data?.length },
          ]} />
        </div>
        {tab === 'risks' ? (
          <DataGrid fill rows={risks.data} rowKey="title" onRowClick={(r) => r.familyId && nav(`/portfolio/${r.familyId}`)}
                    columns={[
                      { key: 'severity', label: 'Severity', render: (r) => <Status value={r.severity} />, sortValue: (r) => ({ HIGH: 0, MEDIUM: 1, LOW: 2 }[r.severity]) },
                      { key: 'type', label: 'Signal', render: (r) => r.type.replace(/_/g, ' ').toLowerCase() },
                      { key: 'family', label: 'Family' },
                      { key: 'title', label: 'Finding' },
                      { key: 'detail', label: 'Detail', render: (r) => <span className="secondary small">{r.detail}</span> },
                    ]} />
        ) : (
          <DataGrid fill rows={anomalies.data?.map((a, i) => ({ ...a, id: i }))} onRowClick={(r) => r.familyId && nav(`/portfolio/${r.familyId}`)}
                    initialSort={{ key: 'zScore', desc: true }}
                    columns={[
                      { key: 'severity', label: 'Severity', render: (r) => <Status value={r.severity} /> },
                      { key: 'family', label: 'Family' },
                      { key: 'series', label: 'Series' },
                      { key: 'month', label: 'Month', render: (r) => monthLabel(r.month) },
                      { key: 'direction', label: 'Type', render: (r) => (r.direction === 'SPIKE' ? '▲ spike' : '▼ dip') },
                      { key: 'value', label: 'Actual', num: true, render: (r) => money(r.value) },
                      { key: 'expected', label: 'Expected', num: true, render: (r) => money(r.expected) },
                      { key: 'zScore', label: 'z-score', num: true, render: (r) => r.zScore.toFixed(1) },
                      { key: 'momPct', label: 'MoM', num: true, render: (r) => pct(r.momPct) },
                    ]} />
        )}
      </Card>
    </>
  )
}
