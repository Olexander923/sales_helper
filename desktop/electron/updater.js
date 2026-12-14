const { autoUpdater } = require('electron-updater');
const { app } = require('electron');

/**
 * Generic provider: files at {UPDATE_URL}/latest.yml + installer.
 * Remote clients use :80 (nginx) — :8100 is often blocked.
 */
function resolveFeedUrl(backendWsUrl) {
  if (process.env.SALES_HELPER_UPDATE_URL) {
    return process.env.SALES_HELPER_UPDATE_URL.replace(/\/$/, '');
  }
  try {
    const http = String(backendWsUrl || '').replace(/^ws/i, 'http');
    const u = new URL(http);
    const local = u.hostname === 'localhost' || u.hostname === '127.0.0.1';
    u.protocol = 'http:';
    if (local) {
      u.port = u.port || '8100';
    } else {
      // Prefer explicit override, else public :80 (empty port).
      const forced = process.env.SALES_HELPER_UPDATE_PORT;
      u.port = forced != null && forced !== '' ? forced : '';
    }
    u.pathname = '/desktop-updates';
    u.search = '';
    u.hash = '';
    return u.toString().replace(/\/$/, '');
  } catch {
    return 'http://176.108.247.210/desktop-updates';
  }
}

function setupAutoUpdater({ backendWsUrl, send }) {
  if (!app.isPackaged) {
    send({ status: 'dev', message: 'Автообновление только в установленной сборке' });
    return;
  }

  const feed = resolveFeedUrl(backendWsUrl);
  autoUpdater.autoDownload = true;
  autoUpdater.autoInstallOnAppQuit = true;
  // Unsigned builds from the VM — skip Windows code-signature check.
  try {
    autoUpdater.verifyUpdateCodeSignature = false;
  } catch {
    // ignore
  }

  autoUpdater.setFeedURL({ provider: 'generic', url: feed });
  send({ status: 'checking', message: `Проверка обновлений…`, feed });

  autoUpdater.on('checking-for-update', () => {
    send({ status: 'checking', message: 'Проверка обновлений…', feed });
  });
  autoUpdater.on('update-available', (info) => {
    send({
      status: 'available',
      message: `Доступна версия ${info.version} — скачиваю…`,
      version: info.version,
      feed,
    });
  });
  autoUpdater.on('update-not-available', (info) => {
    send({
      status: 'uptodate',
      message: `Актуальная версия ${info?.version || app.getVersion()}`,
      version: info?.version || app.getVersion(),
      feed,
    });
  });
  autoUpdater.on('download-progress', (p) => {
    send({
      status: 'downloading',
      message: `Скачивание ${Math.round(p.percent || 0)}%`,
      percent: p.percent,
      feed,
    });
  });
  autoUpdater.on('update-downloaded', (info) => {
    send({
      status: 'ready',
      message: `Версия ${info.version} готова — установится при перезапуске`,
      version: info.version,
      feed,
    });
  });
  autoUpdater.on('error', (err) => {
    send({
      status: 'error',
      message: String(err?.message || err),
      feed,
    });
  });

  // Delay so UI can subscribe.
  setTimeout(() => {
    autoUpdater.checkForUpdates().catch((err) => {
      send({ status: 'error', message: String(err?.message || err), feed });
    });
  }, 2500);

  return {
    check: () => autoUpdater.checkForUpdates(),
    install: () => autoUpdater.quitAndInstall(false, true),
  };
}

module.exports = { setupAutoUpdater, resolveFeedUrl };
