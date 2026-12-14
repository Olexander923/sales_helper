export function TemplateModal({ open, projects, loading, error, selectedId, onSelect, onClose }) {
  if (!open) {
    return null;
  }

  return (
    <div className="modal-backdrop" role="presentation" onClick={onClose}>
      <div
        className="modal-card templates-modal"
        role="dialog"
        aria-modal="true"
        aria-label="Шаблоны проектов"
        onClick={(e) => e.stopPropagation()}
      >
        <header className="modal-head">
          <div className="modal-title-row">
            <span className="modal-icon" aria-hidden="true">
              ▣
            </span>
            <div>
              <h2>Шаблоны проектов</h2>
              <p className="muted">Выберите проект — подсказки будут с его фактами и возражениями</p>
            </div>
          </div>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="Закрыть">
            ✕
          </button>
        </header>

        {loading && <p className="muted modal-status">Загрузка проектов из админки…</p>}
        {error && <div className="banner error">{error}</div>}

        <div className="template-grid">
          {projects.map((project) => (
            <button
              key={project.id}
              type="button"
              className={`template-card ${selectedId === project.id ? 'selected' : ''}`}
              onClick={() => onSelect(project)}
            >
              <div className="template-card-title">
                <span className={`template-badge ${project.mediaType || 'portal'}`} aria-hidden="true">
                  {project.mediaType === 'magazine' ? 'Ж' : 'П'}
                </span>
                <strong>{project.name}</strong>
              </div>
              <div className="template-meta">
                <div>
                  <span className="label">Тип</span>
                  <span>{project.position || (project.mediaType === 'magazine' ? 'Журнал' : 'Портал')}</span>
                </div>
                <div>
                  <span className="label">Формат</span>
                  <span>{project.level || project.mediaType || '—'}</span>
                </div>
                <div>
                  <span className="label">Теги</span>
                  <span>{project.technologies || (project.keywords || []).join(', ') || '—'}</span>
                </div>
                <div>
                  <span className="label">Контекст</span>
                  <span>{project.context || project.summary || 'Нет описания — заполните в админке'}</span>
                </div>
              </div>
            </button>
          ))}
          {!loading && projects.length === 0 && (
            <p className="muted">Нет проектов. Добавьте их в админке → «Наши проекты».</p>
          )}
        </div>

        <footer className="modal-foot">
          <span>Шаблонов: {projects.length}</span>
          <span className="muted">Данные синхронизируются с админкой</span>
        </footer>
      </div>
    </div>
  );
}
