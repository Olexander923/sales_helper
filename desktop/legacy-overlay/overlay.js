const CHANNEL_MANAGER = 0x01;
const CHANNEL_CLIENT = 0x02;
const RECONNECT_DELAY_MS = 2000;

const statusEl = document.getElementById('status');
const tipsEl = document.getElementById('tips');
const emptyEl = document.getElementById('empty');
const metaEl = document.getElementById('meta');
const devForm = document.getElementById('dev');
const devText = document.getElementById('devText');
const btnCapture = document.getElementById('btnCapture');
const btnStop = document.getElementById('btnStop');

let socket = null;
let micStream = null;
let micContext = null;
let stopLoopbackListener = null;
let capturing = false;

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
  socket.binaryType = 'arraybuffer';
  socket.onopen = () => setStatus(true);
  socket.onclose = () => {
    setStatus(false);
    setTimeout(connect, RECONNECT_DELAY_MS);
  };
  socket.onmessage = (event) => {
    if (typeof event.data !== 'string') {
      return;
    }
    const message = JSON.parse(event.data);
    if (message.type === 'tips' && message.tips.length > 0) {
      renderTips(message.tips);
      metaEl.textContent = `tips ${message.source} · ${message.latencyMs} ms`;
    } else if (message.type === 'transcript') {
      const who = message.speaker === 'manager' ? 'М' : 'К';
      const lat = message.sttLatencyMs != null ? ` · stt ${message.sttLatencyMs} ms` : '';
      metaEl.textContent = `${who}: ${message.text}${message.final ? '' : '…'}${lat}`;
    } else if (message.type === 'error') {
      metaEl.textContent = message.message || message.code;
    }
  };
}

function sendSegment(speaker, text, isFinal = true) {
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({ type: 'segment', speaker, text, final: isFinal }));
  }
}

function sendPcm(channel, pcmBuffer) {
  if (!socket || socket.readyState !== WebSocket.OPEN) {
    return;
  }
  const pcm = pcmBuffer instanceof ArrayBuffer ? new Uint8Array(pcmBuffer) : new Uint8Array(pcmBuffer.buffer, pcmBuffer.byteOffset, pcmBuffer.byteLength);
  const frame = new Uint8Array(1 + pcm.byteLength);
  frame[0] = channel;
  frame.set(pcm, 1);
  socket.send(frame.buffer);
}

async function startMic() {
  micStream = await navigator.mediaDevices.getUserMedia({
    audio: {
      channelCount: 1,
      echoCancellation: true,
      noiseSuppression: true,
      autoGainControl: true,
    },
  });
  micContext = new AudioContext();
  await micContext.audioWorklet.addModule('./audio/pcm-worklet.js');
  const source = micContext.createMediaStreamSource(micStream);
  const node = new AudioWorkletNode(micContext, 'pcm-capture-processor', {
    processorOptions: { sampleRate: 16000 },
  });
  node.port.onmessage = (event) => sendPcm(CHANNEL_MANAGER, event.data);
  source.connect(node);
}

async function startCapture() {
  if (capturing) {
    return;
  }
  capturing = true;
  metaEl.textContent = 'запуск захвата…';
  try {
    await startMic();
    const loopback = await window.salesHelper.startLoopback();
    if (loopback.ok) {
      stopLoopbackListener = window.salesHelper.onLoopbackPcm((chunk) => sendPcm(CHANNEL_CLIENT, chunk));
      window.salesHelper.onLoopbackError((message) => {
        metaEl.textContent = `loopback: ${message}`;
      });
      metaEl.textContent = 'mic + WASAPI loopback';
    } else {
      metaEl.textContent = `mic ok · loopback: ${loopback.reason || 'off'} (поставьте Zoiper на Windows + ffmpeg)`;
    }
  } catch (err) {
    capturing = false;
    metaEl.textContent = `захват: ${err.message || err}`;
  }
}

async function stopCapture() {
  capturing = false;
  if (stopLoopbackListener) {
    stopLoopbackListener();
    stopLoopbackListener = null;
  }
  await window.salesHelper.stopLoopback();
  if (micStream) {
    micStream.getTracks().forEach((track) => track.stop());
    micStream = null;
  }
  if (micContext) {
    await micContext.close();
    micContext = null;
  }
  metaEl.textContent = 'захват остановлен';
}

devForm.addEventListener('submit', (event) => {
  event.preventDefault();
  if (devText.value.trim()) {
    sendSegment('client', devText.value.trim());
    devText.value = '';
  }
});

btnCapture.addEventListener('click', () => startCapture());
btnStop.addEventListener('click', () => stopCapture());

connect();
