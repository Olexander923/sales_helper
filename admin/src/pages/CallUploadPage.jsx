import { useEffect, useRef, useState } from 'react';
import { api, uploadCallMp3 } from '../api';

function formatTime(iso) {
  if (!iso) return '—';
  try {
    return new Date(iso).toLocaleString('ru-RU');
  } catch {
    return iso;
  }
}

function formatBytes(n) {
  if (!n && n !== 0) return '';
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} КБ`;
  return `${(n / (1024 * 1024)).toFixed(1)} МБ`;
}

function statusLabel(status) {
  switch (status) {
    case 'uploaded':
      return 'В очереди';
    case 'processing':
      return 'Разбор…';
    case 'ready':
      return 'Готово';
    case 'applied':
      return 'В плейбуке';
    case 'failed':
      return 'Ошибка';
    default:
      return status || '—';
  }
}

export function CallUploadPage() {
  const [items, setItems] = useState([]);
  const [selected, setSelected] = useState(null);
  const [detail, setDetail] = useState(null);
  const [error, setError] = useState('');
  const [ok, setOk] = useState('');
  const [loading, setLoading] = useState(true);
  const [uploading, setUploading] = useState(false);
  const [uploadPercent, setUploadPercent] = useState(0);
  const [uploadName, setUploadName] = useState('');
  const [uploadSize, setUploadSize] = useState(0);
  const [applying, setApplying] = useState(false);
  const [checked, setChecked] = useState({});
  const fileRef = useRef(null);

  const loadList = () =>
    api('/call-uploads')
      .then(setItems)
      .catch((err) => setError(err.message));

  useEffect(() => {
    setLoading(true);
    loadList().finally(() => setLoading(false));
  }, []);

  useEffect(() => {
    const busy = items.some((x) => x.status === 'uploaded' || x.status === 'processing')
      || (detail && (detail.status === 'uploaded' || detail.status === 'processing'));
    if (!busy) return undefined;
    const timer = setInterval(() => {
      loadList();
      if (selected) {
        api(`/call-uploads/${encodeURIComponent(selected)}`)
          .then((d) => {
            setDetail(d);
            if (d.status === 'ready' || d.status === 'applied') {
              const next = {};
              for (const e of d.analysis?.playbookDraft || []) next[e.id] = true;
              setChecked(next);
            }
          })
          .catch(() => {});
      }
    }, 2500);
    return () => clearInterval(timer);
  }, [items, selected, detail?.status]);

  const open = (id) => {
    setSelected(id);
    setDetail(null);
    setError('');
    setOk('');
    api(`/call-uploads/${encodeURIComponent(id)}`)
      .then((d) => {
        setDetail(d);
        const next = {};
        for (const e of d.analysis?.playbookDraft || []) {
          next[e.id] = true;
        }
        setChecked(next);
      })
      .catch((err) => setError(err.message));
  };

  const onUpload = async (event) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    setUploading(true);
    setUploadPercent(0);
    setUploadName(file.name);
    setUploadSize(file.size);
    setError('');
    setOk('');
    try {
      const created = await uploadCallMp3(file, setUploadPercent);
      setOk(`Загружено: ${created.originalName}. Идёт транскрипт и анализ…`);
      await loadList();
      open(created.id);
    } catch (err) {
      setError(err.message || String(err));
    } finally {
      setUploading(false);
      setUploadPercent(0);
      setUploadName('');
      setUploadSize(0);
    }
  };

  const onReanalyze = async () => {
    if (!selected) return;
    setError('');
    setOk('');
    try {
      await api(`/call-uploads/${encodeURIComponent(selected)}/reanalyze`, { method: 'POST', body: '{}' });
      setOk('Повторный разбор запущен');
      await loadList();
      open(selected);
    } catch (err) {
      setError(err.message);
    }
  };

  const onApply = async () => {
    if (!selected || !detail?.analysis?.playbookDraft?.length) return;
    const entryIds = detail.analysis.playbookDraft
      .map((e) => e.id)
      .filter((id) => checked[id]);
    if (!entryIds.length) {
      setError('Выберите хотя бы одну запись плейбука');
      return;
    }
    setApplying(true);
    setError('');
    setOk('');
    try {
      const updated = await api(`/call-uploads/${encodeURIComponent(selected)}/apply-playbook`, {
        method: 'POST',
        body: JSON.stringify({ entryIds }),
      });
      setDetail(updated);
      setOk(`В плейбук добавлено: ${entryIds.length}`);
      await loadList();
    } catch (err) {
      setError(err.message);
    } finally {
      setApplying(false);
    }
  };

  const onDeleteId = async (id) => {
    if (!id) return;
    if (!window.confirm('Удалить загрузку и файл?')) return;
    setError('');
    setOk('');
    try {
      await api(`/call-uploads/${encodeURIComponent(id)}`, { method: 'DELETE' });
      if (selected === id) {
        setSelected(null);
        setDetail(null);
      }
      setOk('Удалено');
      await loadList();
    } catch (err) {
      setError(err.message);
    }
  };

  const onDelete = () => onDeleteId(selected);

  const draft = detail?.analysis?.playbookDraft || [];
  const selectedCount = draft.filter((e) => checked[e.id]).length;
  const processing = detail && (detail.status === 'uploaded' || detail.status === 'processing');

  if (loading) return <p className="muted">Загрузка…</p>;

  return (
    <div className="page">
      <header className="page-head">
        <div>
          <h1>Загрузка и анализ звонков</h1>
          <p className="muted">
            MP3 → транскрипт (Vosk) → разбор ошибок и черновик записей плейбука для следующих звонков.
          </p>
        </div>
        <div className="actions">
          <button type="button" className="secondary" onClick={loadList} disabled={uploading}>
            Обновить
          </button>
          <button
            type="button"
            className="primary"
            disabled={uploading}
            onClick={() => fileRef.current?.click()}
          >
            {uploading ? `Загрузка ${uploadPercent}%` : 'Загрузить MP3'}
          </button>
          <input
            ref={fileRef}
            type="file"
            accept="audio/mpeg,.mp3"
            hidden
            onChange={onUpload}
          />
        </div>
      </header>

      {uploading && (
        <div className="upload-progress card" aria-live="polite">
          <div className="upload-progress-head">
            <div>
              <strong>{uploadName || 'Файл'}</strong>
              <span className="muted tiny">
                {uploadSize ? ` · ${formatBytes(uploadSize)}` : ''}
              </span>
            </div>
            <strong className="upload-percent">{uploadPercent}%</strong>
          </div>
          <div className="progress-track">
            <div className="progress-fill" style={{ width: `${uploadPercent}%` }} />
          </div>
          <p className="muted tiny">Отправка файла на сервер…</p>
        </div>
      )}

      {error && <div className="error">{error}</div>}
      {ok && <div className="ok">{ok}</div>}

      <div className="split">
        <ul className="list">
          {items.length === 0 && <li className="muted">Пока нет загрузок</li>}
          {items.map((item) => (
            <li key={item.id} className="list-row">
              <button
                type="button"
                className={selected === item.id ? 'list-item active' : 'list-item'}
                onClick={() => open(item.id)}
              >
                <strong>{item.originalName}</strong>
                <span>
                  {statusLabel(item.status)} · {formatTime(item.uploadedAt)}
                  {item.draftCount ? ` · draft ${item.draftCount}` : ''}
                </span>
                {(item.status === 'uploaded' || item.status === 'processing') && (
                  <span className="list-busy">
                    <span className="spinner" /> Разбор…
                  </span>
                )}
              </button>
              <button
                type="button"
                className="list-delete"
                title="Удалить"
                onClick={(e) => {
                  e.stopPropagation();
                  onDeleteId(item.id);
                }}
              >
                ×
              </button>
            </li>
          ))}
        </ul>

        <div className="card detail">
          {!detail && !uploading && (
            <p className="muted">Загрузите MP3 или выберите запись слева</p>
          )}
          {detail && (
            <>
              <div className="page-head" style={{ marginBottom: 8 }}>
                <div>
                  <h2 style={{ margin: 0 }}>{detail.originalName}</h2>
                  <p className="muted">
                    {statusLabel(detail.status)}
                    {detail.durationSec ? ` · ~${detail.durationSec}s` : ''}
                    {' · '}
                    {formatTime(detail.uploadedAt)}
                  </p>
                </div>
                <div className="actions">
                  <button type="button" className="secondary" onClick={onReanalyze} disabled={processing}>
                    Ещё раз
                  </button>
                  <button type="button" className="danger" onClick={onDelete}>Удалить</button>
                </div>
              </div>

              {detail.status === 'failed' && detail.error && (
                <div className="error">{detail.error}</div>
              )}

              {processing && (
                <div className="process-panel">
                  <div className="process-row">
                    <span className="spinner lg" />
                    <div>
                      <strong>
                        {detail.status === 'uploaded'
                          ? 'В очереди на разбор'
                          : 'Распознавание и анализ'}
                      </strong>
                      <p className="muted tiny">
                        Транскрипт Vosk → разбор LLM. Страница обновится сама.
                      </p>
                    </div>
                  </div>
                  <div className="progress-track indeterminate">
                    <div className="progress-fill" />
                  </div>
                </div>
              )}

              {detail.transcript && (
                <>
                  <h3>Транскрипт</h3>
                  <p className="transcript-block">{detail.transcript}</p>
                </>
              )}

              {detail.analysis && (
                <>
                  {detail.analysis.summary && (
                    <>
                      <h3>Кратко</h3>
                      <p>{detail.analysis.summary}</p>
                    </>
                  )}
                  <h3>Ошибки</h3>
                  <BulletList items={detail.analysis.mistakes} empty="Не отмечено" />
                  <h3>Удачные ходы</h3>
                  <BulletList items={detail.analysis.wins} empty="Не отмечено" />
                  <h3>Рекомендации</h3>
                  <BulletList items={detail.analysis.recommendations} empty="Не отмечено" />

                  <h3>Черновик плейбука</h3>
                  {draft.length === 0 && <p className="muted">Модель не предложила записей</p>}
                  <ul className="draft-list">
                    {draft.map((entry) => (
                      <li key={entry.id} className="draft-item">
                        <label className="draft-check">
                          <input
                            type="checkbox"
                            checked={!!checked[entry.id]}
                            onChange={(e) =>
                              setChecked((prev) => ({ ...prev, [entry.id]: e.target.checked }))
                            }
                          />
                          <span>
                            <strong>{entry.title}</strong>
                            <span className="muted tiny"> {entry.id} · {entry.type}</span>
                          </span>
                        </label>
                        <div className="muted tiny">keywords: {(entry.keywords || []).join(', ')}</div>
                        <div>tip: {entry.tip}</div>
                        <div>ответ: {entry.response}</div>
                      </li>
                    ))}
                  </ul>
                  {draft.length > 0 && (
                    <button
                      type="button"
                      className="primary"
                      disabled={applying || selectedCount === 0}
                      onClick={onApply}
                    >
                      {applying
                        ? 'Сохраняю…'
                        : `Внести в плейбук (${selectedCount})`}
                    </button>
                  )}
                  {detail.status === 'applied' && (
                    <p className="ok" style={{ marginTop: 10 }}>
                      Уже внесено: {(detail.appliedEntryIds || []).join(', ')}
                    </p>
                  )}
                </>
              )}
            </>
          )}
        </div>
      </div>
    </div>
  );
}

function BulletList({ items, empty }) {
  if (!items || !items.length) return <p className="muted">{empty}</p>;
  return (
    <ul>
      {items.map((item, idx) => (
        <li key={idx}>{item}</li>
      ))}
    </ul>
  );
}
