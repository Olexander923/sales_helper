const TOKEN_KEY = 'sales_helper_admin_token';

export function getToken() {
  return localStorage.getItem(TOKEN_KEY) || '';
}

export function setToken(token) {
  localStorage.setItem(TOKEN_KEY, token || '');
}

export function clearToken() {
  localStorage.removeItem(TOKEN_KEY);
}

export async function api(path, options = {}) {
  const headers = {
    Accept: 'application/json',
    ...(options.body && !(options.body instanceof FormData)
      ? { 'Content-Type': 'application/json' }
      : {}),
    ...(options.headers || {}),
  };
  const token = getToken();
  if (token) {
    headers.Authorization = `Bearer ${token}`;
  }
  const response = await fetch(`/api/admin${path}`, {
    ...options,
    headers,
  });
  if (!response.ok) {
    const text = await response.text();
    throw new Error(text || `${response.status} ${response.statusText}`);
  }
  if (response.status === 204) {
    return null;
  }
  return response.json();
}

export async function uploadAttachment(cardId, file) {
  const body = new FormData();
  body.append('cardId', cardId);
  body.append('file', file);
  return api('/market-facts/attachments', { method: 'POST', body });
}

/**
 * Upload MP3 with real upload progress (0–100).
 * @param {File} file
 * @param {(percent: number) => void} [onProgress]
 */
export function uploadCallMp3(file, onProgress) {
  return new Promise((resolve, reject) => {
    const body = new FormData();
    body.append('file', file);
    const xhr = new XMLHttpRequest();
    xhr.open('POST', '/api/admin/call-uploads');
    xhr.responseType = 'json';
    xhr.setRequestHeader('Accept', 'application/json');
    const token = getToken();
    if (token) {
      xhr.setRequestHeader('Authorization', `Bearer ${token}`);
    }
    xhr.upload.onprogress = (event) => {
      if (!event.lengthComputable || typeof onProgress !== 'function') return;
      const percent = Math.min(100, Math.round((event.loaded / event.total) * 100));
      onProgress(percent);
    };
    xhr.onload = () => {
      if (xhr.status >= 200 && xhr.status < 300) {
        if (typeof onProgress === 'function') onProgress(100);
        resolve(xhr.response);
        return;
      }
      const raw = typeof xhr.response === 'string'
        ? xhr.response
        : (xhr.response && (xhr.response.message || JSON.stringify(xhr.response)))
          || xhr.responseText
          || `${xhr.status} ${xhr.statusText}`;
      reject(new Error(raw));
    };
    xhr.onerror = () => reject(new Error('Сеть: не удалось загрузить файл'));
    xhr.onabort = () => reject(new Error('Загрузка отменена'));
    xhr.send(body);
  });
}
