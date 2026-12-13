import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { api } from '../api'
import { usePoll } from '../hooks'
import { ErrorBox, StatusBadge, Time } from '../components/ui'
import FlowDiagram from '../components/FlowDiagram'

export default function WorkflowDetailPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  const { data: wf, error, reload } = usePoll(() => api.workflow(id), [id])
  const { data: samples } = usePoll(() => api.samples(id), [id])
  const { data: runs } = usePoll(() => api.runs({ workflowId: id, limit: 10 }), [id], 3000)
  const [payload, setPayload] = useState('{}')
  const [secret, setSecret] = useState('')
  const [draft, setDraft] = useState('')
  const [editing, setEditing] = useState(false)
  const [actionError, setActionError] = useState(null)
  const [notice, setNotice] = useState(null)

  useEffect(() => { if (wf && !editing) setDraft(JSON.stringify(wf.definition, null, 2)) }, [wf, editing])

  const def = wf?.published_definition || wf?.definition
  const isWebhook = def?.trigger?.type === 'webhook'

  async function run(kind) {
    setActionError(null)
    let input
    try { input = JSON.parse(payload || '{}') } catch (e) { setActionError({ message: 'Payload is not valid JSON' }); return }
    try {
      const r = kind === 'webhook' ? await api.webhook(id, secret, input) : await api.trigger(id, input)
      navigate(`/runs/${r.run_id}`)
    } catch (e) { setActionError(e) }
  }

  async function saveDraft() {
    setActionError(null)
    try {
      await api.updateWorkflow(id, JSON.parse(draft))
      setEditing(false); setNotice('Draft saved. Publish to make it runnable.'); reload()
    } catch (e) { setActionError(e.message?.startsWith('Unexpected') ? { message: 'Invalid JSON' } : e) }
  }

  async function publish() {
    setActionError(null)
    try {
      const r = await api.publish(id)
      setNotice(`Published v${r.published_version}` + (r.warnings?.length ? ` — warnings: ${r.warnings.map((w) => w.message).join('; ')}` : ''))
      reload()
    } catch (e) { setActionError(e) }
  }

  if (error) return <ErrorBox error={error} />
  if (!wf) return <p>Loading…</p>

  return (
    <section>
      <header className="page-head">
        <div>
          <h1>{wf.name}</h1>
          <div className="muted mono">{wf.id} · <StatusBadge status={wf.status} /> {wf.published_version ? `v${wf.published_version}` : ''}</div>
        </div>
        <button className="btn" onClick={publish} disabled={wf.status === 'published' && !wf.has_unpublished_changes}>
          {wf.status === 'published' && !wf.has_unpublished_changes ? 'Published' : 'Publish draft'}
        </button>
      </header>
      <p>{wf.description}</p>
      {notice && <div className="notice">{notice}</div>}
      <ErrorBox error={actionError} />

      <div className="grid2">
        <div className="card">
          <h3>Flow {wf.published_definition ? '(published)' : '(draft)'}</h3>
          <FlowDiagram definition={def} />
        </div>

        <div className="card">
          <h3>Trigger a run</h3>
          {samples?.length > 0 && (
            <div className="samples">
              <span className="muted small">Sample payloads:</span>
              {samples.map((s) => (
                <button key={s.id} className="chip" title={s.note} onClick={() => setPayload(JSON.stringify(s.body, null, 2))}>
                  {s.id}
                </button>
              ))}
            </div>
          )}
          <textarea className="code" rows={9} value={payload} onChange={(e) => setPayload(e.target.value)} />
          <div className="row">
            <button className="btn primary" onClick={() => run('manual')} disabled={!wf.published_definition}>Manual trigger</button>
            {isWebhook && (
              <>
                <input className="input" placeholder="X-Relay-Secret" value={secret} onChange={(e) => setSecret(e.target.value)} />
                <button className="btn" onClick={() => run('webhook')}>Send webhook</button>
              </>
            )}
          </div>
          {isWebhook && <p className="muted small">Webhook URL: <code>POST /hooks/{wf.id}</code> with header <code>X-Relay-Secret</code> (secrets are never shown in the console).</p>}

          <h3>Recent runs</h3>
          <table className="table compact">
            <tbody>
              {(runs || []).map((r) => (
                <tr key={r.run_id}>
                  <td><Link className="mono" to={`/runs/${r.run_id}`}>{r.run_id}</Link></td>
                  <td><StatusBadge status={r.status} /></td>
                  <td><Time value={r.created_at} /></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      <div className="card">
        <div className="row spread">
          <h3>Draft definition</h3>
          {!editing ? <button className="btn" onClick={() => setEditing(true)}>Edit draft</button>
            : <div className="row"><button className="btn" onClick={() => setEditing(false)}>Discard</button><button className="btn primary" onClick={saveDraft}>Save draft</button></div>}
        </div>
        <textarea className="code" rows={20} value={draft} readOnly={!editing} onChange={(e) => setDraft(e.target.value)} />
      </div>
    </section>
  )
}
