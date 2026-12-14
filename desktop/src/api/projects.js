function httpBaseFromWs(wsUrl) {
  try {
    const u = new URL(String(wsUrl || 'ws://176.108.247.210/ws/call').replace(/^ws/i, 'http'));
    const local = u.hostname === 'localhost' || u.hostname === '127.0.0.1';
    if (local && !u.port) {
      u.port = '8100';
    }
    if (!local) {
      u.port = '';
    }
    return `${u.protocol}//${u.host}`;
  } catch {
    return 'http://176.108.247.210';
  }
}

async function fetchProjectsViaHttp(wsUrl) {
  const base = httpBaseFromWs(wsUrl);
  const response = await fetch(`${base}/api/projects`, {
    headers: { Accept: 'application/json' },
  });
  if (!response.ok) {
    throw new Error(`projects ${response.status}`);
  }
  return response.json();
}

/**
 * Prefer Electron main-process IPC (no CORS / file:// issues).
 * Fall back to browser fetch for Vite/dev.
 */
export async function fetchProjects(wsUrl) {
  const helper = typeof window !== 'undefined' ? window.salesHelper : null;
  if (helper?.listProjects) {
    const result = await helper.listProjects();
    if (result?.ok) {
      return Array.isArray(result.projects) ? result.projects : [];
    }
    try {
      return await fetchProjectsViaHttp(wsUrl || helper.backendWsUrl);
    } catch {
      throw new Error(result?.error || 'Не удалось загрузить проекты');
    }
  }
  return fetchProjectsViaHttp(wsUrl);
}
