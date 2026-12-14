import { useEffect, useState } from 'react';
import { api } from '../api';

const EMPTY = {
  id: '',
  type: 'objection',
  keywords: [''],
  title: '',
  tip: '',
  response: '',
};

export function PlaybookPage() {
  const [doc, setDoc] = useState(null);
  const [selected, setSelected] = useState(null);
  const [draft, setDraft] = useState(EMPTY);
  const [status, setStatus] = useState('');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);

  const load = () => {
    setLoading(true);
    setError('');
    api('/playbook')
      .then((data) => {
        setDoc(data);
        if (data.entries?.length) {
          setSelected(data.entries[0].id);
          setDraft({ ...data.entries[0], keywords: [...data.entries[0].keywords] });
        } else {
          setSelected(null);
          setDraft(EMPTY);
        }
      })
      .catch((err) => setError(err.message))
      .finally(() => setLoading(false));
  };

  useEffect(load, []);

  const select = (entry) => {
    setSelected(entry.id);
    setDraft({ ...entry, keywords: [...(entry.keywords || [])] });
    setStatus('');
  };

  const addNew = () => {
    const id = `entry-${Date.now()}`;
    const entry = { ...EMPTY, id, title: 'Новая запись' };
    setSelected(id);
    setDraft(entry);
  };

  const saveAll = async () => {
    if (!doc) return;
    setError('');
    setStatus('сохранение…');
    const others = doc.entries.filter((e) => e.id !== selected && e.id !== draft.id);
    const next = {
      ...doc,
      entries: [...others, {
        ...draft,
        keywords: draft.keywords.map((k) => k.trim()).filter(Boolean),
      }],
    };
    try {
      const saved = await api('/playbook', { method: 'PUT', body: JSON.stringify(next) });
      setDoc(saved);
      setSelected(draft.id);
      setStatus('сохранено, плейбук перезагружен на бэкенде');
    } catch (err) {
      setError(err.message);
      setStatus('');
    }
  };

  const remove = async () => {
    if (!doc || !selected) return;
    if (!window.confirm(`Удалить ${selected}?`)) return;
    const next = { ...doc, entries: doc.entries.filter((e) => e.id !== selected) };
    try {
      const saved = await api('/playbook', { method: 'PUT', body: JSON.stringify(next) });
      setDoc(saved);
      if (saved.entries[0]) {
        select(saved.entries[0]);
      } else {
        setSelected(null);
        setDraft(EMPTY);
      }
      setStatus('удалено');
    } catch (err) {
      setError(err.message);
    }
  };

  if (loading) return <p className="muted">Загрузка плейбука…</p>;

  return (
    <div className="page">
      <header className="page-head">
        <div>
          <h1>Плейбук</h1>
          <p className="muted">Возражения и шаги скрипта. Сохранение сразу влияет на подсказки.</p>
        </div>
        <div className="actions">
          <button type="button" className="secondary" onClick={addNew}>+ Запись</button>
          <button type="button" className="primary" onClick={saveAll}>Сохранить</button>
        </div>
      </header>
      {error && <div className="error">{error}</div>}
      {status && <div className="ok">{status}</div>}
      <div className="split">
        <ul className="list">
          {(doc?.entries || []).map((entry) => (
            <li key={entry.id}>
              <button
                type="button"
                className={selected === entry.id ? 'list-item active' : 'list-item'}
                onClick={() => select(entry)}
              >
                <strong>{entry.title || entry.id}</strong>
                <span>{entry.type}</span>
              </button>
            </li>
          ))}
        </ul>
        <div className="editor card">
          <label>
            ID
            <input value={draft.id} onChange={(e) => setDraft({ ...draft, id: e.target.value })} />
          </label>
          <label>
            Тип
            <select value={draft.type} onChange={(e) => setDraft({ ...draft, type: e.target.value })}>
              <option value="objection">objection</option>
              <option value="script_step">script_step</option>
              <option value="next_step">next_step</option>
            </select>
          </label>
          <label>
            Заголовок
            <input value={draft.title} onChange={(e) => setDraft({ ...draft, title: e.target.value })} />
          </label>
          <label>
            Ключевые слова (через запятую)
            <input
              value={(draft.keywords || []).join(', ')}
              onChange={(e) => setDraft({
                ...draft,
                // Не trim() на каждый символ — иначе нельзя набрать пробел внутри фразы
                // («журналы не читают»). Пробелы после запятой только нормализуем.
                keywords: e.target.value.split(',').map((part, idx) =>
                  (idx === 0 ? part : part.replace(/^\s+/, ''))
                ),
              })}
              placeholder="дорого, не читают, только сибирь"
            />
          </label>
          <label>
            Короткая подсказка (tip)
            <input value={draft.tip} onChange={(e) => setDraft({ ...draft, tip: e.target.value })} />
          </label>
          <label>
            Полный ответ
            <textarea
              rows={5}
              value={draft.response}
              onChange={(e) => setDraft({ ...draft, response: e.target.value })}
            />
          </label>
          <button type="button" className="danger" onClick={remove} disabled={!selected}>
            Удалить запись
          </button>
        </div>
      </div>
    </div>
  );
}
