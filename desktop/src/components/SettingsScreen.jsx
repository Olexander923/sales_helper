export function SettingsScreen({ wsUrl }) {
  return (
    <div className="settings-screen">
      <h1>Настройки</h1>
      <p className="muted">
        Адрес бэкенда задаётся при запуске через переменную окружения{' '}
        <code>SALES_HELPER_WS_URL</code> (для установленного приложения — в ярлыке или системных
        переменных).
      </p>
      <div className="settings-card">
        <div className="settings-row">
          <span>WebSocket</span>
          <code>{wsUrl}</code>
        </div>
        <div className="settings-row">
          <span>Платформа</span>
          <code>{window.salesHelper?.platform || navigator.platform}</code>
        </div>
        <div className="settings-row">
          <span>Loopback</span>
          <span className="muted">
            {window.salesHelper?.platform === 'win32'
              ? 'WASAPI через ffmpeg (нужен ffmpeg в PATH)'
              : 'только Windows — на этой ОС loopback недоступен'}
          </span>
        </div>
      </div>
    </div>
  );
}
