package com.shadrin.sales_helper.stt;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.util.StreamUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Smoke-check local Vosk STT with a bundled Russian sample wav.
 */
@RestController
@RequestMapping("/api/stt")
@RequiredArgsConstructor
public class CallSttController {

    private final SttSessionFactory sessionFactory;
    private final VoskProperties properties;

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("provider", sessionFactory.engine());
        body.put("configured", sessionFactory.isConfigured());
        body.put("modelPath", properties.modelPath());
        body.put("sampleRate", properties.sampleRate());
        body.put("enabled", properties.enabled());
        return body;
    }

    @PostMapping("/smoke")
    public Map<String, Object> smoke() throws Exception {
        if (!sessionFactory.isConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "STT is not configured");
        }

        byte[] wav = StreamUtils.copyToByteArray(new ClassPathResource("samples/speech-ru.wav").getInputStream());
        AudioInputStream stream = AudioSystem.getAudioInputStream(new ByteArrayInputStream(wav));
        AudioFormat format = stream.getFormat();
        byte[] pcm = stream.readAllBytes();
        stream.close();

        List<SttHypothesis> finals = new ArrayList<>();
        AtomicLong firstFinalLatency = new AtomicLong(-1);
        AtomicReference<String> streamError = new AtomicReference<>();

        try (SttStream session = sessionFactory.open(
                com.shadrin.sales_helper.coach.TranscriptSegment.Speaker.CLIENT,
                hypothesis -> {
                    if (hypothesis.isFinal() && hypothesis.text() != null && !hypothesis.text().isBlank()) {
                        finals.add(hypothesis);
                        firstFinalLatency.compareAndSet(-1, hypothesis.latencyMs());
                    }
                },
                streamError::set
        )) {
            int frameBytes = (int) (format.getSampleRate() * format.getFrameSize() * 0.2);
            if (frameBytes <= 0) {
                frameBytes = 6400;
            }
            for (int offset = 0; offset < pcm.length; offset += frameBytes) {
                if (streamError.get() != null) {
                    break;
                }
                int len = Math.min(frameBytes, pcm.length - offset);
                session.sendPcm(pcm, offset, len);
            }
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", streamError.get() == null && !finals.isEmpty());
        body.put("provider", sessionFactory.engine());
        body.put("sampleRate", (int) format.getSampleRate());
        body.put("bytesSent", pcm.length);
        body.put("finals", finals.stream().map(SttHypothesis::text).toList());
        body.put("phraseEndToTextMs", firstFinalLatency.get());
        if (streamError.get() != null) {
            body.put("error", streamError.get());
        }
        return body;
    }
}
