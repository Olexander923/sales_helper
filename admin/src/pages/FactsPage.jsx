import { useEffect, useMemo, useRef, useState } from 'react';
import { api, uploadAttachment } from '../api';

const EMPTY_LINKS = {
  website: '',
  mediakit: '',
  pdf: '',
  other: [],
};

const EMPTY_CARD = {
  id: '',
  name: '',
  mediaType: 'magazine',
  keywords: [],
  summary: '',
  links: { ...EMPTY_LINKS },
  attachments: [],
  facts: {},
  rawText: '',
};

const KIND = {
  competitors: {
    key: 'competitors',
    title: 'Конкуренты',
    subtitle:
      'Журнал или отраслевой портал: ссылки (сайт, медиакит, PDF), файлы и факты по критериям для рекламодателя.',
    emptyName: 'Новый конкурент',
    idPrefix: 'comp',
  },
  ourProjects: {
    key: 'ourProjects',
    title: 'Наши проекты',
    subtitle:
      'Те же критерии, что у конкурентов — ими агент подтверждает ответы на возражения.',
    emptyName: 'Новый проект',
    idPrefix: 'ours',
  },
};

function ensureLinks(links) {
  return {
    website: links?.website || '',
    mediakit: links?.mediakit || '',
    pdf: links?.pdf || '',
    other: Array.isArray(links?.other) ? links.other.map((x) => ({ ...x })) : [],
  };
}

function criteriaForType(doc, mediaType) {
  const group = doc?.criteriaByType?.[mediaType];
  if (Array.isArray(group) && group.length) return group;
  return [];
}

function ensureFactsMap(criterionList, facts) {
  const next = {};
  for (const item of criterionList || []) {
    const key = item.key || item;
    next[key] = (facts && facts[key]) || '';
  }
  if (facts) {
    for (const [key, value] of Object.entries(facts)) {
      if (!(key in next)) next[key] = value || '';
    }
  }
  return next;
}

function normalizeCard(card, doc) {
  const mediaType = card.mediaType === 'portal' ? 'portal' : 'magazine';
  const criteria = criteriaForType(doc, mediaType);
  return {
    ...EMPTY_CARD,
    ...card,
    mediaType,
    keywords: [...(card.keywords || [])],
    links: ensureLinks(card.links),
    attachments: [...(card.attachments || [])],
    facts: ensureFactsMap(criteria, card.facts),
  };
}

export function FactsPage({ kind }) {
  const meta = KIND[kind];
  const textFileRef = useRef(null);
  const binFileRef = useRef(null);
  const [doc, setDoc] = useState(null);
  const [selected, setSelected] = useState(null);
  const [draft, setDraft] = useState(EMPTY_CARD);
  const [status, setStatus] = useState('');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [uploading, setUploading] = useState(false);
  const [analyzing, setAnalyzing] = useState(false);

  const cards = doc?.[meta.key] || [];
  const activeCriteria = useMemo(
    () => criteriaForType(doc, draft.mediaType || 'magazine'),
    [doc, draft.mediaType],
  );

  const load = () => {
    setLoading(true);
    setError('');
    api('/market-facts')
      .then((data) => {
        setDoc(data);
        const list = data[meta.key] || [];
        if (list.length) {
          const first = normalizeCard(list[0], data);
          setSelected(first.id);
          setDraft(first);
        } else {
          setSelected(null);
          setDraft({
            ...EMPTY_CARD,
            facts: ensureFactsMap(criteriaForType(data, 'magazine'), {}),
          });
        }
      })
      .catch((err) => setError(err.message))
      .finally(() => setLoading(false));
  };

  useEffect(load, [kind]);

  const select = (card) => {
    setSelected(card.id);
    setDraft(normalizeCard(card, doc));
    setStatus('');
  };

  const setMediaType = (mediaType) => {
    const criteria = criteriaForType(doc, mediaType);
    setDraft((prev) => ({
      ...prev,
      mediaType,
      facts: ensureFactsMap(criteria, prev.facts),
    }));
  };

  const addNew = () => {
    const id = `${meta.idPrefix}-${Date.now()}`;
    const card = {
      ...EMPTY_CARD,
      id,
      name: meta.emptyName,
      links: { ...EMPTY_LINKS },
      facts: ensureFactsMap(criteriaForType(doc, 'magazine'), {}),
    };
    setSelected(id);
    setDraft(card);
    setStatus('');
  };

  const saveAll = async () => {
    if (!doc) return;
    setError('');
    setStatus('сохранение…');
    const others = cards.filter((c) => c.id !== selected && c.id !== draft.id);
    const nextCard = {
      ...draft,
      name: (draft.name || '').trim(),
      mediaType: draft.mediaType === 'portal' ? 'portal' : 'magazine',
      keywords: (draft.keywords || []).map((k) => k.trim()).filter(Boolean),
      summary: draft.summary || '',
      links: ensureLinks(draft.links),
      attachments: draft.attachments || [],
      facts: ensureFactsMap(activeCriteria, draft.facts),
      rawText: draft.rawText || '',
    };
    if (!nextCard.name) {
      setError('Укажите название');
      setStatus('');
      return;
    }
    const next = {
      ...doc,
      [meta.key]: [...others, nextCard],
    };
    try {
      const saved = await api('/market-facts', {
        method: 'PUT',
        body: JSON.stringify(next),
      });
      setDoc(saved);
      setSelected(nextCard.id);
      setDraft(normalizeCard(nextCard, saved));
      setStatus('сохранено (ссылки и критерии — отдельно от плейбука)');
    } catch (err) {
      setError(err.message);
      setStatus('');
    }
  };

  const remove = async () => {
    if (!doc || !selected) return;
    if (!window.confirm(`Удалить «${draft.name || selected}»?`)) return;
    const next = {
      ...doc,
      [meta.key]: cards.filter((c) => c.id !== selected),
    };
    try {
      const saved = await api('/market-facts', {
        method: 'PUT',
        body: JSON.stringify(next),
      });
      setDoc(saved);
      const list = saved[meta.key] || [];
      if (list[0]) {
        select(list[0]);
      } else {
        setSelected(null);
        setDraft({
          ...EMPTY_CARD,
          facts: ensureFactsMap(criteriaForType(saved, 'magazine'), {}),
        });
      }
      setStatus('удалено');
    } catch (err) {
      setError(err.message);
    }
  };

  const onTextFile = async (event) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    try {
      const text = await file.text();
      setDraft((prev) => ({
        ...prev,
        rawText: prev.rawText
          ? `${prev.rawText.trim()}\n\n--- ${file.name} ---\n${text}`
          : text,
      }));
      setStatus(`текст из «${file.name}» добавлен в dump`);
    } catch (err) {
      setError(err.message || 'Не удалось прочитать файл');
    }
  };

  const onBinaryFile = async (event) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    if (!draft.id) {
      setError('Сначала сохраните карточку с ID, затем загрузите файл');
      return;
    }
    setUploading(true);
    setError('');
    try {
      const attachment = await uploadAttachment(draft.id, file);
      setDraft((prev) => ({
        ...prev,
        attachments: [...(prev.attachments || []), attachment],
      }));
      setStatus(`файл «${file.name}» загружен — нажмите «Сохранить», чтобы закрепить в карточке`);
    } catch (err) {
      setError(err.message || 'Не удалось загрузить файл');
    } finally {
      setUploading(false);
    }
  };

  const removeAttachment = (id) => {
    setDraft((prev) => ({
      ...prev,
      attachments: (prev.attachments || []).filter((a) => a.id !== id),
    }));
  };

  const updateLink = (field, value) => {
    setDraft((prev) => ({
      ...prev,
      links: { ...ensureLinks(prev.links), [field]: value },
    }));
  };

  const addOtherLink = () => {
    setDraft((prev) => ({
      ...prev,
      links: {
        ...ensureLinks(prev.links),
        other: [...ensureLinks(prev.links).other, { label: '', url: '' }],
      },
    }));
  };

  const updateOtherLink = (index, field, value) => {
    setDraft((prev) => {
      const links = ensureLinks(prev.links);
      const other = links.other.map((item, i) => (i === index ? { ...item, [field]: value } : item));
      return { ...prev, links: { ...links, other } };
    });
  };

  const removeOtherLink = (index) => {
    setDraft((prev) => {
      const links = ensureLinks(prev.links);
      return {
        ...prev,
        links: { ...links, other: links.other.filter((_, i) => i !== index) },
      };
    });
  };

  const analyze = async () => {
    setError('');
    setAnalyzing(true);
    setStatus('анализ источников… (ссылки, файлы, dump → критерии)');
    try {
      const result = await api('/market-facts/analyze', {
        method: 'POST',
        body: JSON.stringify({
          name: draft.name,
          mediaType: draft.mediaType === 'portal' ? 'portal' : 'magazine',
          cardId: draft.id,
          links: ensureLinks(draft.links),
          attachments: draft.attachments || [],
          rawText: draft.rawText || '',
        }),
      });
      const criteria = criteriaForType(doc, draft.mediaType === 'portal' ? 'portal' : 'magazine');
      setDraft((prev) => ({
        ...prev,
        summary: result.summary || prev.summary,
        keywords: (result.keywords && result.keywords.length)
          ? result.keywords
          : prev.keywords,
        facts: ensureFactsMap(criteria, {
          ...(prev.facts || {}),
          ...(result.facts || {}),
        }),
      }));
      const used = (result.sourcesUsed || []).join(', ') || '—';
      const warns = (result.warnings || []).length
        ? ` Предупреждения: ${result.warnings.join('; ')}`
        : '';
      setStatus(`поля заполнены из: ${used}.${warns} Проверьте и нажмите «Сохранить».`);
    } catch (err) {
      setError(err.message || 'Анализ не удался');
      setStatus('');
    } finally {
      setAnalyzing(false);
    }
  };

  if (loading) return <p className="muted">Загрузка фактов…</p>;

  return (
    <div className="page">
      <header className="page-head">
        <div>
          <h1>{meta.title}</h1>
          <p className="muted">{meta.subtitle}</p>
        </div>
        <div className="actions">
          <button type="button" className="secondary" onClick={addNew}>+ Карточка</button>
          <button
            type="button"
            className="secondary"
            disabled={analyzing}
            onClick={analyze}
            title="Скачать текст по ссылкам/файлам и заполнить критерии через LLM"
          >
            {analyzing ? 'Анализ…' : 'Анализировать'}
          </button>
          <button type="button" className="primary" onClick={saveAll} disabled={analyzing}>
            Сохранить
          </button>
        </div>
      </header>
      {error && <div className="error">{error}</div>}
      {status && <div className="ok">{status}</div>}
      <div className="split">
        <ul className="list">
          {cards.map((card) => (
            <li key={card.id}>
              <button
                type="button"
                className={selected === card.id ? 'list-item active' : 'list-item'}
                onClick={() => select(card)}
              >
                <strong>{card.name || card.id}</strong>
                <span>
                  {card.mediaType === 'portal' ? 'портал' : 'журнал'}
                  {(card.links?.website || card.links?.mediakit) ? ' · есть ссылки' : ''}
                </span>
              </button>
            </li>
          ))}
          {!cards.length && (
            <li className="muted" style={{ padding: 8 }}>Пока пусто — добавьте карточку</li>
          )}
        </ul>
        <div className="editor card">
          <label>
            Название
            <input
              value={draft.name}
              onChange={(e) => setDraft({ ...draft, name: e.target.value })}
              placeholder="Как в разговоре / в списке"
            />
          </label>
          <div className="row-2">
            <label>
              Тип носителя
              <select
                value={draft.mediaType || 'magazine'}
                onChange={(e) => setMediaType(e.target.value)}
              >
                <option value="magazine">Журнал / печатное издание</option>
                <option value="portal">Отраслевой портал / сайт</option>
              </select>
            </label>
            <label>
              ID
              <input value={draft.id} onChange={(e) => setDraft({ ...draft, id: e.target.value })} />
            </label>
          </div>
          <label>
            Ключевые слова (через запятую)
            <input
              value={(draft.keywords || []).join(', ')}
              onChange={(e) => setDraft({
                ...draft,
                keywords: e.target.value.split(',').map((s) => s.trim()).filter(Boolean),
              })}
              placeholder="регион, тираж, аудитория"
            />
          </label>
          <label>
            Краткое summary (для промпта)
            <textarea
              rows={2}
              value={draft.summary || ''}
              onChange={(e) => setDraft({ ...draft, summary: e.target.value })}
            />
          </label>

          <div className="facts-grid">
            <div className="facts-label">Источники: ссылки</div>
            <p className="muted tiny">
              Укажите сайт / медиакит / PDF (и при необходимости файлы или dump), затем нажмите
              «Анализировать» — поля критериев заполнятся автоматически. После проверки — «Сохранить».
            </p>
            <label>
              Сайт
              <input
                value={draft.links?.website || ''}
                onChange={(e) => updateLink('website', e.target.value)}
                placeholder="https://…"
              />
            </label>
            <label>
              Медиакит
              <input
                value={draft.links?.mediakit || ''}
                onChange={(e) => updateLink('mediakit', e.target.value)}
                placeholder="https://…/mediakit.pdf"
              />
            </label>
            <label>
              PDF журнала / выпуск (ссылка)
              <input
                value={draft.links?.pdf || ''}
                onChange={(e) => updateLink('pdf', e.target.value)}
                placeholder="https://…/issue.pdf"
              />
            </label>
            {(draft.links?.other || []).map((item, index) => (
              <div className="row-2" key={`other-${index}`}>
                <label>
                  Подпись ссылки
                  <input
                    value={item.label || ''}
                    onChange={(e) => updateOtherLink(index, 'label', e.target.value)}
                    placeholder="LiveInternet / SimilarWeb"
                  />
                </label>
                <label>
                  URL
                  <div className="inline-field">
                    <input
                      value={item.url || ''}
                      onChange={(e) => updateOtherLink(index, 'url', e.target.value)}
                      placeholder="https://…"
                    />
                    <button type="button" className="danger" onClick={() => removeOtherLink(index)}>
                      ×
                    </button>
                  </div>
                </label>
              </div>
            ))}
            <button type="button" className="secondary" onClick={addOtherLink}>
              + Ещё ссылка
            </button>
          </div>

          <div className="facts-grid">
            <div className="facts-label">Вложения (PDF / файлы)</div>
            <ul className="attach-list">
              {(draft.attachments || []).map((a) => (
                <li key={a.id}>
                  <span>{a.name}</span>
                  <span className="muted tiny">
                    {a.contentType || 'file'} · {Math.round((a.sizeBytes || 0) / 1024)} КБ
                  </span>
                  <button type="button" className="danger" onClick={() => removeAttachment(a.id)}>
                    Убрать
                  </button>
                </li>
              ))}
              {!draft.attachments?.length && (
                <li className="muted">Пока нет файлов</li>
              )}
            </ul>
            <div className="actions">
              <button
                type="button"
                className="secondary"
                disabled={uploading || !draft.id}
                onClick={() => binFileRef.current?.click()}
              >
                {uploading ? 'Загрузка…' : 'Загрузить PDF / файл'}
              </button>
              <input
                ref={binFileRef}
                type="file"
                accept=".pdf,.doc,.docx,.ppt,.pptx,.xls,.xlsx,application/pdf"
                hidden
                onChange={onBinaryFile}
              />
            </div>
          </div>

          <div className="facts-grid">
            <div className="facts-label">
              Факты по критериям
              {' · '}
              {draft.mediaType === 'portal' ? 'портал' : 'журнал'}
            </div>
            <div className="actions">
              <button
                type="button"
                className="primary"
                disabled={analyzing}
                onClick={analyze}
              >
                {analyzing ? 'Парсинг и анализ…' : 'Заполнить критерии из источников'}
              </button>
            </div>
            {activeCriteria.map((item) => (
              <label key={item.key}>
                {item.label || item.key}
                <textarea
                  rows={2}
                  value={(draft.facts && draft.facts[item.key]) || ''}
                  onChange={(e) => setDraft({
                    ...draft,
                    facts: { ...(draft.facts || {}), [item.key]: e.target.value },
                  })}
                />
              </label>
            ))}
          </div>

          <label>
            Полная информация (dump / текст медиакита)
            <textarea
              rows={8}
              className="raw-dump"
              value={draft.rawText || ''}
              onChange={(e) => setDraft({ ...draft, rawText: e.target.value })}
              placeholder="Вставьте текст медиакита, выдержки со сайта или статистику…"
            />
          </label>
          <div className="actions">
            <button type="button" className="secondary" onClick={() => textFileRef.current?.click()}>
              Загрузить .txt / .md
            </button>
            <input
              ref={textFileRef}
              type="file"
              accept=".txt,.md,.csv,.json,text/plain"
              hidden
              onChange={onTextFile}
            />
            <button type="button" className="danger" onClick={remove} disabled={!selected}>
              Удалить карточку
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
