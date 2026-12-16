package com.shadrin.sales_helper.stt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.coach.TranscriptSegment;
import lombok.extern.slf4j.Slf4j;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * One Vosk recognizer for a single speaker channel (mic or Zoiper loopback).
 */
@Slf4j
public class VoskStreamSession implements SttStream {

    private final TranscriptSegment.Speaker speaker;
    private final Consumer<SttHypothesis> listener;
    private final Consumer<String> errorListener;
    private final ObjectMapper objectMapper;
    private final Recognizer recognizer;
    private final AtomicBoolean open = new AtomicBoolean(true);
    private final AtomicLong lastAudioAtMs = new AtomicLong(0);
    private String lastPartial = "";

    public VoskStreamSession(
            Model model,
            int sampleRate,
            TranscriptSegment.Speaker speaker,
            ObjectMapper objectMapper,
            Consumer<SttHypothesis> listener,
            Consumer<String> errorListener
    ) throws IOException {
        this.speaker = speaker;
        this.objectMapper = objectMapper;
        this.listener = listener;
        this.errorListener = errorListener != null ? errorListener : err -> {};
        this.recognizer = new Recognizer(model, sampleRate);
        log.info("Vosk {} stream opened ({} Hz)", speaker, sampleRate);
    }

    @Override
    public boolean isOpen() {
        return open.get();
    }

    @Override
    public synchronized void sendPcm(byte[] pcm, int offset, int length) {
        if (!open.get() || length <= 0) {
            return;
        }
        lastAudioAtMs.set(System.currentTimeMillis());
        try {
            byte[] chunk = pcm;
            if (offset != 0 || length != pcm.length) {
                chunk = new byte[length];
                System.arraycopy(pcm, offset, chunk, 0, length);
            }
            if (recognizer.acceptWaveForm(chunk, chunk.length)) {
                emit(recognizer.getResult(), true);
                lastPartial = "";
            } else {
                emit(recognizer.getPartialResult(), false);
            }
        } catch (Exception ex) {
            open.set(false);
            log.warn("Vosk {} stream error: {}", speaker, ex.getMessage());
            errorListener.accept(ex.getMessage() != null ? ex.getMessage() : ex.toString());
        }
    }

    private void emit(String json, boolean isFinal) {
        String text = extractText(json, isFinal);
        if (text == null || text.isBlank()) {
            return;
        }
        if (!isFinal && text.equals(lastPartial)) {
            return;
        }
        if (!isFinal) {
            lastPartial = text;
        }
        long lastAudio = lastAudioAtMs.get();
        long latency = lastAudio > 0 ? Math.max(0, System.currentTimeMillis() - lastAudio) : -1;
        listener.accept(new SttHypothesis(speaker, text, isFinal, latency));
    }

    private String extractText(String json, boolean isFinal) {
        try {
            JsonNode node = objectMapper.readTree(json);
            String field = isFinal ? "text" : "partial";
            String text = node.path(field).asText("").trim();
            if (text.isEmpty() && isFinal) {
                text = node.path("text").asText("").trim();
            }
            return text;
        } catch (Exception ex) {
            log.debug("Cannot parse Vosk JSON: {}", ex.getMessage());
            return null;
        }
    }

    @Override
    public synchronized void close() {
        if (!open.compareAndSet(true, false)) {
            return;
        }
        try {
            emit(recognizer.getFinalResult(), true);
        } catch (Exception ex) {
            log.debug("Vosk {} final flush: {}", speaker, ex.getMessage());
        } finally {
            recognizer.close();
            log.info("Vosk {} stream closed", speaker);
        }
    }
}
