package com.shadrin.sales_helper.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.coach.CallSession;
import com.shadrin.sales_helper.coach.TipEngineService;
import com.shadrin.sales_helper.coach.TipResult;
import com.shadrin.sales_helper.coach.TranscriptSegment;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * One connection = one call. Desktop client sends transcript segments, server pushes tips.
 * <pre>
 * in:  {"type":"segment","speaker":"client|manager","text":"...","final":true}
 * out: {"type":"tips","tips":[...],"source":"llm|knowledge|none","latencyMs":123}
 * </pre>
 */
@Slf4j
@Component
public class CallWebSocketHandler extends TextWebSocketHandler {

    private static final int SEND_TIME_LIMIT_MS = 5_000;
    private static final int SEND_BUFFER_BYTES = 64 * 1024;

    private final TipEngineService tipEngine;
    private final ObjectMapper objectMapper;
    private final int transcriptWindow;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Map<String, Connection> connections = new ConcurrentHashMap<>();

    private record Connection(WebSocketSession socket, CallSession call) {}

    public CallWebSocketHandler(
            TipEngineService tipEngine,
            ObjectMapper objectMapper,
            @Value("${sales-helper.coach.transcript-window:12}") int transcriptWindow
    ) {
        this.tipEngine = tipEngine;
        this.objectMapper = objectMapper;
        this.transcriptWindow = transcriptWindow;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        WebSocketSession safe = new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MS, SEND_BUFFER_BYTES);
        connections.put(session.getId(), new Connection(safe, new CallSession(transcriptWindow)));
        log.info("Call session {} opened", session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        Connection connection = connections.get(session.getId());
        if (connection == null) {
            return;
        }
        JsonNode node = objectMapper.readTree(message.getPayload());
        if (!"segment".equals(node.path("type").asText())) {
            return;
        }
        TranscriptSegment.Speaker speaker = "manager".equals(node.path("speaker").asText().toLowerCase(Locale.ROOT))
                ? TranscriptSegment.Speaker.MANAGER
                : TranscriptSegment.Speaker.CLIENT;
        TranscriptSegment segment = new TranscriptSegment(speaker, node.path("text").asText(""), node.path("final").asBoolean(true));
        connection.call().add(segment);

        if (segment.isFinal() && speaker == TranscriptSegment.Speaker.CLIENT && connection.call().tryStartTip()) {
            executor.submit(() -> runTips(connection));
        }
    }

    private void runTips(Connection connection) {
        do {
            try {
                TipResult result = tipEngine.suggest(connection.call().window());
                send(connection.socket(), Map.of(
                        "type", "tips",
                        "tips", result.tips(),
                        "source", result.source(),
                        "latencyMs", result.latencyMs()
                ));
            } catch (Exception ex) {
                log.error("Tip generation failed for {}", connection.socket().getId(), ex);
            }
        } while (connection.socket().isOpen() && connection.call().finishTip());
    }

    private void send(WebSocketSession socket, Object payload) throws Exception {
        if (socket.isOpen()) {
            socket.sendMessage(new TextMessage(objectMapper.writeValueAsString(payload)));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        connections.remove(session.getId());
        log.info("Call session {} closed: {}", session.getId(), status);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
