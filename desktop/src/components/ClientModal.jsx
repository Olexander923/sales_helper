import { useEffect, useState } from 'react';

export function ClientModal({ open, results, onSearch, onSelect, onClose }) {
  const [q, setQ] = useState('');

  useEffect(() => {
    if (!open) {
      return undefined;
    }
    const timer = setTimeout(() => onSearch(q.trim()), q ? 300 : 0);
    return () => clearTimeout(timer);
  }, [open, q, onSearch]);

  if (!open) {
    return null;
  }

  return (
    <div className="modal-backdrop" role="presentation" onClick={onClose}>
      <div
        className="modal-card templates-modal"
        role="dialog"
        aria-modal="true"
        aria-label="Клиент из CRM"
        onClick={(e) => e.stopPropagation()}
      >
        <header className="modal-head">
          <div className="modal-title-row">
            <span className="modal-icon" aria-hidden="true">
              ☎
            </span>
            <div>
              <h2>Клиент из CRM (Salesap)</h2>
              <p className="muted">Подсказки учтут контакт и сделку. Данные только читаются.</p>
            </div>
          </div>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="Закрыть">
            ✕
          </button>
        </header>

        <input
          className="crm-search"
          autoFocus
          placeholder="Название компании…"
          value={q}
          onChange={(e) => setQ(e.target.value)}
        />

        {!results.enabled && (
          <div className="banner error">CRM не подключена: на сервере не задан SALESAP_API_TOKEN.</div>
        )}
        {results.loading && <p className="muted modal-status">Поиск…</p>}

        <div className="crm-list">
          {results.items.map((c) => (
            <button key={c.id} type="button" className="crm-item" onClick={() => onSelect(c)}>
              <strong>{c.name}</strong>
              <span className="muted">{[c.city, c.phone].filter(Boolean).join(' · ') || '—'}</span>
            </button>
          ))}
          {results.enabled && !results.loading && results.items.length === 0 && (
            <p className="muted">Ничего не найдено.</p>
          )}
        </div>
      </div>
    </div>
  );
}
