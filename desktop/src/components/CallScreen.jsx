import { useEffect, useState } from 'react';
import { TemplateModal } from './TemplateModal';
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
  } = session;

  const [devText, setDevText] = useState('');
  const [modalOpen, setModalOpen] = useState(false);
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
          <div className="panel-head">Вопросы и ответы</div>
          <div className="panel-body">
            {tips.length === 0 ? (
              <p className="muted">Подсказки появятся здесь после реплик клиента</p>
            ) : (
              <ul className="tip-list">
                {tips.map((tip) => (
                  <li key={tip.id}>
                    <button
                      type="button"
                      className={`tip-item ${selectedTipId === tip.id ? 'selected' : ''} ${tip.type}`}
                      onClick={() => setSelectedTipId(tip.id)}
                    >
                      {tip.text}
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </section>

        <section className="side-panel">
          <div className="panel-head">Полный ответ</div>
          <div className="panel-body full-answer">
            {selectedTip ? (
              <>
                <div className={`tip-type ${selectedTip.type}`}>{labelForType(selectedTip.type)}</div>
                <p>{selectedTip.text}</p>
              </>
            ) : (
              <p className="muted">Выберите подсказку слева для просмотра полного ответа</p>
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
