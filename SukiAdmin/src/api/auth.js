import { apiRequest } from './http'

export const authApi = {
  login: credentials => apiRequest('/login', { method: 'POST', body: new URLSearchParams(credentials) }),
  logout: async () => {
    const response = await fetch('/logout', { cache: 'no-store', credentials: 'same-origin' })
    if (!response.ok) throw new Error(`退出请求失败（HTTP ${response.status}）`)
  },
}
