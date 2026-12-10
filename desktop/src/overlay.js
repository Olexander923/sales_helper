const RECONNECT_DELAY_MS = 2000;

const statusEl = document.getElementById('status');
const tipsEl = document.getElementById('tips');
const emptyEl = document.getElementById('empty');
const devForm = document.getElementById('dev');
const devText = document.getElementById('devText');

let socket = null;

function setStatus(online) {
  statusEl.textContent = online ? 'на связи' : 'нет связи';
  statusEl.className = `status ${online ? 'online' : 'offline'}`;
}

function renderTips(tips) {
  tipsEl.replaceChildren(
    ...tips.map((tip) => {
      const li = document.createElement('li');
      li.className = tip.type;
      li.textContent = tip.text;
      return li;
    }),
  );
  emptyEl.hidden = tips.length > 0;
}

function connect() {
  socket = new WebSocket(window.salesHelper.backendWsUrl);
  socket.onopen = () => setStatus(true);
  socket.onclose = () => {
    setStatus(false);
    setTimeout(connect, RECONNECT_DELAY_MS);
  };
  socket.onmessage = (event) => {
    const message = JSON.parse(event.data);
    if (message.type === 'tips' && message.tips.length > 0) {
      renderTips(message.tips);
    }
  };
}

function sendSegment(speaker, text, isFinal = true) {
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({ type: 'segment', speaker, text, final: isFinal }));
  }
}

devForm.addEventListener('submit', (event) => {
  event.preventDefault();
  if (devText.value.trim()) {
    sendSegment('client', devText.value.trim());
    devText.value = '';
  }
});

connect();
