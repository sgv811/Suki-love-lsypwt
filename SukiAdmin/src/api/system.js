export const systemApi = {
  async mutateLegacyResource(path, method, body, csrfToken) {
    const response = await fetch(path, {
      method,
      credentials: 'same-origin',
      headers: { 'X-Requested-With': 'XMLHttpRequest', 'X-CSRF-Token': csrfToken },
      body,
    })
    if (!response.ok) throw new Error(`系统管理请求失败（HTTP ${response.status}）`)
    return response
  },
}
