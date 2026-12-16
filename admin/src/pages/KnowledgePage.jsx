import { useEffect, useRef, useState } from 'react';
import { api } from '../api';

function formatTime(iso) {
  try {
    return new Date(iso).toLocaleString('ru-RU');
  } catch {
    return iso || '—';
  }
}

export function KnowledgePage() {
  const [docs, setDocs] = useState([]);
  const [name, setName] = useState('');
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const [status, setStatus] = useState('');
  const [error, setError] = useState('');
  const fileRef = useRef(null);

  const load = () => {
    api('/knowledge/docs').then(setDocs).catch((err) => setError(err.message));
  };
  useEffect(load, []);

  const submit = async (event) => {
    event.preventDefault();
    const file = fileRef.current?.files?.[0];
    if (!file && text.trim().length < 20) {
      setError('Выберите файл или вставьте текст (от 20 символов)');
      return;
    }
    setError('');
    setStatus('Индексация… (разбивка на фрагменты и эмбеддинги)');
    setBusy(true);
    try {
      const body = new FormData();
      if (file) body.append('file', file);
      else body.append('text', text);
      if (name.trim()) body.append('name', name.trim());
      const doc = await api('/knowledge/docs', { method: 'POST', body });
      setStatus(
        doc.indexed
          ? `Готово: «${doc.name}», фрагментов: ${doc.chunkCount}`
          : `Сохранено без индексации (эмбеддинги недоступны): «${doc.name}»`
      );
      setName('');
      setText('');
      if (fileRef.current) fileRef.current.value = '';
      load();
    } catch (err) {
      setError(err.message);
      setStatus('');
    } finally {
      setBusy(false);
    }
  };

  const remove = async (doc) => {
    if (!window.confirm(`Удалить «${doc.name}»?`)) return;
    try {
      await api(`/knowledge/docs/${doc.id}`, { method: 'DELETE' });
      load();
    } catch (err) {
      setError(err.message);
    }
  };

  return (
    <div className="page">
      <header className="page-head">
        <div>
          <h1>База знаний</h1>
          <p className="muted">
            Документы компании: прайсы, описание продуктов, кейсы, скрипты. Во время звонка коуч
            подтягивает подходящие выдержки по смыслу реплики клиента и берёт факты только оттуда.
          </p>
        </div>
      </header>
      {error && <div className="error">{error}</div>}
      {status && <div className="ok">{status}</div>}

      <form className="card" onSubmit={submit} style={{ display: 'grid', gap: 10 }}>
        <input
          placeholder="Название (необязательно)"
          value={name}
          onChange={(e) => setName(e.target.value)}
        />
        <input ref={fileRef} type="file" accept=".txt,.md,.pdf,.docx,text/plain" />
        <div className="muted">или вставьте текст:</div>
        <textarea
          rows={8}
          value={text}
          onChange={(e) => setText(e.target.value)}
          placeholder="Текст документа…"
        />
        <div>
          <button type="submit" className="primary" disabled={busy}>
            {busy ? 'Загрузка…' : 'Добавить в базу'}
          </button>
        </div>
      </form>

      <div className="card" style={{ marginTop: 14 }}>
        {docs.length === 0 ? (
          <p className="muted">Документов пока нет.</p>
        ) : (
          <table style={{ width: '100%', borderCollapse: 'collapse' }}>
            <thead>
              <tr style={{ textAlign: 'left' }}>
                <th>Документ</th>
                <th>Символов</th>
                <th>Фрагментов</th>
                <th>Индекс</th>
                <th>Добавлен</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {docs.map((doc) => (
                <tr key={doc.id}>
                  <td>{doc.name}</td>
                  <td>{doc.chars}</td>
                  <td>{doc.chunkCount}</td>
                  <td>{doc.indexed ? 'да' : 'нет'}</td>
                  <td>{formatTime(doc.createdAt)}</td>
                  <td>
                    <button type="button" onClick={() => remove(doc)}>
                      Удалить
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}
