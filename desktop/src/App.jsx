import { useEffect, useState } from 'react';
import { useCallSession } from './hooks/useCallSession';
import { Sidebar } from './components/Sidebar';
import { CallScreen } from './components/CallScreen';
import { SettingsScreen } from './components/SettingsScreen';

export default function App() {
  const [section, setSection] = useState('call');
  const [update, setUpdate] = useState({ status: 'idle', message: '' });
  const [version, setVersion] = useState('');
  const session = useCallSession();

  useEffect(() => {
    let off = () => {};
    (async () => {
      if (window.salesHelper?.getConfig) {
        const cfg = await window.salesHelper.getConfig();
        setVersion(cfg.version || '');
        if (cfg.update) setUpdate(cfg.update);
      }
      if (window.salesHelper?.onUpdate) {
        off = window.salesHelper.onUpdate((payload) => setUpdate(payload || {}));
      }
    })();
    return () => off();
  }, []);

  return (
    <div className="app-shell">
      <Sidebar section={section} onNavigate={setSection} online={session.online} />
      <main className="main-area">
        {update.status === 'ready' && (
          <div className="update-banner">
            <span>{update.message || 'Обновление готово'}</span>
            <button type="button" onClick={() => window.salesHelper?.installUpdate?.()}>
              Перезапустить
            </button>
          </div>
        )}
        {section === 'call' && <CallScreen session={session} />}
        {section === 'vision' && (
          <div className="placeholder-screen">
            <h1>Vision AI</h1>
            <p>Раздел появится позже — пока заглушка.</p>
          </div>
        )}
        {section === 'settings' && <SettingsScreen wsUrl={session.wsUrl} />}
      </main>
      <footer className="app-footer">
        <span>
          Sales Helper {version ? `v${version}` : ''} · {session.online ? 'на связи' : 'нет связи'}
        </span>
        <span className="footer-muted">{update.message || session.wsUrl}</span>
        <span className="footer-muted">Ctrl+[ панель</span>
      </footer>
    </div>
  );
}
