export class ApiError extends Error {
  constructor(message, status, payload) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.payload = payload
  }
}

export async function apiRequest(path, options = {}) {
  const response = await fetch(path, {
    cache: 'no-store',
    credentials: 'same-origin',
    ...options,
    headers: { 'X-Requested-With': 'XMLHttpRequest', ...options.headers },
  })
  if (response.status === 204) return null
  const type = response.headers.get('content-type') || ''
  const payload = type.includes('application/json') ? await response.json().catch(() => null) : null
  if (!response.ok || (payload?.code !== undefined && payload.code !== 0)) {
    throw new ApiError(payload?.detail || payload?.msg || payload?.message || `请求失败（HTTP ${response.status}）`, response.status, payload)
  }
  if (!payload) throw new ApiError('服务器返回了无法识别的响应。', response.status)
  return payload
}

export const jsonBody = value => ({
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify(value),
})
