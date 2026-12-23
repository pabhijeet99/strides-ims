import { Navigate, Route, Routes } from 'react-router-dom'
import ProtectedRoute from './components/ProtectedRoute.jsx'
import Layout from './components/Layout.jsx'
import LoginPage from './pages/LoginPage.jsx'
import RegisterPage from './pages/RegisterPage.jsx'
import VerifyEmailPage from './pages/VerifyEmailPage.jsx'
import DashboardPage from './pages/DashboardPage.jsx'
import PortfolioPage from './pages/PortfolioPage.jsx'
import NoPresencePage from './pages/NoPresencePage.jsx'
import BusinessInsightsPage from './pages/BusinessInsightsPage.jsx'
import FamilyPage from './pages/FamilyPage.jsx'
import CompetitorsPage from './pages/CompetitorsPage.jsx'
import CompetitorPage from './pages/CompetitorPage.jsx'
import CompetitorVsPage from './pages/CompetitorVsPage.jsx'
import CompetitorMoleculePage from './pages/CompetitorMoleculePage.jsx'
import ChannelsPage from './pages/ChannelsPage.jsx'
import IntelligencePage from './pages/IntelligencePage.jsx'
import AssistantPage from './pages/AssistantPage.jsx'
import InsightsPage from './pages/InsightsPage.jsx'
import RecordsPage from './pages/RecordsPage.jsx'
import MasterDataPage from './pages/MasterDataPage.jsx'
import ImportsPage from './pages/ImportsPage.jsx'
import ImportDetailPage from './pages/ImportDetailPage.jsx'
import DataQualityPage from './pages/DataQualityPage.jsx'
import ReportsPage from './pages/ReportsPage.jsx'
import ApprovalsPage from './pages/ApprovalsPage.jsx'
import AuditPage from './pages/AuditPage.jsx'
import AccessPage from './pages/AccessPage.jsx'
import SettingsPage from './pages/SettingsPage.jsx'
import NotificationsPage from './pages/NotificationsPage.jsx'
import ProfilePage from './pages/ProfilePage.jsx'
import { Empty } from './components/ui.jsx'

const guard = (el, perm) => <ProtectedRoute perm={perm}>{el}</ProtectedRoute>

export default function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/register" element={<div className="auth-panel" style={{ minHeight: '100vh' }}><RegisterPage /></div>} />
      <Route path="/verify-email" element={<div className="auth-panel" style={{ minHeight: '100vh' }}><VerifyEmailPage /></div>} />
      <Route element={<ProtectedRoute><Layout /></ProtectedRoute>}>
        <Route index element={<DashboardPage />} />
        <Route path="portfolio" element={<PortfolioPage />} />
        <Route path="portfolio/:id" element={<FamilyPage />} />
        <Route path="no-presence" element={<NoPresencePage />} />
        <Route path="business-insights" element={<BusinessInsightsPage />} />
        <Route path="competitors" element={<CompetitorsPage />} />
        <Route path="competitors/molecule/:familyId" element={<CompetitorMoleculePage />} />
        <Route path="competitors/:id" element={<CompetitorVsPage />} />
        <Route path="competitors/:id/profile" element={<CompetitorPage />} />
        <Route path="channels" element={<ChannelsPage />} />
        <Route path="intelligence" element={<IntelligencePage />} />
        <Route path="assistant" element={<AssistantPage />} />
        <Route path="insights" element={<InsightsPage />} />
        <Route path="records" element={guard(<RecordsPage />, 'records')} />
        <Route path="master-data" element={<MasterDataPage />} />
        <Route path="master-data/:type" element={<MasterDataPage />} />
        <Route path="master-data/:type/:id" element={<MasterDataPage />} />
        <Route path="imports" element={guard(<ImportsPage />, 'imports')} />
        <Route path="imports/:id" element={guard(<ImportDetailPage />, 'imports')} />
        <Route path="data-quality" element={guard(<DataQualityPage />, 'imports')} />
        <Route path="reports" element={<ReportsPage />} />
        <Route path="approvals" element={<ApprovalsPage />} />
        <Route path="audit" element={guard(<AuditPage />, 'governance')} />
        <Route path="users" element={guard(<AccessPage />, 'admin')} />
        <Route path="settings" element={guard(<SettingsPage />, 'admin')} />
        <Route path="notifications" element={<NotificationsPage />} />
        <Route path="profile" element={<ProfilePage />} />
        <Route path="dashboard" element={<Navigate to="/" replace />} />
        <Route path="*" element={<Empty icon="?" title="Page not found" />} />
      </Route>
    </Routes>
  )
}
