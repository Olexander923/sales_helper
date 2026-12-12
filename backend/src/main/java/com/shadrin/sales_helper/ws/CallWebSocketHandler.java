package com.shadrin.sales_helper.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.admin.CallLogRecord;
import com.shadrin.sales_helper.admin.CallLogService;
import com.shadrin.sales_helper.coach.CallSession;
import com.shadrin.sales_helper.coach.CoachTip;
import com.shadrin.sales_helper.coach.TipEngineService;
import com.shadrin.sales_helper.coach.TipResult;
import com.shadrin.sales_helper.coach.TranscriptSegment;
import com.shadrin.sales_helper.stt.AudioChannelCodec;
import com.shadrin.sales_helper.stt.SttHypothesis;
import com.shadrin.sales_helper.stt.SttSessionFactory;
import com.shadrin.sales_helper.stt.VoskStreamSession;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * One connection = one call.
 * <pre>
 * text in:  {"type":"segment","speaker":"client|manager","text":"...","final":true}
 * binary:   [channel:1byte][pcm s16le...]  channel 0x01=manager, 0x02=client
 * text out: {"type":"transcript",...} | {"type":"tips",...} | {"type":"error",...}
 * </pre>
 */
@Slf4j
@Component
public class CallWebSocketHandler extends AbstractWebSocketHandler {

    private static final int SEND_TIME_LIMIT_MS = 5_000;
    private static final int SEND_BUFFER_BYTES = 256 * 1024;

    private final TipEngineService tipEngine;
    private final SttSessionFactory sttSessions;
    private final ObjectMapper objectMapper;
    private final CallLogService callLogService;
    private final int transcriptWindow;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Map<String, Connection> connections = new ConcurrentHashMap<>();

    private static final class Connection {
        final WebSocketSession socket;
        final CallSession call;
        final CallLogService.Buffer logBuffer;
        final EnumMap<TranscriptSegment.Speaker, VoskStreamSession> stt =
                new EnumMap<>(TranscriptSegment.Speaker.class);

        Connection(WebSocketSession socket, CallSession call, CallLogService.Buffer logBuffer) {
            this.socket = socket;
            this.call = call;
            this.logBuffer = logBuffer;
        }
    }

    public CallWebSocketHandler(
            TipEngineService tipEngine,
            SttSessionFactory sttSessions,
            ObjectMapper objectMapper,
            CallLogService callLogService,
            @Value("${sales-helper.coach.transcript-window:12}") int transcriptWindow
    ) {
        this.tipEngine = tipEngine;
        this.sttSessions = sttSessions;
        this.objectMapper = objectMapper;
        this.callLogService = callLogService;
        this.transcriptWindow = transcriptWindow;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        WebSocketSession safe = new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MS, SEND_BUFFER_BYTES);
        CallLogService.Buffer buffer = new CallLogService.Buffer(session.getId());
        connections.put(session.getId(), new Connection(safe, new CallSession(transcriptWindow), buffer));
        log.info("Call session {} opened (vosk={})", session.getId(), sttSessions.isConfigured());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        Connection connection = connections.get(session.getId());
        if (connection == null) {
            return;
        }
        JsonNode node = objectMapper.readTree(message.getPayload());
        String type = node.path("type").asText();
        if ("segment".equals(type)) {
            TranscriptSegment.Speaker speaker = parseSpeaker(node.path("speaker").asText());
            TranscriptSegment segment = new TranscriptSegment(
                    speaker,
                    node.path("text").asText(""),
                    node.path("final").asBoolean(true)
            );
            onTranscript(connection, segment, -1);
            return;
        }
        if ("ping".equals(type)) {
            send(connection.socket, Map.of("type", "pong"));
        }
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
        Connection connection = connections.get(session.getId());
        if (connection == null) {
            return;
        }
        if (!sttSessions.isConfigured()) {
            sendQuiet(connection.socket, Map.of(
                    "type", "error",
                    "code", "stt_not_configured",
                    "message", "Vosk model is not loaded"
            ));
            return;
        }

        ByteBuffer payload = message.getPayload();
        if (payload.remaining() < 2) {
            return;
        }
        byte tag = payload.get();
        TranscriptSegment.Speaker speaker;
        try {
            speaker = AudioChannelCodec.speakerOf(tag);
        } catch (IllegalArgumentException ex) {
            return;
        }

        byte[] pcm = new byte[payload.remaining()];
        payload.get(pcm);
        ensureStt(connection, speaker).sendPcm(pcm, 0, pcm.length);
    }

    private VoskStreamSession ensureStt(Connection connection, TranscriptSegment.Speaker speaker) {
        VoskStreamSession existing = connection.stt.get(speaker);
        if (existing != null && existing.isOpen()) {
            return existing;
        }
        if (existing != null) {
            existing.close();
        }
        VoskStreamSession session = sttSessions.open(
                speaker,
                hypothesis -> onSttHypothesis(connection, hypothesis),
                err -> sendQuiet(connection.socket, Map.of(
                        "type", "error",
                        "code", "stt_stream",
                        "message", err,
                        "speaker", speaker == TranscriptSegment.Speaker.MANAGER ? "manager" : "client"
                ))
        );
        connection.stt.put(speaker, session);
        return session;
    }

    private void onSttHypothesis(Connection connection, SttHypothesis hypothesis) {
        TranscriptSegment segment = new TranscriptSegment(hypothesis.speaker(), hypothesis.text(), hypothesis.isFinal());
        onTranscript(connection, segment, hypothesis.latencyMs());
    }

    private void onTranscript(Connection connection, TranscriptSegment segment, long sttLatencyMs) {
        try {
            Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("type", "transcript");
            payload.put("speaker", segment.speaker() == TranscriptSegment.Speaker.MANAGER ? "manager" : "client");
            payload.put("text", segment.text());
            payload.put("final", segment.isFinal());
            if (sttLatencyMs >= 0) {
                payload.put("sttLatencyMs", sttLatencyMs);
            }
            send(connection.socket, payload);
        } catch (Exception ex) {
            log.warn("Failed to push transcript: {}", ex.getMessage());
        }

        connection.call.add(segment);
        if (segment.isFinal()) {
            String who = segment.speaker() == TranscriptSegment.Speaker.MANAGER ? "manager" : "client";
            connection.logBuffer.addSegment(who, segment.text());
        }
        if (segment.isFinal()
                && segment.speaker() == TranscriptSegment.Speaker.CLIENT
                && connection.call.tryStartTip()) {
            executor.submit(() -> runTips(connection));
        }
    }

    private void runTips(Connection connection) {
        do {
            try {
                TipResult result = tipEngine.suggest(connection.call.window());
                send(connection.socket, Map.of(
                        "type", "tips",
                        "tips", result.tips(),
                        "source", result.source(),
                        "latencyMs", result.latencyMs()
                ));
                Instant at = Instant.now();
                List<CallLogRecord.TipDto> logged = result.tips().stream()
                        .map((CoachTip tip) -> new CallLogRecord.TipDto(
                                tip.type(),
                                tip.text(),
                                tip.sourceId(),
                                result.source(),
                                result.latencyMs(),
                                at
                        ))
                        .toList();
                connection.logBuffer.addTips(logged);
            } catch (Exception ex) {
                log.error("Tip generation failed for {}", connection.socket.getId(), ex);
            }
        } while (connection.socket.isOpen() && connection.call.finishTip());
    }

    private void send(WebSocketSession socket, Object payload) throws Exception {
        if (socket.isOpen()) {
            socket.sendMessage(new TextMessage(objectMapper.writeValueAsString(payload)));
        }
    }

    private void sendQuiet(WebSocketSession socket, Object payload) {
        try {
            send(socket, payload);
        } catch (Exception ex) {
            log.debug("WS send failed: {}", ex.getMessage());
        }
    }

    private static TranscriptSegment.Speaker parseSpeaker(String raw) {
        return "manager".equalsIgnoreCase(raw) ? TranscriptSegment.Speaker.MANAGER : TranscriptSegment.Speaker.CLIENT;
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Connection connection = connections.remove(session.getId());
        if (connection != null) {
            connection.stt.values().forEach(VoskStreamSession::close);
            connection.stt.clear();
            try {
                connection.logBuffer.snapshotFinish(callLogService);
            } catch (Exception ex) {
                log.warn("Failed to persist call log {}: {}", session.getId(), ex.getMessage());
            }
        }
        log.info("Call session {} closed: {}", session.getId(), status);
    }

    @PreDestroy
    void shutdown() {
        connections.values().forEach(c -> c.stt.values().forEach(VoskStreamSession::close));
        connections.clear();
        executor.shutdownNow();
    }
}
