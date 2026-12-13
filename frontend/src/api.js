// Thin API client. All platform calls carry the demo bearer token; webhooks use X-Relay-Secret instead.
const BASE = import.meta.env.VITE_API_BASE || '/api'
const TOKEN = import.meta.env.VITE_RELAY_TOKEN || 'relay-demo-token'

export class ApiError extends Error {
  constructor(status, body) {
    super(body?.error?.message || `HTTP ${status}`)
    this.status = status
    this.body = body
  }
}

async function request(method, path, body, headers = {}, auth = true) {
  const res = await fetch(BASE + path, {
    method,
    headers: {
      'Content-Type': 'application/json',
      ...(auth ? { Authorization: `Bearer ${TOKEN}` } : {}),
      ...headers,
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  const text = await res.text()
  let data = null
  try { data = text ? JSON.parse(text) : null } catch { data = { raw: text } }
  if (!res.ok) throw new ApiError(res.status, data)
  return data
}

export const api = {
  stats: () => request('GET', '/admin/stats'),
  workflows: () => request('GET', '/workflows'),
  workflow: (id) => request('GET', `/workflows/${id}`),
  createWorkflow: (def) => request('POST', '/workflows', def),
  updateWorkflow: (id, def) => request('PUT', `/workflows/${id}`, def),
  publish: (id) => request('POST', `/workflows/${id}/publish`),
  trigger: (id, input) => request('POST', `/workflows/${id}/trigger`, { input }),
  webhook: (id, secret, body) => request('POST', `/hooks/${id}`, body, { 'X-Relay-Secret': secret }, false),
  runs: (params = {}) => {
    const q = new URLSearchParams(Object.entries(params).filter(([, v]) => v)).toString()
    return request('GET', `/runs${q ? '?' + q : ''}`)
  },
  run: (id) => request('GET', `/runs/${id}`),
  cancel: (id) => request('POST', `/runs/${id}/cancel`),
  approvals: (status) => request('GET', `/approvals${status ? '?status=' + status : ''}`),
  approve: (id, comment) => request('POST', `/approvals/${id}/approve`, { decided_by: 'console-approver', comment }),
  reject: (id, comment) => request('POST', `/approvals/${id}/reject`, { decided_by: 'console-approver', comment }),
  samples: (workflowId) => request('GET', `/samples${workflowId ? '?workflowId=' + workflowId : ''}`),
  ledger: () => request('GET', '/admin/world/ledger'),
  resetWorld: () => request('POST', '/admin/world/reset'),
  worldConfig: (cfg) => request('POST', '/admin/world/config', cfg),
  mockMode: (mode) => request('POST', '/admin/ai/mock-mode', { mode }),
}
