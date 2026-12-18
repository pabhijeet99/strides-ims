import { api } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { apiFilter, useUi } from '../contexts/UiContext.jsx'
import FilterBar from '../components/FilterBar.jsx'
import DataGrid from '../components/DataGrid.jsx'
import { Card, Delta, ErrorState, PageHead } from '../components/ui.jsx'
import { ChartCard, Legend, RankBars, SERIES, TrendChart } from '../components/charts.jsx'
import { money, monthLabel, share } from '../lib/format.js'

export default function ChannelsPage() {
  const { filters, setFilters } = useUi()
  const f = apiFilter(filters)
  const { data, loading, error, reload } = useAsync(() => api.channels(f), [JSON.stringify(f)])
  const supers = data?.superChannels?.map((s) => s.name) || []
  const series = supers.map((s, i) => ({ key: s, name: s, color: SERIES[i + 2] }))
  return (
    <>
      <PageHead title="Channel performance" sub="IQVIA outlet channels and super channels" />
      <FilterBar show={['year', 'family', 'form', 'marketType']} />
      {error && <ErrorState error={error} onRetry={reload} />}
      <div className="grid g2">
        <Card title="Market sales by super channel" sub="Click to filter other screens">
          {data && <RankBars data={data.superChannels} onClick={(d) => setFilters({ superChannel: String(d.id), channel: '' })} />}
        </Card>
        <Card title="Strides share by super channel" sub="% of channel sales">
          {data && <RankBars fmt={share} color="var(--series-1)" data={data.superChannels.map((s) => ({ ...s, value: s.clientSharePct }))} />}
        </Card>
      </div>
      <div style={{ marginTop: 10 }}>
        <ChartCard title="Market sales by super channel and MAT year" loading={loading} empty={!data?.annualBySuperChannel?.length}
                   actions={<Legend items={series.map((s) => ({ label: s.name, color: s.color }))} />}
                   table={data && { columns: [{ key: 'period', label: 'Period' }, ...supers.map((s) => ({ key: s, label: s, num: true, fmt: money }))], rows: data.annualBySuperChannel }}>
          {data && <TrendChart kind="bar" data={data.annualBySuperChannel} series={series} />}
        </ChartCard>
      </div>
      <div style={{ marginTop: 10 }}>
        <ChartCard title="Monthly market sales by super channel" loading={loading} empty={!data?.monthlyBySuperChannel?.length}
                   actions={<Legend items={series.map((s) => ({ label: s.name, color: s.color }))} />}
                   table={data && { columns: [{ key: 'period', label: 'Month', fmt: monthLabel }, ...supers.map((s) => ({ key: s, label: s, num: true, fmt: money }))], rows: data.monthlyBySuperChannel }}>
          {data && <TrendChart data={data.monthlyBySuperChannel} xFmt={monthLabel} series={series} />}
        </ChartCard>
      </div>
      <Card title="All channels" bodyClass="" className="" >
        <div style={{ marginTop: 10 }} />
        <DataGrid fill rows={data?.channels} initialSort={{ key: 'value', desc: true }} searchable={false}
                  onRowClick={(r) => setFilters({ channel: String(r.id) })}
                  columns={[
                    { key: 'name', label: 'Channel' },
                    { key: 'value', label: 'Market sales', num: true, render: (r) => money(r.value) },
                    { key: 'growthPct', label: 'Growth', num: true, render: (r) => <Delta v={r.growthPct} /> },
                    { key: 'sharePct', label: '% of market', num: true, render: (r) => share(r.sharePct) },
                    { key: 'clientValue', label: 'Strides sales', num: true, render: (r) => money(r.clientValue) },
                    { key: 'clientSharePct', label: 'Strides share', num: true, render: (r) => share(r.clientSharePct) },
                  ]} />
      </Card>
    </>
  )
}
