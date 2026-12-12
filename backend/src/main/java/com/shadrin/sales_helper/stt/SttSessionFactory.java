package com.shadrin.sales_helper.stt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.coach.TranscriptSegment;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.vosk.Model;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.function.Consumer;

@Component
@RequiredArgsConstructor
public class SttSessionFactory {

    private final VoskProperties properties;
    private final ObjectProvider<Model> voskModel;
    private final ObjectMapper objectMapper;

    public boolean isConfigured() {
        return properties.isConfigured() && voskModel.getIfAvailable() != null;
    }

    public VoskStreamSession open(TranscriptSegment.Speaker speaker, Consumer<SttHypothesis> listener) {
        return open(speaker, listener, err -> {});
    }

    public VoskStreamSession open(
            TranscriptSegment.Speaker speaker,
            Consumer<SttHypothesis> listener,
            Consumer<String> errorListener
    ) {
        Model model = voskModel.getIfAvailable();
        if (!properties.isConfigured() || model == null) {
            throw new IllegalStateException("Vosk STT is not configured (model missing)");
        }
        try {
            return new VoskStreamSession(
                    model,
                    properties.sampleRate(),
                    speaker,
                    objectMapper,
                    listener,
                    errorListener
            );
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot open Vosk recognizer", ex);
        }
    }
}
