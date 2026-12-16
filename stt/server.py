"""
GigaAM streaming-ish STT sidecar.

WebSocket /stt: client sends binary PCM s16le 16 kHz mono; server answers JSON
  {"type":"partial"|"final","text":"..."}
GigaAM is an offline model, so: Silero VAD cuts speech into utterances, a final is decoded when
the pause is detected, and partials are produced by re-decoding the utterance so far every ~1 s.
"""
import asyncio
import glob
import json
import logging
import os
import threading
import time

import numpy as np
import sherpa_onnx
import websockets

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
log = logging.getLogger("stt")

SR = 16000
WINDOW = 512
GIGAAM_DIR = os.environ.get("GIGAAM_DIR", "/models/gigaam")
VAD_MODEL = os.environ.get("VAD_MODEL", "/models/silero_vad.onnx")
THREADS = int(os.environ.get("STT_THREADS", "3"))
PARTIAL_EVERY_S = float(os.environ.get("PARTIAL_EVERY_S", "1.0"))
PARTIAL_MIN_S = 0.8
PARTIAL_MAX_S = 10.0
MIN_SILENCE_S = float(os.environ.get("MIN_SILENCE_S", "0.55"))
MAX_SPEECH_S = float(os.environ.get("MAX_SPEECH_S", "14"))

decode_lock = threading.Lock()


def build_recognizer():
    def pick(*patterns):
        for p in patterns:
            found = sorted(glob.glob(os.path.join(GIGAAM_DIR, p)))
            if found:
                return found[0]
        raise FileNotFoundError(f"{patterns} not in {GIGAAM_DIR}")

    tokens = pick("tokens.txt")
    if glob.glob(os.path.join(GIGAAM_DIR, "joiner*.onnx")):
        return sherpa_onnx.OfflineRecognizer.from_transducer(
            encoder=pick("encoder*.int8.onnx", "encoder*.onnx"),
            decoder=pick("decoder*.int8.onnx", "decoder*.onnx"),
            joiner=pick("joiner*.int8.onnx", "joiner*.onnx"),
            tokens=tokens, num_threads=THREADS, decoding_method="greedy_search",
            model_type="nemo_transducer")
    return sherpa_onnx.OfflineRecognizer.from_nemo_ctc(
        model=pick("model.int8.onnx", "model.onnx"), tokens=tokens, num_threads=THREADS)


def new_vad():
    cfg = sherpa_onnx.VadModelConfig()
    cfg.silero_vad.model = VAD_MODEL
    cfg.silero_vad.min_silence_duration = MIN_SILENCE_S
    cfg.silero_vad.min_speech_duration = 0.25
    cfg.silero_vad.max_speech_duration = MAX_SPEECH_S
    cfg.silero_vad.window_size = WINDOW
    cfg.sample_rate = SR
    return sherpa_onnx.VoiceActivityDetector(cfg, buffer_size_in_seconds=60)


RECOGNIZER = None


def decode(samples: np.ndarray) -> str:
    with decode_lock:
        stream = RECOGNIZER.create_stream()
        stream.accept_waveform(SR, samples)
        RECOGNIZER.decode_stream(stream)
        return stream.result.text.strip()


async def handler(ws):
    path = getattr(getattr(ws, "request", None), "path", "") or ""
    label = path.split("channel=")[-1] if "channel=" in path else "?"
    log.info("stream opened (%s)", label)
    queue: asyncio.Queue = asyncio.Queue()
    vad = new_vad()
    state = {"leftover": np.zeros(0, dtype=np.float32), "in_speech": False,
             "utt": [], "since_partial": 0, "last_partial": ""}

    async def send(kind, text):
        try:
            await ws.send(json.dumps({"type": kind, "text": text}, ensure_ascii=False))
        except websockets.ConnectionClosed:
            pass

    async def drain_segments():
        while not vad.empty():
            samples = np.array(vad.front.samples, dtype=np.float32)
            vad.pop()
            text = await asyncio.to_thread(decode, samples)
            state["utt"], state["since_partial"], state["last_partial"] = [], 0, ""
            if text:
                await send("final", text)
        if not vad.is_speech_detected():
            state["in_speech"] = False
            state["utt"] = []

    async def worker():
        while True:
            data = await queue.get()
            if data is None:
                vad.flush()
                await drain_segments()
                return
            pcm = np.frombuffer(data[: len(data) // 2 * 2], dtype=np.int16).astype(np.float32) / 32768.0
            buf = np.concatenate([state["leftover"], pcm])
            n = len(buf) // WINDOW * WINDOW
            state["leftover"] = buf[n:]
            for i in range(0, n, WINDOW):
                chunk = buf[i:i + WINDOW]
                vad.accept_waveform(chunk)
                if vad.is_speech_detected():
                    state["in_speech"] = True
                if state["in_speech"]:
                    state["utt"].append(chunk)
                    state["since_partial"] += WINDOW
            await drain_segments()
            # partial: only if we are not falling behind
            if (state["in_speech"] and queue.qsize() < 4
                    and state["since_partial"] >= PARTIAL_EVERY_S * SR
                    and len(state["utt"]) * WINDOW >= PARTIAL_MIN_S * SR):
                state["since_partial"] = 0
                utt = np.concatenate(state["utt"])[-int(PARTIAL_MAX_S * SR):]
                text = await asyncio.to_thread(decode, utt)
                if text and text != state["last_partial"] and state["in_speech"]:
                    state["last_partial"] = text
                    await send("partial", text)

    task = asyncio.create_task(worker())
    finished = False

    async def finish(timeout):
        nonlocal finished
        if finished:
            return
        finished = True
        await queue.put(None)
        try:
            await asyncio.wait_for(task, timeout=timeout)
        except Exception:  # noqa: BLE001
            task.cancel()

    try:
        async for message in ws:
            if isinstance(message, (bytes, bytearray)):
                await queue.put(bytes(message))
            elif message == "end":
                # Graceful end: decode the tail, then tell the client we are done.
                await finish(timeout=300)
                await send("done", "")
                break
    except websockets.ConnectionClosed:
        pass
    finally:
        await finish(timeout=15)
        log.info("stream closed (%s)", label)


async def main():
    global RECOGNIZER
    t0 = time.time()
    RECOGNIZER = build_recognizer()
    decode(np.zeros(SR, dtype=np.float32))  # warm-up
    log.info("GigaAM loaded in %.1fs from %s", time.time() - t0, GIGAAM_DIR)
    async with websockets.serve(handler, "0.0.0.0", int(os.environ.get("PORT", "8200")),
                                max_size=2 ** 22, ping_interval=20):
        await asyncio.Future()


if __name__ == "__main__":
    asyncio.run(main())
