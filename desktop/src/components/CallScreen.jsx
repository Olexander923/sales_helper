import { useEffect, useState } from 'react';
import { TemplateModal } from './TemplateModal';
import { ClientModal } from './ClientModal';
import { fetchProjects } from '../api/projects';

export function CallScreen({ session }) {
  const {
    online,
    capturing,
    statusMessage,
    errorMessage,
    transcriptLines,
    partialLine,
    tips,
    selectedTip,
    selectedTipId,
    setSelectedTipId,
    elapsedLabel,
    toggleConversation,
    sendSegment,
    wsUrl,
    selectedProject,
    setSelectedProject,
    stage,
    ratings,
    rateTip,
    client,
    setClient,
    crmResults,
    searchClients,
  } = session;

  const [devText, setDevText] = useState('');
  const [modalOpen, setModalOpen] = useState(false);
  const [clientModalOpen, setClientModalOpen] = useState(false);
  const [projects, setProjects] = useState([]);
  const [projectsLoading, setProjectsLoading] = useState(false);
  const [projectsError, setProjectsError] = useState('');

  useEffect(() => {
    if (!modalOpen) {
      return;
    }
    let cancelled = false;
    setProjectsLoading(true);
    setProjectsError('');
    fetchProjects(wsUrl)
      .then((data) => {
        if (!cancelled) {
          setProjects(Array.isArray(data) ? data : []);
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setProjectsError(err.message || 'Не удалось загрузить проекты');
        }
      })
      .finally(() => {
        if (!cancelled) {
          setProjectsLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [modalOpen, wsUrl]);

  const onDevSubmit = (event) => {
    event.preventDefault();
    const text = devText.trim();
    if (!text) {
      return;
    }
    sendSegment('client', text, true);
    setDevText('');
  };

  const onSelectProject = (project) => {
    setSelectedProject(project);
    setModalOpen(false);
  };

  return (
    <div className="call-screen">
      <header className="toolbar">
        <button
          type="button"
          className={`btn-template ${selectedProject ? 'has-project' : ''}`}
          onClick={() => setModalOpen(true)}
          title={selectedProject ? selectedProject.name : 'Выбрать шаблон проекта'}
        >
          {selectedProject ? selectedProject.name : 'Выбрать шаблон'}
        </button>

        <button
          type="button"
          className={`btn-template btn-client ${client ? 'has-project' : ''}`}
          onClick={() => setClientModalOpen(true)}
          title={client ? `Клиент: ${client.name} (нажмите, чтобы сменить)` : 'Выбрать клиента из CRM'}
        >
          {client ? `☎ ${client.name}` : '☎ Клиент'}
        </button>
        {client && (
          <button type="button" className="icon-btn" onClick={() => setClient(null)} title="Убрать клиента">
            ✕
          </button>
        )}

        <div className="toolbar-controls">
          <div className="media-cluster" aria-label="Медиа">
            <button type="button" className="icon-btn" disabled title="Камера (скоро)">
              <CamIcon />
            </button>
            <button
              type="button"
              className={`icon-btn ${capturing ? 'on' : ''}`}
              title={capturing ? 'Захват идёт' : 'Микрофон выкл'}
              disabled
            >
              <MicIcon />
            </button>
            <span className="timer">{elapsedLabel}</span>
          </div>

          <button
            type="button"
            className={`btn-primary ${capturing ? 'recording' : ''}`}
            onClick={toggleConversation}
          >
            <SpeakerIcon />
            {capturing ? 'Стоп' : 'Разговор'}
          </button>

          <button
            type="button"
            className="btn-secondary"
            onClick={toggleConversation}
            title="То же действие, что Разговор"
          >
            <MicIcon />
            Микрофон
          </button>
        </div>
      </header>

      {(errorMessage || (!online && !capturing)) && (
        <div className={`banner ${errorMessage ? 'error' : 'warn'}`}>
          {errorMessage || 'Нет связи с бэкендом — UI можно смотреть, STT/подсказки появятся после подключения'}
        </div>
      )}

      {statusMessage && !errorMessage && <div className="banner info">{statusMessage}</div>}

      <div className="stage-row" aria-label="Этап звонка">
        {STAGES.map((item) => (
          <span key={item.id} className={`stage-chip ${stage === item.id ? 'active' : ''}`}>
            {item.label}
          </span>
        ))}
      </div>

      <section className="transcript-panel">
        <div className="panel-head">Транскрипция</div>
        <div className="transcript-body">
          {transcriptLines.length === 0 && !partialLine ? (
            <p className="muted">Подключитесь для начала транскрипции</p>
          ) : (
            <ul className="transcript-list">
              {transcriptLines.map((line, idx) => (
                <li key={`${idx}-${line.text}`}>
                  <span className={`who ${line.speaker}`}>{line.who}</span>
                  <span>{line.text}</span>
                </li>
              ))}
              {partialLine && (
                <li className="partial">
                  <span className={`who ${partialLine.speaker}`}>{partialLine.who}</span>
                  <span>{partialLine.text}…</span>
                </li>
              )}
            </ul>
          )}
        </div>
      </section>

      <div className="split-panels">
        <section className="side-panel">
          <div className="panel-head">Вопросы клиента и подсказки</div>
          <div className="panel-body">
            {tips.length === 0 ? (
              <p className="muted">Подсказки появятся здесь после реплик клиента</p>
            ) : (
              <ul className="tip-list">
                {tips.map((tip) => (
                  <li key={tip.id}>
                    <button
                      type="button"
                      className={`tip-item ${selectedTipId === tip.id ? 'selected' : ''} ${tip.type} ${tip.draft ? 'draft' : ''}`}
                      onClick={() => setSelectedTipId(tip.id)}
                    >
                      {tip.question && <span className="tip-question">К: {tip.question}</span>}
                      <span className="tip-text">{tip.text}</span>
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </section>

        <section className="side-panel">
          <div className="panel-head">Что сказать</div>
          <div className="panel-body full-answer">
            {selectedTip ? (
              <>
                <div className={`tip-type ${selectedTip.type}`}>{labelForType(selectedTip.type)}</div>
                {selectedTip.question && <p className="full-question">Клиент: {selectedTip.question}</p>}
                <p className="full-reply">
                  {selectedTip.reply || selectedTip.text}
                  {selectedTip.draft ? ' …' : ''}
                </p>
                {selectedTip.reply && <p className="full-hint">Подсказка: {selectedTip.text}</p>}
                {!selectedTip.draft && (
                  <div className="rate-row">
                    <button
                      type="button"
                      className={ratings[selectedTip.id] === 1 ? 'on' : ''}
                      onClick={() => rateTip(selectedTip.id, ratings[selectedTip.id] === 1 ? 0 : 1)}
                      title="Подсказка помогла"
                    >
                      👍
                    </button>
                    <button
                      type="button"
                      className={ratings[selectedTip.id] === -1 ? 'on' : ''}
                      onClick={() => rateTip(selectedTip.id, ratings[selectedTip.id] === -1 ? 0 : -1)}
                      title="Мимо"
                    >
                      👎
                    </button>
                  </div>
                )}
              </>
            ) : (
              <p className="muted">Выберите подсказку слева — здесь будет готовая реплика</p>
            )}
          </div>
        </section>
      </div>

      <form className="dev-row" onSubmit={onDevSubmit} title="Проверка без аудио">
        <input
          value={devText}
          onChange={(e) => setDevText(e.target.value)}
          placeholder="Фраза клиента (тест без микрофона)"
        />
        <button type="submit" className="btn-secondary">
          →
        </button>
      </form>

      <ClientModal
        open={clientModalOpen}
        results={crmResults}
        onSearch={searchClients}
        onSelect={(c) => {
          setClient(c);
          setClientModalOpen(false);
        }}
        onClose={() => setClientModalOpen(false)}
      />

      <TemplateModal
        open={modalOpen}
        projects={projects}
        loading={projectsLoading}
        error={projectsError}
        selectedId={selectedProject?.id}
        onSelect={onSelectProject}
        onClose={() => setModalOpen(false)}
      />
    </div>
  );
}

const STAGES = [
  { id: 'opening', label: 'Знакомство' },
  { id: 'needs', label: 'Потребности' },
  { id: 'presentation', label: 'Презентация' },
  { id: 'objections', label: 'Возражения' },
  { id: 'closing', label: 'Договорённости' },
];

function labelForType(type) {
  if (type === 'objection') return 'Возражение';
  if (type === 'next_step') return 'Следующий шаг';
  if (type === 'warning') return 'Внимание';
  return 'Подсказка';
}

function CamIcon() {
  return (
    <svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true">
      <path
        fill="currentColor"
        d="M17 10.5V7c0-.6-.4-1-1-1H4c-.6 0-1 .4-1 1v10c0 .6.4 1 1 1h12c.6 0 1-.4 1-1v-3.5l4 4v-11l-4 4z"
      />
    </svg>
  );
}

function MicIcon() {
  return (
    <svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true">
      <path
        fill="currentColor"
        d="M12 14a3 3 0 0 0 3-3V5a3 3 0 0 0-6 0v6a3 3 0 0 0 3 3zm5-3a5 5 0 0 1-10 0H5a7 7 0 0 0 6 6.9V21h2v-3.1A7 7 0 0 0 19 11h-2z"
      />
    </svg>
  );
}

function SpeakerIcon() {
  return (
    <svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true">
      <path
        fill="currentColor"
        d="M3 9v6h4l5 5V4L7 9H3zm13.5 3A4.5 4.5 0 0 0 14 8.1v7.8a4.5 4.5 0 0 0 2.5-3.9zM14 3.2v2.1a7 7 0 0 1 0 13.4v2.1a9 9 0 0 0 0-17.6z"
      />
    </svg>
  );
}
