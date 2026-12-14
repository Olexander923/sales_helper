import { useEffect, useState } from 'react';

export function SettingsScreen({ wsUrl }) {
  const [version, setVersion] = useState('');
  const [update, setUpdate] = useState({ status: 'idle', message: '' });

  useEffect(() => {
    let offUpdate = () => {};
    (async () => {
      if (window.salesHelper?.getConfig) {
        const cfg = await window.salesHelper.getConfig();
        setVersion(cfg.version || '');
        if (cfg.update) {
          setUpdate(cfg.update);
        }
      }
      if (window.salesHelper?.onUpdate) {
        offUpdate = window.salesHelper.onUpdate((payload) => setUpdate(payload || {}));
      }
    })();
    return () => offUpdate();
  }, []);

  return (
    <div className="settings-screen">
      <h1>Настройки</h1>
      <p className="muted">
        Адрес бэкенда задаётся при запуске через{' '}
        <code>SALES_HELPER_WS_URL</code>. Установленная сборка сама проверяет обновления на сервере.
      </p>
      <div className="settings-card">
        <div className="settings-row">
          <span>Версия</span>
          <code>{version || '—'}</code>
        </div>
        <div className="settings-row">
          <span>Обновления</span>
          <span className="muted">{update.message || '—'}</span>
        </div>
        <div className="settings-row">
          <span />
          <span className="settings-actions">
            <button type="button" onClick={() => window.salesHelper?.checkUpdate?.()}>
              Проверить обновление
            </button>
            {update.status === 'ready' && (
              <button type="button" className="primary" onClick={() => window.salesHelper?.installUpdate?.()}>
                Перезапустить и установить
              </button>
            )}
          </span>
        </div>
        <div className="settings-row">
          <span>WebSocket</span>
          <code>{wsUrl}</code>
        </div>
        <div className="settings-row">
          <span>Платформа</span>
          <code>{window.salesHelper?.platform || navigator.platform}</code>
        </div>
        <div className="settings-row">
          <span>Захват звонилки</span>
          <span className="muted">
            Системный звук через Electron (без ffmpeg). Звонилка должна играть в динамики/наушники ПК.
          </span>
        </div>
        <div className="settings-row">
          <span>Скачать установщик</span>
          <a
            className="muted"
            href="http://176.108.247.210/desktop-updates/"
            target="_blank"
            rel="noreferrer"
          >
            http://176.108.247.210/desktop-updates/
          </a>
        </div>
      </div>
    </div>
  );
}
