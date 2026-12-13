// Lightweight read-only rendering of a workflow: nodes in definition order with their outgoing edges.
const ICON = { ai: '✦', condition: '◇', approval: '✋', notify: '✉', http_request: '⇄', delay: '⏱', order_action: '$' }

export default function FlowDiagram({ definition, statusByNode = {} }) {
  if (!definition?.nodes) return null
  return (
    <ol className="flow">
      {definition.nodes.map((n) => {
        const edges = n.type === 'condition'
          ? [['true', n.on_true], ['false', n.on_false]]
          : [['next', n.next]]
        return (
          <li key={n.id} className={`flow-node type-${n.type} ${statusByNode[n.id] ? 'st-' + statusByNode[n.id] : ''}`}>
            <div className="flow-head">
              <span className="icon">{ICON[n.type] || '•'}</span>
              <span className="mono">{n.id}</span>
              <span className="muted small">{n.type}</span>
              {definition.entry === n.id && <span className="tag">entry</span>}
              {n.type === 'order_action' && <span className="tag danger">requires approval</span>}
            </div>
            <div className="flow-edges">
              {edges.map(([label, target]) => (
                <span key={label} className="edge">{label} → <span className="mono">{target || 'end'}</span></span>
              ))}
            </div>
          </li>
        )
      })}
    </ol>
  )
}
