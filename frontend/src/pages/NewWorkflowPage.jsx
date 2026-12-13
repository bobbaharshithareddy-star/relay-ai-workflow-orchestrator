import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../api'
import { ErrorBox } from '../components/ui'

const TEMPLATE = {
  id: 'wf_hello',
  name: 'Hello Relay',
  description: 'Minimal manual workflow: post a chat message to the mock world.',
  trigger: { type: 'manual' },
  entry: 'hello',
  limits: { max_steps: 5, timeout_seconds: 60, max_ai_tokens: 0 },
  nodes: [
    { id: 'hello', type: 'notify', params: { channel: 'chat', to: '#demo', message: 'Hello {{trigger.body.name}}!' }, next: null },
  ],
}

export default function NewWorkflowPage() {
  const [text, setText] = useState(JSON.stringify(TEMPLATE, null, 2))
  const [error, setError] = useState(null)
  const navigate = useNavigate()

  async function create(publishToo) {
    setError(null)
    let def
    try { def = JSON.parse(text) } catch (e) { setError({ message: 'Invalid JSON: ' + e.message }); return }
    try {
      await api.createWorkflow(def)
      if (publishToo) await api.publish(def.id)
      navigate(`/workflows/${def.id}`)
    } catch (e) { setError(e) }
  }

  return (
    <section>
      <header className="page-head"><h1>New workflow</h1></header>
      <p className="muted">Paste a definition in the seed shape. It is created as a <b>draft</b>; publishing validates it against the node catalog.</p>
      <ErrorBox error={error} />
      <textarea className="code" rows={26} value={text} onChange={(e) => setText(e.target.value)} />
      <div className="row">
        <button className="btn" onClick={() => create(false)}>Create draft</button>
        <button className="btn primary" onClick={() => create(true)}>Create &amp; publish</button>
      </div>
    </section>
  )
}
