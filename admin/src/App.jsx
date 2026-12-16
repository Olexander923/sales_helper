import { useEffect, useState } from 'react';
import { api, clearToken, getToken, setToken } from './api';
import { Login } from './pages/Login';
import { PlaybookPage } from './pages/PlaybookPage';
import { FactsPage } from './pages/FactsPage';
import { RulesPage } from './pages/RulesPage';
import { CallUploadPage } from './pages/CallUploadPage';
import { KnowledgePage } from './pages/KnowledgePage';
import { FeedbackPage } from './pages/FeedbackPage';

const TABS = [
  { id: 'playbook', label: 'Плейбук' },
  { id: 'competitors', label: 'Конкуренты' },
  { id: 'our-projects', label: 'Наши проекты' },
  { id: 'knowledge', label: 'База знаний' },
  { id: 'feedback', label: 'Оценки подсказок' },
  { id: 'rules', label: 'Правила' },
  { id: 'call-uploads', label: 'Загрузка и анализ звонков' },
];

export default function App() {
  const [token, setTokenState] = useState(() => getToken());
  const [tab, setTab] = useState('playbook');
  const [ready, setReady] = useState(false);
  const [needsLogin, setNeedsLogin] = useState(false);
  const [authError, setAuthError] = useState('');
  const [booting, setBooting] = useState(true);

  useEffect(() => {
    let cancelled = false;

    async function boot() {
      setBooting(true);
      setAuthError('');
      try {
        // Open mode (no SALES_ADMIN_TOKEN): health works without Authorization.
        await api('/health');
        if (!cancelled) {
          setNeedsLogin(false);
          setReady(true);
        }
      } catch (openErr) {
        // Locked mode: try with saved token, otherwise show login.
        if (!getToken()) {
          if (!cancelled) {
            setNeedsLogin(true);
            setReady(false);
            setAuthError('');
          }
        } else {
          try {
            await api('/health');
            if (!cancelled) {
              setNeedsLogin(false);
              setReady(true);
            }
          } catch (err) {
            if (!cancelled) {
              setNeedsLogin(true);
              setReady(false);
              setAuthError(err.message || 'Ошибка авторизации');
            }
          }
        }
      } finally {
        if (!cancelled) {
          setBooting(false);
        }
      }
    }

    boot();
    return () => {
      cancelled = true;
    };
  }, [token]);

  const onLogin = (value) => {
    setToken(value.trim());
    setTokenState(value.trim());
  };

  const onLogout = () => {
    clearToken();
    setTokenState('');
    setReady(false);
    setNeedsLogin(true);
  };

  if (booting) {
    return <p className="muted" style={{ padding: 24 }}>Загрузка…</p>;
  }

  if (needsLogin && !ready) {
    return <Login onLogin={onLogin} error={authError} />;
  }

  return (
    <div className="shell">
      <aside className="side">
        <div className="brand">
          <div className="mark">SH</div>
          <div>
            <div className="title">sales helper</div>
            <div className="sub">админка</div>
          </div>
        </div>
        <nav>
          {TABS.map((item) => (
            <button
              key={item.id}
              type="button"
              className={tab === item.id ? 'nav active' : 'nav'}
              onClick={() => setTab(item.id)}
            >
              {item.label}
            </button>
          ))}
        </nav>
        {needsLogin || token ? (
          <button type="button" className="logout" onClick={onLogout}>
            Выйти
          </button>
        ) : (
          <div className="logout" style={{ opacity: 0.6, cursor: 'default' }}>
            без пароля
          </div>
        )}
      </aside>
      <main className="content">
        {tab === 'playbook' && <PlaybookPage />}
        {tab === 'competitors' && <FactsPage kind="competitors" />}
        {tab === 'our-projects' && <FactsPage kind="ourProjects" />}
        {tab === 'knowledge' && <KnowledgePage />}
        {tab === 'feedback' && <FeedbackPage />}
        {tab === 'rules' && <RulesPage />}
        {tab === 'call-uploads' && <CallUploadPage />}
      </main>
    </div>
  );
}
