import { useState } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../api'
import { usePoll } from '../hooks'
import { Empty, ErrorBox, StatusBadge, Time } from '../components/ui'

export default function ApprovalsPage() {
  const [tab, setTab] = useState('pending')
  const { data, error, reload } = usePoll(() => api.approvals(tab === 'pending' ? 'pending' : 'all'), [tab], 2000)
  const [actionError, setActionError] = useState(null)
  const [comments, setComments] = useState({})

  async function decide(fn, id) {
    setActionError(null)
    try { await fn(id, comments[id]); reload() } catch (e) { setActionError(e) }
  }

  return (
    <section>
      <header className="page-head">
        <h1>Approvals</h1>
        <div className="tabs">
          <button className={tab === 'pending' ? 'active' : ''} onClick={() => setTab('pending')}>Pending</button>
          <button className={tab === 'all' ? 'active' : ''} onClick={() => setTab('all')}>History</button>
        </div>
      </header>
      <p className="muted">Sensitive nodes (e.g. <code>order_action</code>) can only execute after a human approves here. The gate is a database check in the engine — no AI output can create an approval.</p>
      <ErrorBox error={error || actionError} />
      {data?.length === 0 && <Empty>No {tab === 'pending' ? 'pending ' : ''}approvals.</Empty>}
      {(data || []).map((a) => (
        <div key={a.id} className="card approval">
          <div className="row spread">
            <div>
              <div className="mono small">{a.id} · node <b>{a.node_id}</b> · <Link to={`/runs/${a.run_id}`}>{a.run_id}</Link> · {a.workflow_id}</div>
              <div className="approval-msg">{a.message}</div>
              <div className="muted small">requested <Time value={a.created_at} />
                {a.decided_at && <> · {a.status} by <b>{a.decided_by}</b> at <Time value={a.decided_at} /></>}
                {a.comment && <> · “{a.comment}”</>}
              </div>
            </div>
            {a.status === 'pending' ? (
              <div className="decide">
                <input className="input" placeholder="comment (optional)" value={comments[a.id] || ''}
                  onChange={(e) => setComments({ ...comments, [a.id]: e.target.value })} />
                <button className="btn primary" onClick={() => decide(api.approve, a.id)}>Approve</button>
                <button className="btn danger" onClick={() => decide(api.reject, a.id)}>Reject</button>
              </div>
            ) : <StatusBadge status={a.status} />}
          </div>
        </div>
      ))}
    </section>
  )
}
