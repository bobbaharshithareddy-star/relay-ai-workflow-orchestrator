import { useState } from 'react'

export function StatusBadge({ status }) {
  return <span className={`badge badge-${status}`}>{status?.replace('_', ' ')}</span>
}

export function JsonView({ value, collapsed = false, label }) {
  const [open, setOpen] = useState(!collapsed)
  if (value === null || value === undefined) return <span className="muted">—</span>
  return (
    <div className="json">
      {label && (
        <button className="link" onClick={() => setOpen(!open)}>
          {open ? '▾' : '▸'} {label}
        </button>
      )}
      {open && <pre>{JSON.stringify(value, null, 2)}</pre>}
    </div>
  )
}

export function ErrorBox({ error }) {
  if (!error) return null
  const details = error.body?.error?.details?.errors
  return (
    <div className="error-box">
      <strong>{error.body?.error?.code || 'error'}:</strong> {error.message}
      {details && details.length > 1 && (
        <ul>{details.map((d, i) => <li key={i}>{d.message}</li>)}</ul>
      )}
    </div>
  )
}

export function Time({ value }) {
  if (!value) return <span className="muted">—</span>
  const d = new Date(value)
  return <span title={value}>{d.toLocaleTimeString()}</span>
}

export function Empty({ children }) {
  return <div className="empty">{children}</div>
}
