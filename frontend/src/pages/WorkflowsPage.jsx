import { Link } from 'react-router-dom'
import { api } from '../api'
import { usePoll } from '../hooks'
import { ErrorBox, StatusBadge } from '../components/ui'

export default function WorkflowsPage() {
  const { data, error } = usePoll(() => api.workflows(), [], 5000)
  return (
    <section>
      <header className="page-head">
        <h1>Workflows</h1>
        <Link className="btn" to="/workflows/new">+ New workflow (JSON)</Link>
      </header>
      <ErrorBox error={error} />
      <table className="table">
        <thead>
          <tr><th>ID</th><th>Name</th><th>Status</th><th>Trigger</th><th>Nodes</th><th>Version</th></tr>
        </thead>
        <tbody>
          {(data || []).map((w) => (
            <tr key={w.id}>
              <td><Link to={`/workflows/${w.id}`} className="mono">{w.id}</Link></td>
              <td>{w.name}<div className="muted small">{w.description}</div></td>
              <td><StatusBadge status={w.status} />{w.has_unpublished_changes && <span className="muted small"> + draft edits</span>}</td>
              <td>{w.trigger_type}</td>
              <td>{w.node_count}</td>
              <td>{w.published_version ? `v${w.published_version}` : '—'}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  )
}
