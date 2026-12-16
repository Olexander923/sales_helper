import { useEffect, useState } from 'react';
import { api } from '../api';

export function FeedbackPage() {
  const [data, setData] = useState({ sources: [], recent: [] });
  const [error, setError] = useState('');

  useEffect(() => {
    api('/feedback').then(setData).catch((err) => setError(err.message));
  }, []);

  return (
    <div className="page">
      <header className="page-head">
        <div>
          <h1>Оценки подсказок</h1>
          <p className="muted">
            👍/👎 от менеджеров во время звонков. Записи с 👎 — кандидаты на правку в плейбуке.
          </p>
        </div>
      </header>
      {error && <div className="error">{error}</div>}

      <div className="card">
        <h3 style={{ marginTop: 0 }}>По источникам</h3>
        {data.sources.length === 0 ? (
          <p className="muted">Оценок пока нет.</p>
        ) : (
          <table style={{ width: '100%', borderCollapse: 'collapse' }}>
            <thead>
              <tr style={{ textAlign: 'left' }}>
                <th>Запись плейбука</th>
                <th>👍</th>
                <th>👎</th>
              </tr>
            </thead>
            <tbody>
              {data.sources.map((row) => (
                <tr key={row.source}>
                  <td>{row.source}</td>
                  <td>{row.up}</td>
                  <td>{row.down}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>

      <div className="card" style={{ marginTop: 14 }}>
        <h3 style={{ marginTop: 0 }}>Последние оценённые</h3>
        {data.recent.map((row, idx) => (
          <div key={`${row.callId}-${idx}`} style={{ padding: '8px 0', borderBottom: '1px solid #243044' }}>
            <div>
              {row.feedback > 0 ? '👍' : '👎'} {row.text}
            </div>
            {row.reply && <div className="muted">Что сказать: {row.reply}</div>}
            <div className="muted">
              {row.sourceId || 'без записи плейбука'} · {new Date(row.at).toLocaleString('ru-RU')}
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}
