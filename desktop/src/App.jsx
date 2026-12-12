import { useState } from 'react';
import { useCallSession } from './hooks/useCallSession';
import { Sidebar } from './components/Sidebar';
import { CallScreen } from './components/CallScreen';
import { SettingsScreen } from './components/SettingsScreen';

export default function App() {
  const [section, setSection] = useState('call');
  const session = useCallSession();

  return (
    <div className="app-shell">
      <Sidebar section={section} onNavigate={setSection} online={session.online} />
      <main className="main-area">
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
        <span>Sales Helper · {session.online ? 'на связи' : 'нет связи'}</span>
        <span className="footer-muted">{session.wsUrl}</span>
        <span className="footer-muted">Ctrl+[ панель</span>
      </footer>
    </div>
  );
}
