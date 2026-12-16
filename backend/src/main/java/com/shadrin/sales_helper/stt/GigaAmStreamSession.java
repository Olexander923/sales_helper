package com.shadrin.sales_helper.stt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.coach.TranscriptSegment;
import lombok.extern.slf4j.Slf4j;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Streams PCM s16le 16 kHz to the GigaAM sidecar and turns its JSON answers into {@link SttHypothesis}.
 */
@Slf4j
public class GigaAmStreamSession implements SttStream {

    private final TranscriptSegment.Speaker speaker;
    private final ObjectMapper objectMapper;
    private final Consumer<SttHypothesis> listener;
    private final Consumer<String> errorListener;
    private final WebSocket socket;
    private final AtomicBoolean open = new AtomicBoolean(true);
    private final AtomicLong lastAudioAtMs = new AtomicLong(0);
    private final CountDownLatch closed = new CountDownLatch(1);
    private final long closeWaitMs;

    public GigaAmStreamSession(
            HttpClient client,
            String baseUrl,
            TranscriptSegment.Speaker speaker,
            ObjectMapper objectMapper,
            Consumer<SttHypothesis> listener,
            Consumer<String> errorListener,
            Duration closeWait
    ) {
        this.speaker = speaker;
        this.objectMapper = objectMapper;
        this.listener = listener;
        this.errorListener = errorListener != null ? errorListener : err -> { };
        this.closeWaitMs = closeWait.toMillis();
        String channel = speaker == TranscriptSegment.Speaker.MANAGER ? "manager" : "client";
        URI uri = URI.create(baseUrl + (baseUrl.contains("?") ? "&" : "?") + "channel=" + channel);
        this.socket = client.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .buildAsync(uri, new Receiver())
                .orTimeout(5, TimeUnit.SECONDS)
                .join();
        log.info("GigaAM {} stream opened ({})", speaker, uri);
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
            socket.sendBinary(ByteBuffer.wrap(pcm.clone(), offset, length).slice(), true)
                    .orTimeout(5, TimeUnit.SECONDS)
                    .join();
        } catch (Exception ex) {
            open.set(false);
            log.warn("GigaAM {} send failed: {}", speaker, ex.getMessage());
            errorListener.accept("GigaAM: " + ex.getMessage());
        }
    }

    @Override
    public void close() {
        if (!open.compareAndSet(true, false)) {
            socket.abort(); // already closed or broken: do not wait
            return;
        }
        try {
            // "end": the sidecar decodes the tail, emits the last finals, answers "done".
            socket.sendText("end", true).orTimeout(2, TimeUnit.SECONDS).join();
            closed.await(closeWaitMs, TimeUnit.MILLISECONDS);
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "bye").orTimeout(2, TimeUnit.SECONDS).join();
            socket.abort();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            socket.abort();
        } catch (Exception ex) {
            log.debug("GigaAM {} close: {}", speaker, ex.getMessage());
            socket.abort();
        }
        log.info("GigaAM {} stream closed", speaker);
    }

    private final class Receiver implements WebSocket.Listener {

        private final StringBuilder buffer = new StringBuilder();

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buffer.append(data);
            if (last) {
                String json = buffer.toString();
                buffer.setLength(0);
                handle(json);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            open.set(false);
            closed.countDown();
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            open.set(false);
            closed.countDown();
            log.warn("GigaAM {} stream error: {}", speaker, error.getMessage());
            errorListener.accept("GigaAM: " + error.getMessage());
        }
    }

    private void handle(String json) {
        try {
            JsonNode node = objectMapper.readTree(json);
            if ("done".equals(node.path("type").asText())) {
                closed.countDown();
                return;
            }
            String text = node.path("text").asText("").trim();
            if (text.isEmpty()) {
                return;
            }
            boolean isFinal = "final".equals(node.path("type").asText());
            long lastAudio = lastAudioAtMs.get();
            long latency = lastAudio > 0 ? Math.max(0, System.currentTimeMillis() - lastAudio) : -1;
            listener.accept(new SttHypothesis(speaker, text, isFinal, latency));
        } catch (Exception ex) {
            log.debug("GigaAM bad message: {}", ex.getMessage());
        }
    }
}
