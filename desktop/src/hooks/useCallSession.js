import { useCallback, useEffect, useRef, useState } from 'react';

const CHANNEL_MANAGER = 0x01;
const CHANNEL_CLIENT = 0x02;
const RECONNECT_DELAY_MS = 2000;
const MAX_TIPS = 30;

function api() {
  return typeof window !== 'undefined' ? window.salesHelper : null;
}

function formatElapsed(seconds) {
  const m = Math.floor(seconds / 60);
  const s = seconds % 60;
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
}

export function useCallSession() {
  const [online, setOnline] = useState(false);
  const [capturing, setCapturing] = useState(false);
  const [statusMessage, setStatusMessage] = useState('');
  const [errorMessage, setErrorMessage] = useState('');
  const [transcriptLines, setTranscriptLines] = useState([]);
  const [partialLine, setPartialLine] = useState(null);
  const [tips, setTips] = useState([]);
  const [selectedTipId, setSelectedTipId] = useState(null);
  const [stage, setStage] = useState('');
  const [ratings, setRatings] = useState({});
  const [elapsedSec, setElapsedSec] = useState(0);
  const [wsUrl, setWsUrl] = useState(
    () => api()?.backendWsUrl || 'ws://176.108.247.210/ws/call'
  );
  const [selectedProject, setSelectedProjectState] = useState(null);
  const [client, setClientState] = useState(null);
  const [crmResults, setCrmResults] = useState({ enabled: true, items: [], loading: false });
  const clientRef = useRef(null);

  const socketRef = useRef(null);
  const selectedProjectRef = useRef(null);
  const micStreamRef = useRef(null);
  const clientStreamRef = useRef(null);
  const micContextRef = useRef(null);
  const stopLoopbackRef = useRef(null);
  const capturingRef = useRef(false);
  const tipIdRef = useRef(0);
  const timerRef = useRef(null);
  const reconnectTimerRef = useRef(null);

  const selectedTip = tips.find((t) => t.id === selectedTipId) || tips[0] || null;

  useEffect(() => {
    const helper = api();
    if (helper?.getConfig) {
      helper.getConfig().then((cfg) => {
        if (cfg?.backendWsUrl) {
          setWsUrl(cfg.backendWsUrl);
        }
      });
    }
  }, []);

  const sendPcm = useCallback((channel, pcmBuffer) => {
    const socket = socketRef.current;
    if (!socket || socket.readyState !== WebSocket.OPEN) {
      return;
    }
    const pcm =
      pcmBuffer instanceof ArrayBuffer
        ? new Uint8Array(pcmBuffer)
        : new Uint8Array(pcmBuffer.buffer, pcmBuffer.byteOffset, pcmBuffer.byteLength);
    const frame = new Uint8Array(1 + pcm.byteLength);
    frame[0] = channel;
    frame.set(pcm, 1);
    socket.send(frame.buffer);
  }, []);

  const sendSegment = useCallback((speaker, text, isFinal = true) => {
    const socket = socketRef.current;
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({ type: 'segment', speaker, text, final: isFinal }));
    }
  }, []);

  const rateTip = useCallback((tipId, value) => {
    setRatings((prev) => ({ ...prev, [tipId]: value }));
    const socket = socketRef.current;
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({ type: 'feedback', tipId, value }));
    }
  }, []);

  const searchClients = useCallback((q) => {
    const socket = socketRef.current;
    if (socket && socket.readyState === WebSocket.OPEN) {
      setCrmResults((prev) => ({ ...prev, loading: true }));
      socket.send(JSON.stringify({ type: 'crm_search', q }));
    }
  }, []);

  const setClient = useCallback((company) => {
    clientRef.current = company;
    setClientState(company);
    const socket = socketRef.current;
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({ type: 'set_client', companyId: company?.id || null }));
    }
  }, []);

  const sendProjectSelection = useCallback((project) => {
    const socket = socketRef.current;
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({
        type: 'set_project',
        projectId: project?.id || null,
      }));
    }
  }, []);

  const setSelectedProject = useCallback((project) => {
    selectedProjectRef.current = project;
    setSelectedProjectState(project);
    sendProjectSelection(project);
    if (project) {
      setStatusMessage(`Шаблон: ${project.name}`);
    }
  }, [sendProjectSelection]);

  useEffect(() => {
    let cancelled = false;

    function connect() {
      if (cancelled) {
        return;
      }
      const url = api()?.backendWsUrl || wsUrl;
      const socket = new WebSocket(url);
      socket.binaryType = 'arraybuffer';
      socketRef.current = socket;

      socket.onopen = () => {
        if (!cancelled) {
          setOnline(true);
          setErrorMessage('');
          if (selectedProjectRef.current) {
            sendProjectSelection(selectedProjectRef.current);
          }
          if (clientRef.current) {
            socket.send(JSON.stringify({ type: 'set_client', companyId: clientRef.current.id }));
          }
        }
      };
      socket.onclose = () => {
        if (cancelled) {
          return;
        }
        setOnline(false);
        reconnectTimerRef.current = setTimeout(connect, RECONNECT_DELAY_MS);
      };
      socket.onerror = () => {
        if (!cancelled) {
          setErrorMessage('Ошибка: WebSocket / API');
        }
      };
      socket.onmessage = (event) => {
        if (typeof event.data !== 'string') {
          return;
        }
        let message;
        try {
          message = JSON.parse(event.data);
        } catch {
          return;
        }
        if ((message.type === 'tips' || message.type === 'tips_partial') && Array.isArray(message.tips)) {
          const isDraft = message.type === 'tips_partial';
          const runId = message.runId ?? `r${Date.now()}`;
          const mapped = message.tips.map((tip, idx) => ({
            id: tip.id || `${runId}-${idx}`,
            runId,
            type: tip.type || 'tip',
            text: tip.text || '',
            reply: tip.reply || '',
            question: message.question || '',
            source: message.source,
            latencyMs: message.latencyMs,
            draft: isDraft,
          }));
          // Newest run first; a run is replaced in place while it streams in. An empty final drops the draft.
          setTips((prev) => [...mapped, ...prev.filter((t) => t.runId !== runId)].slice(0, MAX_TIPS));
          if (mapped.length > 0) {
            setSelectedTipId(mapped[0].id);
          }
          if (message.stage) {
            setStage(message.stage);
          }
          if (!isDraft) {
            setStatusMessage(`tips ${message.source || ''} · ${message.latencyMs ?? '—'} ms`);
          }
        } else if (message.type === 'crm_results') {
          setCrmResults({ enabled: message.enabled !== false, items: message.items || [], loading: false });
        } else if (message.type === 'client') {
          // Server-confirmed card (with contacts / deals) replaces the lightweight search hit.
          if (message.client && message.client.id && clientRef.current?.id === message.client.id) {
            clientRef.current = message.client;
            setClientState(message.client);
          }
        } else if (message.type === 'stage') {
          setStage(message.stage || '');
        } else if (message.type === 'transcript') {
          const who = message.speaker === 'manager' ? 'М' : 'К';
          const line = {
            speaker: message.speaker,
            who,
            text: message.text,
            final: Boolean(message.final),
            sttLatencyMs: message.sttLatencyMs,
          };
          if (message.final) {
            setPartialLine(null);
            setTranscriptLines((prev) => [...prev, line].slice(-80));
          } else {
            setPartialLine(line);
          }
          const lat = message.sttLatencyMs != null ? ` · stt ${message.sttLatencyMs} ms` : '';
          setStatusMessage(`${who}: ${message.text}${message.final ? '' : '…'}${lat}`);
        } else if (message.type === 'error') {
          setErrorMessage(message.message || message.code || 'Ошибка API');
        }
      };
    }

    connect();

    return () => {
      cancelled = true;
      if (reconnectTimerRef.current) {
        clearTimeout(reconnectTimerRef.current);
      }
      if (socketRef.current) {
        socketRef.current.onclose = null;
        socketRef.current.close();
        socketRef.current = null;
      }
    };
  }, [wsUrl, sendProjectSelection]);

  const ensureAudioContext = useCallback(async () => {
    if (micContextRef.current) {
      return micContextRef.current;
    }
    const ctx = new AudioContext();
    micContextRef.current = ctx;
    const workletUrl = new URL('pcm-worklet.js', window.location.href).href;
    await ctx.audioWorklet.addModule(workletUrl);
    return ctx;
  }, []);

  const startMic = useCallback(async () => {
    const stream = await navigator.mediaDevices.getUserMedia({
      audio: {
        channelCount: 1,
        echoCancellation: true,
        noiseSuppression: true,
        autoGainControl: true,
      },
    });
    micStreamRef.current = stream;
    const ctx = await ensureAudioContext();
    const source = ctx.createMediaStreamSource(stream);
    const node = new AudioWorkletNode(ctx, 'pcm-capture-processor', {
      processorOptions: { sampleRate: 16000 },
    });
    node.port.onmessage = (event) => sendPcm(CHANNEL_MANAGER, event.data);
    source.connect(node);
  }, [ensureAudioContext, sendPcm]);

  /**
   * Client channel = system playback (softphone) via Electron native loopback.
   * No ffmpeg — upstream Windows builds do not ship wasapi indev.
   */
  const startClientLoopback = useCallback(async () => {
    const attempts = [
      { video: true, audio: true },
      {
        video: true,
        audio: { echoCancellation: false, noiseSuppression: false, autoGainControl: false },
      },
      { video: { width: 1, height: 1 }, audio: true },
    ];
    let stream = null;
    let lastErr = null;
    for (const constraints of attempts) {
      try {
        stream = await navigator.mediaDevices.getDisplayMedia(constraints);
        break;
      } catch (err) {
        lastErr = err;
        if (err?.name === 'NotAllowedError') {
          throw err;
        }
      }
    }
    if (!stream) {
      throw lastErr || new Error('getDisplayMedia failed');
    }
    stream.getVideoTracks().forEach((track) => track.stop());
    if (!stream.getAudioTracks().length) {
      stream.getTracks().forEach((track) => track.stop());
      throw new Error('Системный звук недоступен (loopback)');
    }
    clientStreamRef.current = stream;
    const ctx = await ensureAudioContext();
    const source = ctx.createMediaStreamSource(stream);
    const node = new AudioWorkletNode(ctx, 'pcm-capture-processor', {
      processorOptions: { sampleRate: 16000 },
    });
    node.port.onmessage = (event) => sendPcm(CHANNEL_CLIENT, event.data);
    source.connect(node);
  }, [ensureAudioContext, sendPcm]);

  const stopCapture = useCallback(async () => {
    const wasCapturing = capturingRef.current;
    capturingRef.current = false;
    setCapturing(false);
    if (timerRef.current) {
      clearInterval(timerRef.current);
      timerRef.current = null;
    }
    if (stopLoopbackRef.current) {
      stopLoopbackRef.current();
      stopLoopbackRef.current = null;
    }
    const helper = api();
    if (helper?.stopLoopback) {
      await helper.stopLoopback();
    }
    if (clientStreamRef.current) {
      clientStreamRef.current.getTracks().forEach((track) => track.stop());
      clientStreamRef.current = null;
    }
    if (micStreamRef.current) {
      micStreamRef.current.getTracks().forEach((track) => track.stop());
      micStreamRef.current = null;
    }
    if (micContextRef.current) {
      await micContextRef.current.close();
      micContextRef.current = null;
    }
    // The socket outlives a call: tell the backend the call is over so it saves the log
    // and starts the next call with a clean transcript / tip history.
    const socket = socketRef.current;
    if (wasCapturing && socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({ type: 'end_call' }));
    }
    if (wasCapturing) {
      // One client per call: the next call starts without a CRM card.
      clientRef.current = null;
      setClientState(null);
    }
    setStatusMessage('звонок завершён');
  }, []);

  const startCapture = useCallback(async () => {
    if (capturingRef.current) {
      return;
    }
    capturingRef.current = true;
    setCapturing(true);
    setElapsedSec(0);
    setErrorMessage('');
    setTranscriptLines([]);
    setPartialLine(null);
    setTips([]);
    setSelectedTipId(null);
    setStage('');
    setRatings({});
    setStatusMessage('запуск захвата…');
    timerRef.current = setInterval(() => {
      setElapsedSec((s) => s + 1);
    }, 1000);

    try {
      await startMic();
      setStatusMessage('mic ok · подключаю звук звонилки…');
      await startClientLoopback();
      setStatusMessage('mic + системный loopback');
    } catch (err) {
      capturingRef.current = false;
      setCapturing(false);
      if (timerRef.current) {
        clearInterval(timerRef.current);
        timerRef.current = null;
      }
      setErrorMessage(`захват: ${err.message || err}`);
      setStatusMessage('');
    }
  }, [startClientLoopback, startMic]);

  const toggleConversation = useCallback(async () => {
    if (capturingRef.current) {
      await stopCapture();
    } else {
      await startCapture();
    }
  }, [startCapture, stopCapture]);

  useEffect(() => () => {
    stopCapture();
  }, [stopCapture]);

  // Mirror the latest run to the always-on-top overlay window.
  useEffect(() => {
    const helper = api();
    if (!helper?.overlayState) {
      return;
    }
    const latestRun = tips.length ? tips[0].runId : null;
    const latest = tips.filter((t) => t.runId === latestRun);
    helper.overlayState({
      capturing,
      stage,
      question: latest[0]?.question || '',
      tips: latest.map((t) => ({
        id: t.id, type: t.type, text: t.text, reply: t.reply, draft: Boolean(t.draft),
      })),
    });
  }, [tips, stage, capturing]);

  useEffect(() => {
    api()?.setOverlayVisible?.(capturing);
  }, [capturing]);

  useEffect(() => {
    const helper = api();
    if (!helper?.onOverlayRate) {
      return undefined;
    }
    return helper.onOverlayRate(({ tipId, value }) => rateTip(tipId, value));
  }, [rateTip]);

  return {
    online,
    stage,
    ratings,
    rateTip,
    capturing,
    statusMessage,
    errorMessage,
    transcriptLines,
    partialLine,
    tips,
    selectedTip,
    selectedTipId,
    setSelectedTipId,
    elapsedLabel: formatElapsed(elapsedSec),
    wsUrl,
    selectedProject,
    setSelectedProject,
    client,
    setClient,
    crmResults,
    searchClients,
    toggleConversation,
    sendSegment,
    stopCapture,
  };
}
