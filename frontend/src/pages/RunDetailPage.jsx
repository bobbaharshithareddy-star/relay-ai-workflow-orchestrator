import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { api } from '../api'
import { usePoll } from '../hooks'
import { ErrorBox, JsonView, StatusBadge, Time } from '../components/ui'
import FlowDiagram from '../components/FlowDiagram'

const TERMINAL = ['succeeded', 'failed', 'cancelled']

export default function RunDetailPage() {
  const { id } = useParams()
  const { data: run, error, reload } = usePoll(() => api.run(id), [id], 1500)
  const [actionError, setActionError] = useState(null)

  async function act(fn) {
    setActionError(null)
    try { await fn(); reload() } catch (e) { setActionError(e) }
  }

  if (error) return <ErrorBox error={error} />
  if (!run) return <p>Loading…</p>

  const statusByNode = {}
  run.steps.forEach((s) => { statusByNode[s.node_id] = s.status })
  const waitingStep = run.steps.find((s) => s.status === 'waiting' && s.approval_id)

  return (
    <section>
      <header className="page-head">
        <div>
          <h1 className="mono">{run.run_id}</h1>
          <div className="muted">
            <Link to={`/workflows/${run.workflow_id}`} className="mono">{run.workflow_id}</Link> v{run.workflow_version} · {run.trigger_type} trigger · started <Time value={run.started_at || run.created_at} />
            {run.duration_ms != null && <> · {(run.duration_ms / 1000).toFixed(1)}s</>}
          </div>
        </div>
        <div className="row">
          <StatusBadge status={run.status} />
          {!TERMINAL.includes(run.status) && (
            <button className="btn danger" onClick={() => act(() => api.cancel(run.run_id))}>Cancel run</button>
          )}
        </div>
      </header>
      <ErrorBox error={actionError} />

      {run.error && (
        <div className={`error-box ${run.error.code === 'max_steps_exceeded' ? 'cap' : ''}`}>
          <strong>{run.error.code}</strong>: {run.error.message}
        </div>
      )}

      {waitingStep && run.status === 'waiting_approval' && (
        <div className="approval-banner">
          <div>
            <strong>✋ Waiting for approval</strong> at <span className="mono">{waitingStep.node_id}</span>
            <div>{waitingStep.output?.message}</div>
          </div>
          <div className="row">
            <button className="btn primary" onClick={() => act(() => api.approve(waitingStep.approval_id))}>Approve</button>
            <button className="btn danger" onClick={() => act(() => api.reject(waitingStep.approval_id))}>Reject</button>
          </div>
        </div>
      )}

      <div className="stats-row">
        <div><b>{run.steps_executed}</b> / {run.max_steps}<span>steps (cap)</span></div>
        <div><b>{run.ai_tokens_used}</b><span>AI tokens</span></div>
        <div><b className="mono">{run.current_node_id || '—'}</b><span>current node</span></div>
        <div><b>{run.steps.reduce((a, s) => a + (s.attempt > 1 ? s.attempt - 1 : 0), 0)}</b><span>retries</span></div>
      </div>

      <div className="grid2 wide-right">
        <div className="card">
          <h3>Flow</h3>
          <FlowDiagram definition={run.definition_snapshot} statusByNode={statusByNode} />
          <JsonView label="Trigger input" value={run.input} collapsed />
          <JsonView label="Definition snapshot" value={run.definition_snapshot} collapsed />
        </div>
        <div className="card">
          <h3>Step trace</h3>
          {run.steps.length === 0 && <p className="muted">No steps yet (queued).</p>}
          {run.steps.map((s) => <StepCard key={s.sequence} step={s} />)}
        </div>
      </div>
    </section>
  )
}

function StepCard({ step: s }) {
  const ai = s.detail?.ai_attempts
  return (
    <div className={`step st-${s.status}`}>
      <div className="step-head">
        <span className="seq">#{s.sequence}</span>
        <span className="mono strong">{s.node_id}</span>
        <span className="muted">{s.type}</span>
        <StatusBadge status={s.status} />
        <span className="muted small">attempt {s.attempt}</span>
        {s.duration_ms != null && <span className="muted small">{s.duration_ms} ms</span>}
        {s.tokens && <span className="tag">tokens {s.tokens.prompt}+{s.tokens.completion}</span>}
        {s.detail?.idempotent_replay && <span className="tag ok">replay absorbed</span>}
        {s.detail?.repaired && <span className="tag warn">schema repaired</span>}
      </div>
      {s.idempotency_key && <div className="small muted">Idempotency-Key: <code>{s.idempotency_key}</code></div>}
      {s.resume_at && s.status === 'waiting' && <div className="small muted">resumes at <Time value={s.resume_at} /></div>}
      {s.error && <div className="err-text small">{s.error}</div>}
      {s.type === 'condition' && s.output && (
        <div className="small">
          <code>{JSON.stringify(s.input?.left)}</code> {s.input?.op} <code>{JSON.stringify(s.input?.right)}</code> → <b>{String(s.output.result)}</b>
        </div>
      )}
      {s.type === 'ai' && s.output && (
        <div className="small">AI decision: <code>{JSON.stringify(s.output)}</code></div>
      )}
      <div className="step-json">
        <JsonView label="resolved input" value={s.input} collapsed />
        <JsonView label="output" value={s.output} collapsed={s.type !== 'ai'} />
        {s.detail?.attempt_errors?.length > 0 && <JsonView label={`attempt errors (${s.detail.attempt_errors.length})`} value={s.detail.attempt_errors} />}
        {ai && <JsonView label={`AI attempts (${ai.length})`} value={ai} collapsed={ai.length < 2} />}
      </div>
    </div>
  )
}
