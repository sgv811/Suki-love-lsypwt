let tokens;
let renewal;
let refreshRequest;
const refreshKey = 'suki-admin-refresh-request';
const logoutKey = 'suki-admin-logout-pending';

class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

function uploadRequest(path, body, headers, signal, onUpload) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    const abort = () => xhr.abort();
    const cancelled = () => reject(new DOMException('上传已取消', 'AbortError'));
    if (signal?.aborted) return cancelled();

    xhr.upload.addEventListener('progress', event => onUpload(event, false));
    xhr.upload.addEventListener('load', event => onUpload(event, true));
    xhr.addEventListener('load', () => {
      const response = xhr.response;
      if (xhr.status < 200 || xhr.status >= 300) {
        reject(new ApiError(xhr.status, response?.message || '请求失败，请稍后重试。'));
      } else if (response == null) {
        reject(new Error('服务器未返回保存结果，请刷新版本列表确认。'));
      } else resolve(response);
    });
    xhr.addEventListener('error', () => reject(new Error('上传连接中断，请重试。')));
    xhr.addEventListener('abort', cancelled);
    xhr.addEventListener('loadend', () => signal?.removeEventListener('abort', abort));
    xhr.open('POST', '/api/admin/' + path);
    xhr.responseType = 'json';
    headers.forEach((value, name) => xhr.setRequestHeader(name, value));
    signal?.addEventListener('abort', abort, { once: true });
    xhr.send(body);
  });
}

async function request(path, {body, token, signal, onUpload} = {}) {
  const headers = new Headers({Accept:'application/json'});
  if (token) headers.set('Authorization', 'Bearer ' + token);
  const multipart = body instanceof FormData;
  if (multipart && onUpload) return uploadRequest(path, body, headers, signal, onUpload);
  if (body && !multipart) headers.set('Content-Type', 'application/json');
  const response = await fetch('/api/admin/' + path, {
    method: body ? 'POST' : 'GET', headers, signal, cache:'no-store', credentials:'same-origin',
    body: multipart ? body : body ? JSON.stringify(body) : undefined
  });
  if (!response.ok) {
    const error = await response.json().catch(() => null);
    throw new ApiError(response.status, error?.message || '请求失败，请稍后重试。');
  }
  if (response.status === 204) return undefined;
  return response.json();
}

function stored(key, value) {
  try {
    if (value === undefined) return window.sessionStorage.getItem(key);
    if (value === null) window.sessionStorage.removeItem(key);
    else window.sessionStorage.setItem(key, value);
  } catch {
    // Session restoration still works when browser storage is unavailable.
  }
}

function browserLock(operation) {
  return navigator.locks ? navigator.locks.request('suki-admin-browser-session', operation) : operation();
}

export function requestId() {
  if (globalThis.crypto.randomUUID) return globalThis.crypto.randomUUID();
  const bytes = globalThis.crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = Array.from(bytes, byte => byte.toString(16).padStart(2, '0')).join('');
  return [hex.slice(0, 8), hex.slice(8, 12), hex.slice(12, 16), hex.slice(16, 20), hex.slice(20)].join('-');
}

export async function login(username, password) {
  tokens = await browserLock(() => request('auth/browser/login', {body:{username,password}}));
  refreshRequest = undefined;
  stored(refreshKey, null);
  stored(logoutKey, null);
  return api('auth/me');
}

export async function logout() {
  if (renewal) await renewal.catch(() => {});
  tokens = undefined;
  refreshRequest = undefined;
  stored(refreshKey, null);
  stored(logoutKey, '1');
  await browserLock(() => request('auth/browser/logout', {body:{}}));
  stored(logoutKey, null);
}

function refresh() {
  if (!renewal) {
    renewal = browserLock(async () => {
      refreshRequest ||= stored(refreshKey) || requestId();
      stored(refreshKey, refreshRequest);
      const body = {requestId:refreshRequest};
      try {
        return await request('auth/browser/refresh', {body});
      } catch (error) {
        if (error.status !== 409) throw error;
        // Browsers without Web Locks may rotate the cookie in another tab.
        await new Promise(resolve => setTimeout(resolve, 350));
        return request('auth/browser/refresh', {body});
      }
    })
      .then(result => {
        tokens = result;
        refreshRequest = undefined;
        stored(refreshKey, null);
      })
      .catch(error => {
        if (error.status === 401 || error.status === 403) {
          const wasSignedIn = Boolean(tokens);
          tokens = undefined;
          refreshRequest = undefined;
          stored(refreshKey, null);
          if (wasSignedIn) window.dispatchEvent(new Event('suki-session-ended'));
        }
        throw error;
      })
      .finally(() => { renewal = undefined; });
  }
  return renewal;
}

export async function restoreSession() {
  if (stored(logoutKey)) {
    await logout();
    return null;
  }
  try {
    await refresh();
    return await api('auth/me');
  } catch (error) {
    if (error.status === 401 || error.status === 403) return null;
    throw error;
  }
}

export async function api(path, signal, body, onUpload) {
  const original = tokens?.accessToken;
  if (!original) throw new ApiError(401, '请登录后台。');
  try {
    return await request(path, {token:original, signal, body, onUpload});
  } catch (error) {
    if (error.status !== 401) throw error;
    if (signal?.aborted || !tokens) throw error;
    if (tokens.accessToken === original) await refresh();
    if (!tokens) throw error;
    const renewed = tokens.accessToken;
    try {
      return await request(path, {token:renewed, signal, body, onUpload});
    } catch (retryError) {
      if (retryError.status === 401 && tokens?.accessToken === renewed) {
        tokens = undefined;
        refreshRequest = undefined;
        stored(refreshKey, null);
        window.dispatchEvent(new Event('suki-session-ended'));
      }
      throw retryError;
    }
  }
}
