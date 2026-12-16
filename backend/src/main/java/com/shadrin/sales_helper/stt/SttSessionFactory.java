package com.shadrin.sales_helper.stt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.coach.TranscriptSegment;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.vosk.Model;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.function.Consumer;

/**
 * Opens STT streams: GigaAM sidecar when configured, in-process Vosk as fallback.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SttSessionFactory {

    private static final Duration LIVE_CLOSE_WAIT = Duration.ofSeconds(4);

    private final VoskProperties properties;
    private final SttProperties sttProperties;
    private final ObjectProvider<Model> voskModel;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newHttpClient();

    public boolean isConfigured() {
        return sttProperties.gigaam() || voskConfigured();
    }

    public String engine() {
        return sttProperties.gigaam() ? "gigaam" : "vosk";
    }

    public boolean usesGigaAm() {
        return sttProperties.gigaam();
    }

    private boolean voskConfigured() {
        return properties.isConfigured() && voskModel.getIfAvailable() != null;
    }

    public SttStream open(TranscriptSegment.Speaker speaker, Consumer<SttHypothesis> listener) {
        return open(speaker, listener, err -> { });
    }

    public SttStream open(
            TranscriptSegment.Speaker speaker,
            Consumer<SttHypothesis> listener,
            Consumer<String> errorListener
    ) {
        return open(speaker, listener, errorListener, LIVE_CLOSE_WAIT);
    }

    /** @param closeWait how long close() waits for the engine to flush the last finals */
    public SttStream open(
            TranscriptSegment.Speaker speaker,
            Consumer<SttHypothesis> listener,
            Consumer<String> errorListener,
            Duration closeWait
    ) {
        if (sttProperties.gigaam()) {
            try {
                return new GigaAmStreamSession(
                        httpClient, sttProperties.gigaamUrl(), speaker, objectMapper, listener, errorListener, closeWait);
            } catch (Exception ex) {
                if (!voskConfigured()) {
                    throw new IllegalStateException("GigaAM sidecar unavailable: " + ex.getMessage(), ex);
                }
                log.warn("GigaAM sidecar unavailable ({}), falling back to Vosk", ex.getMessage());
            }
        }
        return openVosk(speaker, listener, errorListener);
    }

    private SttStream openVosk(
            TranscriptSegment.Speaker speaker,
            Consumer<SttHypothesis> listener,
            Consumer<String> errorListener
    ) {
        Model model = voskModel.getIfAvailable();
        if (!properties.isConfigured() || model == null) {
            throw new IllegalStateException("Vosk STT is not configured (model missing)");
        }
        try {
            return new VoskStreamSession(model, properties.sampleRate(), speaker, objectMapper, listener, errorListener);
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot open Vosk recognizer", ex);
        }
    }
}
