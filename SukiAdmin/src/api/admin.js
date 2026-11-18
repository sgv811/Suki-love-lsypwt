import { apiRequest, jsonBody } from './http'

export const adminApi = {
  getSession: () => apiRequest('/api/admin/session'),
  getTable: (name, { page = 1, size = 20 } = {}) =>
    apiRequest(`/api/admin/tables/${encodeURIComponent(name)}?page=${page}&size=${size}`),
  getCouples: () => apiRequest('/api/admin/tables/suki_couple?page=1&size=100'),
  getDiaryMonth: (coupleId, month) =>
    apiRequest(`/api/admin/diary/month?coupleId=${encodeURIComponent(coupleId)}&month=${encodeURIComponent(month)}`),
  getDiaryThumbnailUrl: mediaId => `/api/admin/diary/media/${encodeURIComponent(mediaId)}/thumbnail`,
  getVideoUrl: mediaId => `/api/admin/videos/${encodeURIComponent(mediaId)}`,
  getAppUsers: ({ page = 1, size = 20, q = '' } = {}) =>
    apiRequest(`/api/admin/app-users?page=${page}&size=${size}&q=${encodeURIComponent(q)}`),
  createAppUser: (user, csrfToken) => apiRequest('/api/admin/app-users', {
    method: 'POST', headers: { 'X-CSRF-Token': csrfToken, ...jsonBody(user).headers }, body: JSON.stringify(user),
  }),
  updateAppUser: (id, user, csrfToken) => apiRequest(`/api/admin/app-users/${id}`, {
    method: 'PUT', headers: { 'X-CSRF-Token': csrfToken, ...jsonBody(user).headers }, body: JSON.stringify(user),
  }),
  resetAppUserPassword: (id, password, csrfToken) => apiRequest(`/api/admin/app-users/${id}/password-reset`, {
    method: 'POST', headers: { 'X-CSRF-Token': csrfToken, ...jsonBody({ password }).headers }, body: JSON.stringify({ password }),
  }),
  deactivateAppUser: (id, csrfToken) => apiRequest(`/api/admin/app-users/${id}`, {
    method: 'DELETE', headers: { 'X-CSRF-Token': csrfToken },
  }),
  createSukiRow: (kind, value, csrfToken) => apiRequest(`/api/admin/suki/${kind}`, { method: 'POST', headers: { 'X-CSRF-Token': csrfToken, ...jsonBody(value).headers }, body: JSON.stringify(value) }),
  updateSukiRow: (kind, id, value, csrfToken) => apiRequest(`/api/admin/suki/${kind}/${id}`, { method: 'PUT', headers: { 'X-CSRF-Token': csrfToken, ...jsonBody(value).headers }, body: JSON.stringify(value) }),
  deleteSukiRow: (path, csrfToken) => apiRequest(`/api/admin/suki/${path}`, { method: 'DELETE', headers: { 'X-CSRF-Token': csrfToken } }),
  createDiary: (record, csrfToken) => apiRequest('/api/admin/logs', {
    method: 'POST', headers: { 'X-CSRF-Token': csrfToken, ...jsonBody(record).headers }, body: JSON.stringify(record),
  }),
  updateDiary: (record, csrfToken) => apiRequest('/api/admin/logs', {
    method: 'PUT', headers: { 'X-CSRF-Token': csrfToken, ...jsonBody(record).headers }, body: JSON.stringify(record),
  }),
  deleteDiary: ({ coupleId, userId, logDate }, csrfToken) => apiRequest(
    `/api/admin/logs/${coupleId}/${userId}/${encodeURIComponent(logDate)}`,
    { method: 'DELETE', headers: { 'X-CSRF-Token': csrfToken } },
  ),
}
