import { NavLink, Route, Routes, Navigate } from 'react-router-dom'
import { api } from './api'
import { usePoll } from './hooks'
import WorkflowsPage from './pages/WorkflowsPage'
import WorkflowDetailPage from './pages/WorkflowDetailPage'
import NewWorkflowPage from './pages/NewWorkflowPage'
import RunsPage from './pages/RunsPage'
import RunDetailPage from './pages/RunDetailPage'
import ApprovalsPage from './pages/ApprovalsPage'
import WorldPage from './pages/WorldPage'

export default function App() {
  const { data: stats, error } = usePoll(() => api.stats(), [], 3000)
  const pending = stats?.runs_by_status?.waiting_approval ?? 0

  return (
    <div className="shell">
      <aside className="sidebar">
        <div className="brand">
          <span className="logo">◆</span> Relay
          <div className="sub">AI workflow orchestrator</div>
        </div>
        <nav>
          <NavLink to="/workflows">Workflows</NavLink>
          <NavLink to="/runs">Runs</NavLink>
          <NavLink to="/approvals">
            Approvals {pending > 0 && <span className="pill">{pending}</span>}
          </NavLink>
          <NavLink to="/world">Mock world &amp; chaos</NavLink>
        </nav>
        <div className="engine-status">
          {error ? (
            <div className="bad">API unreachable<br /><small>{error.message}</small></div>
          ) : stats ? (
            <>
              <div><span className="dot ok" /> API online</div>
              <div><span className={`dot ${stats.worker_enabled ? 'ok' : 'warn'}`} /> worker {stats.worker_enabled ? `· ${stats.worker_in_flight} in flight` : 'disabled'}</div>
              <div className="muted">AI: {stats.ai_provider}{stats.ai_mock_mode ? ` (${stats.ai_mock_mode})` : ''}</div>
              <div className="muted counts">
                {Object.entries(stats.runs_by_status).map(([k, v]) => <span key={k}>{k.replace('_', ' ')}: {v}</span>)}
              </div>
            </>
          ) : 'connecting…'}
        </div>
      </aside>
      <main className="content">
        <Routes>
          <Route path="/" element={<Navigate to="/workflows" replace />} />
          <Route path="/workflows" element={<WorkflowsPage />} />
          <Route path="/workflows/new" element={<NewWorkflowPage />} />
          <Route path="/workflows/:id" element={<WorkflowDetailPage />} />
          <Route path="/runs" element={<RunsPage />} />
          <Route path="/runs/:id" element={<RunDetailPage />} />
          <Route path="/approvals" element={<ApprovalsPage />} />
          <Route path="/world" element={<WorldPage />} />
        </Routes>
      </main>
    </div>
  )
}
