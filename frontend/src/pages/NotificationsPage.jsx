import { useNavigate } from 'react-router-dom'
import { api } from '../api/market.js'
import { useAsync } from '../hooks/useAsync.js'
import { Card, Empty, PageHead, Skeleton, Status } from '../components/ui.jsx'
import { dateTime } from '../lib/format.js'

export default function NotificationsPage() {
  const nav = useNavigate()
  const { data, loading, reload } = useAsync(() => api.notifications(100), [])
  return (
    <>
      <PageHead title="Notifications" sub="Workflow events for your role: submissions, decisions, publications and insights">
        <button className="btn" onClick={() => api.readAllNotifications().then(reload)}>Mark all read</button>
      </PageHead>
      <Card bodyClass="">
        {loading && <div className="card-body"><Skeleton h={200} /></div>}
        {data && data.items.length === 0 && <Empty title="No notifications" />}
        {data?.items.map((n) => (
          <div key={n.id} className={`pop-item ${n.read ? '' : 'unread'}`} onClick={() => { api.readNotification(n.id).then(reload); if (n.link) nav(n.link) }}>
            <div className="row"><Status value={n.severity} /><b style={{ fontWeight: n.read ? 500 : 700 }}>{n.title}</b><div className="spacer" /><span className="muted small">{dateTime(n.createdAt)}</span></div>
            {n.message && <div className="secondary small" style={{ marginTop: 4 }}>{n.message}</div>}
          </div>
        ))}
      </Card>
    </>
  )
}
