import { useState } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../api'
import { usePoll } from '../hooks'
import { ErrorBox, StatusBadge, Time } from '../components/ui'

const STATUSES = ['', 'queued', 'running', 'waiting_approval', 'succeeded', 'failed', 'cancelled']

export default function RunsPage() {
  const [workflowId, setWorkflowId] = useState('')
  const [status, setStatus] = useState('')
  const { data: workflows } = usePoll(() => api.workflows(), [])
  const { data, error } = usePoll(() => api.runs({ workflowId, status, limit: 200 }), [workflowId, status], 2000)

  return (
    <section>
      <header className="page-head">
        <h1>Run history</h1>
        <div className="row">
          <select className="input" value={workflowId} onChange={(e) => setWorkflowId(e.target.value)}>
            <option value="">All workflows</option>
            {(workflows || []).map((w) => <option key={w.id} value={w.id}>{w.id}</option>)}
          </select>
          <select className="input" value={status} onChange={(e) => setStatus(e.target.value)}>
            {STATUSES.map((s) => <option key={s} value={s}>{s || 'All statuses'}</option>)}
          </select>
        </div>
      </header>
      <ErrorBox error={error} />
      <table className="table">
        <thead>
          <tr><th>Run</th><th>Workflow</th><th>Status</th><th>Trigger</th><th>Steps</th><th>AI tokens</th><th>Created</th><th>Error</th></tr>
        </thead>
        <tbody>
          {(data || []).map((r) => (
            <tr key={r.run_id}>
              <td><Link className="mono" to={`/runs/${r.run_id}`}>{r.run_id}</Link></td>
              <td className="mono">{r.workflow_id} <span className="muted">v{r.workflow_version}</span></td>
              <td><StatusBadge status={r.status} /></td>
              <td>{r.trigger_type}</td>
              <td>{r.steps_executed}/{r.max_steps}</td>
              <td>{r.ai_tokens_used || '—'}</td>
              <td><Time value={r.created_at} /></td>
              <td className="small err-text">{r.error?.message}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  )
}
