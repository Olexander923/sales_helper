import { useEffect, useState } from 'react';
import { api } from '../api';

export function RulesPage() {
  const [agentsMd, setAgentsMd] = useState('');
  const [effective, setEffective] = useState('');
  const [status, setStatus] = useState('');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);

  const load = () => {
    setLoading(true);
    api('/rules')
      .then((data) => {
        setAgentsMd(data.agentsMd || '');
        setEffective(data.effectiveSystemPrompt || '');
      })
      .catch((err) => setError(err.message))
      .finally(() => setLoading(false));
  };

  useEffect(load, []);

  const save = async () => {
    setError('');
    setStatus('сохранение…');
    try {
      const data = await api('/rules', {
        method: 'PUT',
        body: JSON.stringify({ agentsMd }),
      });
      setAgentsMd(data.agentsMd);
      setEffective(data.effectiveSystemPrompt);
      setStatus('сохранено, system prompt перезагружен');
    } catch (err) {
      setError(err.message);
      setStatus('');
    }
  };

  if (loading) return <p className="muted">Загрузка правил…</p>;

  return (
    <div className="page">
      <header className="page-head">
        <div>
          <h1>Правила (AGENTS.md)</h1>
          <p className="muted">Роль и ограничения коуча. Skills подклеиваются автоматически.</p>
        </div>
        <button type="button" className="primary" onClick={save}>Сохранить</button>
      </header>
      {error && <div className="error">{error}</div>}
      {status && <div className="ok">{status}</div>}
      <textarea
        className="rules-editor"
        rows={18}
        value={agentsMd}
        onChange={(e) => setAgentsMd(e.target.value)}
      />
      <details className="card">
        <summary>Эффективный system prompt (AGENTS + skills)</summary>
        <pre className="prompt-preview">{effective}</pre>
      </details>
    </div>
  );
}
