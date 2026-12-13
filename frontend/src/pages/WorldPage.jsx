import { useState } from 'react'
import { api } from '../api'
import { usePoll } from '../hooks'
import { ErrorBox } from '../components/ui'

/** Mock-world ledger (the exactly-once proof), failure injection and the mock-AI schema demo switch. */
export default function WorldPage() {
  const { data, error, reload } = usePoll(() => api.ledger(), [], 2000)
  const { data: stats, reload: reloadStats } = usePoll(() => api.stats(), [])
  const [actionError, setActionError] = useState(null)
  const [notice, setNotice] = useState(null)

  async function act(fn, msg) {
    setActionError(null)
    try { await fn(); setNotice(msg); reload(); reloadStats() } catch (e) { setActionError(e) }
  }

  const entries = data?.entries || []
  const executed = entries.filter((e) => !e.replayed && e.status >= 200 && e.status < 300)
  const groups = {}
  executed.forEach((e) => {
    const k = e.action + ' ' + JSON.stringify(e.payload, Object.keys(e.payload).sort())
    groups[k] = (groups[k] || 0) + 1
  })
  const dupes = Object.entries(groups).filter(([, n]) => n > 1)
  const keyless = executed.filter((e) => !e.idempotency_key)

  return (
    <section>
      <header className="page-head"><h1>Mock world &amp; chaos</h1></header>
      <ErrorBox error={error || actionError} />
      {notice && <div className="notice">{notice}</div>}

      <div className="grid2">
        <div className="card">
          <h3>Failure injection (mock world)</h3>
          <div className="row wrap">
            <button className="btn danger" onClick={() => act(() => api.worldConfig({ mode: 'down' }), 'Mock world DOWN (all calls 503)')}>World down</button>
            <button className="btn" onClick={() => act(() => api.worldConfig({ fail_rate: 0.3 }), '30% of calls fail')}>Flaky 30%</button>
            <button className="btn" onClick={() => act(() => api.worldConfig({ latency_ms: 3000 }), '3 s latency')}>Slow 3s</button>
            <button className="btn primary" onClick={() => act(() => api.worldConfig({ mode: 'ok', fail_rate: 0, latency_ms: 0 }), 'World restored')}>Restore</button>
            <button className="btn" onClick={() => act(() => api.resetWorld(), 'Ledger + orders reset')}>Reset ledger</button>
          </div>
        </div>
        <div className="card">
          <h3>Mock AI mode {stats?.ai_mock_mode ? <span className="tag">{stats.ai_mock_mode}</span> : <span className="muted small">(real provider in use)</span>}</h3>
          <div className="row wrap">
            <button className="btn" onClick={() => act(() => api.mockMode('normal'), 'AI: normal')}>Normal</button>
            <button className="btn" onClick={() => act(() => api.mockMode('repair_once'), 'AI: first answer malformed, repair succeeds')}>Repair once</button>
            <button className="btn danger" onClick={() => act(() => api.mockMode('always_invalid'), 'AI: always malformed (step fails cleanly)')}>Always invalid</button>
          </div>
        </div>
      </div>

      <div className="stats-row">
        <div><b>{entries.length}</b><span>ledger entries</span></div>
        <div><b>{executed.length}</b><span>executed</span></div>
        <div><b>{entries.filter((e) => e.replayed).length}</b><span>replays absorbed</span></div>
        <div className={dupes.length ? 'bad' : 'good'}><b>{dupes.length ? `${dupes.length} DUPLICATE` : 'PASS'}</b><span>exactly-once check</span></div>
        <div className={keyless.length ? 'bad' : 'good'}><b>{keyless.length}</b><span>keyless side effects</span></div>
      </div>

      <table className="table compact">
        <thead><tr><th>#</th><th>Time</th><th>Action</th><th>Idempotency-Key</th><th>Replayed</th><th>Status</th><th>Payload</th></tr></thead>
        <tbody>
          {[...entries].reverse().map((e) => (
            <tr key={e.seq} className={e.replayed ? 'replayed' : ''}>
              <td>{e.seq}</td><td>{e.ts?.slice(11)}</td><td className="mono">{e.action}</td>
              <td className="mono small">{e.idempotency_key || <span className="err-text">none</span>}</td>
              <td>{e.replayed ? 'yes' : ''}</td><td>{e.status}</td>
              <td className="mono small">{JSON.stringify(e.payload)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  )
}
