const NAV = [
  { id: 'call', label: 'Звонок', icon: 'phone' },
  { id: 'vision', label: 'Vision AI', icon: 'eye' },
  { id: 'settings', label: 'Настройки', icon: 'gear' },
];

function NavIcon({ name }) {
  if (name === 'phone') {
    return (
      <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
        <path
          fill="currentColor"
          d="M6.6 10.8c1.4 2.8 3.8 5.1 6.6 6.6l2.2-2.2c.3-.3.7-.4 1.1-.3 1.2.4 2.5.6 3.8.6.6 0 1 .4 1 1V20c0 .6-.4 1-1 1C10.6 21 3 13.4 3 4c0-.6.4-1 1-1h3.5c.6 0 1 .4 1 1 0 1.3.2 2.6.6 3.8.1.4 0 .8-.3 1.1L6.6 10.8z"
        />
      </svg>
    );
  }
  if (name === 'eye') {
    return (
      <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
        <path
          fill="currentColor"
          d="M12 5c-5 0-9.3 3.1-11 7.5C2.7 16.9 7 20 12 20s9.3-3.1 11-7.5C21.3 8.1 17 5 12 5zm0 12.5a5 5 0 1 1 0-10 5 5 0 0 1 0 10zm0-8a3 3 0 1 0 0 6 3 3 0 0 0 0-6z"
        />
      </svg>
    );
  }
  return (
    <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
      <path
        fill="currentColor"
        d="M19.1 12.9c0-.3 0-.6.1-.9l2-1.5c.2-.1.2-.4.1-.6l-1.9-3.3c-.1-.2-.4-.3-.6-.2l-2.3.9c-.4-.3-.8-.5-1.3-.7L14.8 4c0-.2-.2-.4-.5-.4h-3.8c-.2 0-.4.2-.5.4l-.4 2.5c-.5.2-.9.4-1.3.7l-2.3-.9c-.2-.1-.5 0-.6.2L3.5 9.9c-.1.2-.1.5.1.6l2 1.5c0 .3-.1.6-.1.9s0 .6.1.9l-2 1.5c-.2.1-.2.4-.1.6l1.9 3.3c.1.2.4.3.6.2l2.3-.9c.4.3.8.5 1.3.7l.4 2.5c0 .2.2.4.5.4h3.8c.2 0 .4-.2.5-.4l.4-2.5c.5-.2.9-.4 1.3-.7l2.3.9c.2.1.5 0 .6-.2l1.9-3.3c.1-.2.1-.5-.1-.6l-2-1.5c.1-.3.1-.6.1-.9zM12 15.5A3.5 3.5 0 1 1 12 8a3.5 3.5 0 0 1 0 7.5z"
      />
    </svg>
  );
}

export function Sidebar({ section, onNavigate, online }) {
  return (
    <aside className="sidebar">
      <div className="brand">
        <div className="brand-mark" aria-hidden="true">
          SH
        </div>
        <div>
          <div className="brand-title">sales helper</div>
          <div className="brand-sub">AI-помощник для звонков</div>
        </div>
      </div>

      <div className="profile-card">
        <div className="profile-row">
          <div className="avatar" aria-hidden="true">
            U
          </div>
          <div className="profile-meta">
            <div className="profile-email">manager@local</div>
            <div className="profile-status">
              <span className="dot confirmed" /> Confirmed
            </div>
          </div>
        </div>
        <div className="profile-actions">
          <span className={`pill ${online ? 'active' : ''}`}>{online ? 'Active' : 'Offline'}</span>
          <button type="button" className="linkish" disabled title="Скоро">
            Logout
          </button>
        </div>
      </div>

      <div className="plan-card">
        <div className="plan-label">Базовый</div>
        <div className="plan-title">Usage Time</div>
        <div className="progress-track">
          <div className="progress-fill" style={{ width: '0%' }} />
        </div>
        <div className="plan-meta">
          <span>0:00 / 0:30</span>
          <span>сегодня</span>
        </div>
      </div>

      <nav className="nav">
        {NAV.map((item) => (
          <button
            key={item.id}
            type="button"
            className={`nav-item ${section === item.id ? 'active' : ''}`}
            onClick={() => onNavigate(item.id)}
          >
            <NavIcon name={item.icon} />
            <span>{item.label}</span>
          </button>
        ))}
      </nav>
    </aside>
  );
}
