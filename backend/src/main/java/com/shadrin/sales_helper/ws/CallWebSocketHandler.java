package com.shadrin.sales_helper.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.admin.CallLogRecord;
import com.shadrin.sales_helper.admin.CallLogService;
import com.shadrin.sales_helper.coach.CallSession;
import com.shadrin.sales_helper.coach.CoachTip;
import com.shadrin.sales_helper.crm.ClientContext;
import com.shadrin.sales_helper.crm.SalesapClient;
import com.shadrin.sales_helper.coach.TipAntiSpam;
import com.shadrin.sales_helper.coach.TipEngineService;
import com.shadrin.sales_helper.coach.TipResult;
import com.shadrin.sales_helper.coach.TranscriptSegment;
import com.shadrin.sales_helper.stt.AudioChannelCodec;
import com.shadrin.sales_helper.stt.SttHypothesis;
import com.shadrin.sales_helper.stt.SttSessionFactory;
import com.shadrin.sales_helper.stt.SttStream;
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
import java.util.concurrent.atomic.AtomicLong;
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
    private final SalesapClient salesap;
    private final int transcriptWindow;
    private final long tipCooldownMs;
    private final int tipDedupSize;
    private final AtomicLong runCounter = new AtomicLong();
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Map<String, Connection> connections = new ConcurrentHashMap<>();

    private static final class Connection {
        final WebSocketSession socket;
        volatile CallSession call;
        volatile CallLogService.Buffer logBuffer;
        volatile int callNumber = 1;
        volatile long lastSttErrorAtMs;
        volatile long lastSttAttemptAtMs;
        final EnumMap<TranscriptSegment.Speaker, SttStream> stt =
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
            SalesapClient salesap,
            @Value("${sales-helper.coach.transcript-window:12}") int transcriptWindow,
            @Value("${sales-helper.coach.tip-cooldown-ms:6000}") long tipCooldownMs,
            @Value("${sales-helper.coach.tip-dedup-size:8}") int tipDedupSize
    ) {
        this.tipEngine = tipEngine;
        this.sttSessions = sttSessions;
        this.objectMapper = objectMapper;
        this.callLogService = callLogService;
        this.salesap = salesap;
        this.transcriptWindow = transcriptWindow;
        this.tipCooldownMs = tipCooldownMs;
        this.tipDedupSize = tipDedupSize;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        WebSocketSession safe = new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MS, SEND_BUFFER_BYTES);
        CallLogService.Buffer buffer = new CallLogService.Buffer(session.getId());
        CallSession call = new CallSession(transcriptWindow, new TipAntiSpam(tipCooldownMs, tipDedupSize));
        connections.put(session.getId(), new Connection(safe, call, buffer));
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
        if ("crm_search".equals(type)) {
            String q = node.path("q").asText("");
            executor.submit(() -> {
                if (!salesap.isEnabled()) {
                    sendQuiet(connection.socket, Map.of("type", "crm_results", "enabled", false, "items", List.of()));
                    return;
                }
                sendQuiet(connection.socket, Map.of("type", "crm_results", "enabled", true, "q", q,
                        "items", salesap.searchCompanies(q)));
            });
            return;
        }
        if ("set_client".equals(type)) {
            String companyId = node.path("companyId").asText(null);
            CallSession call = connection.call;
            if (companyId == null || companyId.isBlank()) {
                call.setClient(null);
                send(connection.socket, Map.of("type", "client", "client", Map.of()));
                return;
            }
            executor.submit(() -> {
                var loaded = salesap.loadContext(companyId);
                if (loaded.isEmpty()) {
                    sendQuiet(connection.socket, Map.of("type", "error", "code", "crm_unavailable",
                            "message", "Не удалось загрузить клиента из CRM"));
                    return;
                }
                if (connection.call == call) {
                    call.setClient(loaded.get());
                }
                sendQuiet(connection.socket, Map.of("type", "client", "client", loaded.get().toView()));
            });
            return;
        }
        if ("feedback".equals(type)) {
            String tipId = node.path("tipId").asText(null);
            int value = node.path("value").asInt(0);
            boolean ok = connection.logBuffer.setFeedback(tipId, Integer.signum(value));
            send(connection.socket, Map.of("type", "feedback", "tipId", tipId == null ? "" : tipId, "ok", ok));
            return;
        }
        if ("end_call".equals(type)) {
            endCall(session.getId(), connection);
            send(connection.socket, Map.of("type", "call_ended"));
            return;
        }
        if ("ping".equals(type)) {
            send(connection.socket, Map.of("type", "pong"));
            return;
        }
        if ("set_project".equals(type)) {
            String projectId = node.path("projectId").asText(null);
            connection.call.setProjectId(projectId);
            send(connection.socket, Map.of(
                    "type", "project",
                    "projectId", projectId == null ? "" : projectId,
                    "ok", true
            ));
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
                    "message", "STT is not configured"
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
        SttStream stream;
        try {
            stream = ensureStt(connection, speaker);
        } catch (Exception ex) {
            long now = System.currentTimeMillis();
            if (now - connection.lastSttErrorAtMs > 5_000) {
                connection.lastSttErrorAtMs = now;
                log.warn("STT unavailable: {}", ex.getMessage());
                sendQuiet(connection.socket, Map.of(
                        "type", "error", "code", "stt_unavailable", "message", "STT недоступен: " + ex.getMessage()));
            }
            return;
        }
        stream.sendPcm(pcm, 0, pcm.length);
    }

    private SttStream ensureStt(Connection connection, TranscriptSegment.Speaker speaker) {
        SttStream existing = connection.stt.get(speaker);
        if (existing != null && existing.isOpen()) {
            return existing;
        }
        if (existing != null) {
            existing.close();
        }
        long now = System.currentTimeMillis();
        if (now - connection.lastSttAttemptAtMs < 2_000 && existing == null) {
            throw new IllegalStateException("повторное подключение через пару секунд");
        }
        connection.lastSttAttemptAtMs = now;
        SttStream session = sttSessions.open(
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
                && !connection.call.antiSpam().isFiller(segment.text())
                && !connection.call.antiSpam().isAutoresponder(segment.text())
                && (segment.text().contains("?")
                    || !connection.call.antiSpam().cooldownActive(System.currentTimeMillis()))
                && connection.call.tryStartTip()) {
            executor.submit(() -> runTips(connection));
        }
    }

    private void runTips(Connection connection) {
        final CallSession call = connection.call;
        final CallLogService.Buffer logBuffer = connection.logBuffer;
        do {
            final long runId = runCounter.incrementAndGet();
            final boolean[] partialSent = {false};
            final long[] lastPartialAt = {0};
            try {
                final String question = lastClientText(call);
                TipResult result = tipEngine.suggest(call.window(), call.projectId(), call.stage(), call.client(), partial -> {
                    long now = System.currentTimeMillis();
                    if (connection.call != call || now - lastPartialAt[0] < 120) {
                        return;
                    }
                    lastPartialAt[0] = now;
                    partialSent[0] = true;
                    sendQuiet(connection.socket, tipsMessage("tips_partial", runId, question, partial, "llm", 0, call));
                });
                if (result.stage() != null && !result.stage().equals(call.stage())) {
                    call.setStage(result.stage());
                    sendQuiet(connection.socket, Map.of("type", "stage", "stage", result.stage()));
                }
                List<CoachTip> tips = call.antiSpam().filter(result.tips());
                if (connection.call != call) {
                    return; // the call ended while the model was thinking
                }
                if (tips.isEmpty()) {
                    if (partialSent[0]) {
                        // drop the draft the overlay is showing
                        sendQuiet(connection.socket, tipsMessage("tips", runId, question, List.of(), result.source(), result.latencyMs(), call));
                    }
                    continue;
                }
                call.antiSpam().remember(tips, System.currentTimeMillis());
                Instant at = Instant.now();
                List<CallLogRecord.TipDto> logged = new java.util.ArrayList<>();
                List<Map<String, Object>> outTips = new java.util.ArrayList<>();
                for (int i = 0; i < tips.size(); i++) {
                    CoachTip tip = tips.get(i);
                    String tipId = runId + "-" + i;
                    logged.add(new CallLogRecord.TipDto(
                            tip.type(), tip.text(), tip.sourceId(), result.source(), result.latencyMs(), at,
                            tipId, tip.reply(), null));
                    outTips.add(tipPayload(tipId, tip));
                }
                Map<String, Object> message = new java.util.LinkedHashMap<>();
                message.put("type", "tips");
                message.put("runId", runId);
                message.put("tips", outTips);
                message.put("question", question);
                message.put("source", result.source());
                message.put("latencyMs", result.latencyMs());
                message.put("stage", call.stage() == null ? "" : call.stage());
                message.put("projectId", call.projectId() == null ? "" : call.projectId());
                send(connection.socket, message);
                logBuffer.addTips(logged);
            } catch (Exception ex) {
                log.error("Tip generation failed for {}", connection.socket.getId(), ex);
            }
        } while (connection.socket.isOpen() && call.finishTip());
    }

    private static Map<String, Object> tipPayload(String tipId, CoachTip tip) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("id", tipId);
        m.put("type", tip.type());
        m.put("text", tip.text());
        m.put("sourceId", tip.sourceId());
        m.put("reply", tip.reply());
        return m;
    }

    private static Map<String, Object> tipsMessage(
            String type, long runId, String question, List<CoachTip> tips, String source, long latencyMs, CallSession call
    ) {
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (int i = 0; i < tips.size(); i++) {
            out.add(tipPayload(runId + "-" + i, tips.get(i)));
        }
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("type", type);
        m.put("runId", runId);
        m.put("tips", out);
        m.put("question", question);
        m.put("source", source);
        m.put("latencyMs", latencyMs);
        return m;
    }

    private static String lastClientText(CallSession call) {
        List<TranscriptSegment> window = call.window();
        for (int i = window.size() - 1; i >= 0; i--) {
            if (window.get(i).speaker() == TranscriptSegment.Speaker.CLIENT) {
                return window.get(i).text();
            }
        }
        return "";
    }

    /**
     * The socket lives as long as the app, a call is one start/stop of capture: persist the log of the
     * finished call and start the next one from a clean state (transcript window, tip dedup, STT streams).
     */
    private void endCall(String socketId, Connection connection) {
        connection.stt.values().forEach(SttStream::close);
        connection.stt.clear();
        CallSession previous = connection.call;
        CallLogService.Buffer finished = connection.logBuffer;
        connection.callNumber++;
        connection.call = new CallSession(transcriptWindow, new TipAntiSpam(tipCooldownMs, tipDedupSize));
        connection.call.setProjectId(previous.projectId());
        connection.logBuffer = new CallLogService.Buffer(socketId + "-" + connection.callNumber);
        try {
            if (finished.hasContent()) {
                finished.snapshotFinish(callLogService);
            }
        } catch (Exception ex) {
            log.warn("Failed to persist call log {}: {}", socketId, ex.getMessage());
        }
        log.info("Call {} of session {} ended", connection.callNumber - 1, socketId);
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
            connection.stt.values().forEach(SttStream::close);
            connection.stt.clear();
            try {
                if (connection.logBuffer.hasContent()) {
                    connection.logBuffer.snapshotFinish(callLogService);
                }
            } catch (Exception ex) {
                log.warn("Failed to persist call log {}: {}", session.getId(), ex.getMessage());
            }
        }
        log.info("Call session {} closed: {}", session.getId(), status);
    }

    @PreDestroy
    void shutdown() {
        connections.values().forEach(c -> c.stt.values().forEach(SttStream::close));
        connections.clear();
        executor.shutdownNow();
    }
}
