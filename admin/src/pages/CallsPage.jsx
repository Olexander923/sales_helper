import { useEffect, useState } from 'react';
import { api } from '../api';

function formatTime(iso) {
  if (!iso) return '—';
  try {
    return new Date(iso).toLocaleString('ru-RU');
  } catch {
    return iso;
  }
}

export function CallsPage() {
  const [calls, setCalls] = useState([]);
  const [selected, setSelected] = useState(null);
  const [detail, setDetail] = useState(null);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);

  const load = () => {
    setLoading(true);
    api('/calls')
      .then(setCalls)
      .catch((err) => setError(err.message))
      .finally(() => setLoading(false));
  };

  useEffect(load, []);

  const open = (id) => {
    setSelected(id);
    setDetail(null);
    api(`/calls/${encodeURIComponent(id)}`)
      .then(setDetail)
      .catch((err) => setError(err.message));
  };

  if (loading) return <p className="muted">Загрузка звонков…</p>;

  return (
    <div className="page">
      <header className="page-head">
        <div>
          <h1>Звонки</h1>
          <p className="muted">Транскрипт и показанные подсказки после закрытия сессии WebSocket.</p>
        </div>
        <button type="button" className="secondary" onClick={load}>Обновить</button>
      </header>
      {error && <div className="error">{error}</div>}
      <div className="split">
        <ul className="list">
          {calls.length === 0 && <li className="muted">Пока нет сохранённых звонков</li>}
          {calls.map((call) => (
            <li key={call.id}>
              <button
                type="button"
                className={selected === call.id ? 'list-item active' : 'list-item'}
                onClick={() => open(call.id)}
              >
                <strong>{formatTime(call.startedAt)}</strong>
                <span>
                  {call.durationSec}s · {call.segmentCount} репл. · {call.tipCount} tips
                </span>
              </button>
            </li>
          ))}
        </ul>
        <div className="card detail">
          {!detail && <p className="muted">Выберите звонок слева</p>}
          {detail && (
            <>
              <h2>{detail.id}</h2>
              <p className="muted">
                {formatTime(detail.startedAt)} → {formatTime(detail.endedAt)} · {detail.durationSec}s
              </p>
              <h3>Транскрипт</h3>
              <ul className="transcript">
                {(detail.transcript || []).map((line, idx) => (
                  <li key={idx}>
                    <span className={`who ${line.speaker}`}>{line.speaker === 'manager' ? 'М' : 'К'}</span>
                    {line.text}
                  </li>
                ))}
              </ul>
              <h3>Подсказки</h3>
              {(detail.tips || []).length === 0 && <p className="muted">Не было</p>}
              <ul className="tips">
                {(detail.tips || []).map((tip, idx) => (
                  <li key={idx}>
                    <span className="tip-type">{tip.type}</span> {tip.text}
                    <div className="muted tiny">
                      {tip.source} · {tip.latencyMs} ms · {tip.sourceId || '—'}
                    </div>
                  </li>
                ))}
              </ul>
            </>
          )}
        </div>
      </div>
    </div>
  );
}
