package com.shadrin.sales_helper.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.coach.TranscriptSegment;
import com.shadrin.sales_helper.stt.SttSessionFactory;
import com.shadrin.sales_helper.stt.SttStream;
import com.shadrin.sales_helper.stt.VoskProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Decode MP3 → 16 kHz mono PCM via ffmpeg, then offline Vosk recognition.
 * Mono recording: no diarization — whole call as continuous text.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class Mp3TranscribeService {

    private static final int CHUNK = 4096;

    private final SttSessionFactory sttSessionFactory;
    private final VoskProperties voskProperties;
    private final ObjectProvider<Model> voskModel;
    private final ObjectMapper objectMapper;

    public record TranscriptResult(String text, long durationSecApprox) {
    }

    public TranscriptResult transcribe(Path mp3File) throws IOException, InterruptedException {
        if (!sttSessionFactory.isConfigured()) {
            throw new IllegalStateException("Vosk STT не настроен — нельзя разобрать MP3");
        }
        boolean gigaam = sttSessionFactory.usesGigaAm();
        Model model = voskModel.getIfAvailable();
        if (!gigaam && model == null) {
            throw new IllegalStateException("Модель Vosk недоступна");
        }
        if (!Files.isRegularFile(mp3File)) {
            throw new IllegalArgumentException("Файл не найден: " + mp3File);
        }

        ensureFfmpeg();

        int sampleRate = voskProperties.sampleRate() > 0 ? voskProperties.sampleRate() : 16000;
        ProcessBuilder pb = new ProcessBuilder(
                "ffmpeg", "-hide_banner", "-loglevel", "error",
                "-i", mp3File.toAbsolutePath().toString(),
                "-f", "s16le", "-acodec", "pcm_s16le",
                "-ac", "1", "-ar", String.valueOf(sampleRate),
                "pipe:1"
        );
        pb.redirectError(ProcessBuilder.Redirect.PIPE);
        Process process = pb.start();

        List<String> phrases = new ArrayList<>();
        long bytes = 0;
        if (gigaam) {
            bytes = transcribeWithGigaAm(process, phrases);
        } else {
            try (Recognizer recognizer = new Recognizer(model, sampleRate);
                 InputStream audio = new BufferedInputStream(process.getInputStream())) {
                byte[] buf = new byte[CHUNK];
                int n;
                while ((n = audio.read(buf)) > 0) {
                    bytes += n;
                    if (recognizer.acceptWaveForm(buf, n)) {
                        appendPhrase(phrases, recognizer.getResult());
                    }
                }
                appendPhrase(phrases, recognizer.getFinalResult());
            }
        }

        String stderr = new String(process.getErrorStream().readAllBytes());
        boolean finished = process.waitFor(5, TimeUnit.MINUTES);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("ffmpeg не завершился вовремя");
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException("ffmpeg ошибка: " + (stderr.isBlank() ? "code " + process.exitValue() : stderr.trim()));
        }

        // s16le mono: 2 bytes/sample
        long durationSec = Math.max(1, bytes / (2L * sampleRate));
        String text = String.join(" ", phrases).replaceAll("\\s+", " ").trim();
        if (text.isBlank()) {
            throw new IllegalStateException("Распознавание не дало текста. Проверьте качество записи и язык (нужен русский).");
        }
        log.info("Transcribed {}: {} chars, ~{}s", mp3File.getFileName(), text.length(), durationSec);
        return new TranscriptResult(text, durationSec);
    }

    /** Whole recording through the GigaAM sidecar as fast as it accepts audio; finals are the phrases. */
    private long transcribeWithGigaAm(Process process, List<String> phrases) throws IOException {
        List<String> collected = java.util.Collections.synchronizedList(new ArrayList<>());
        long bytes = 0;
        try (InputStream audio = new BufferedInputStream(process.getInputStream());
             SttStream session = sttSessionFactory.open(
                     TranscriptSegment.Speaker.CLIENT,
                     hypothesis -> {
                         if (hypothesis.isFinal() && !hypothesis.text().isBlank()) {
                             collected.add(hypothesis.text().trim());
                         }
                     },
                     err -> log.warn("GigaAM upload stream: {}", err),
                     java.time.Duration.ofMinutes(5)
             )) {
            byte[] buf = new byte[3200 * 5];
            int n;
            while ((n = audio.read(buf)) > 0) {
                bytes += n;
                session.sendPcm(buf, 0, n);
            }
        }
        phrases.addAll(collected);
        return bytes;
    }

    private void appendPhrase(List<String> phrases, String json) {
        String text = extractText(json);
        if (text != null && !text.isBlank()) {
            phrases.add(text.trim());
        }
    }

    private String extractText(String json) {
        if (json == null || json.isBlank()) {
            return "";
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (node.has("text")) {
                return node.path("text").asText("");
            }
            if (node.has("partial")) {
                return node.path("partial").asText("");
            }
        } catch (Exception ignored) {
            // fall through
        }
        return "";
    }

    private static void ensureFfmpeg() {
        try {
            Process p = new ProcessBuilder("ffmpeg", "-version").redirectErrorStream(true).start();
            boolean ok = p.waitFor(10, TimeUnit.SECONDS);
            if (!ok || p.exitValue() != 0) {
                throw new IllegalStateException("ffmpeg недоступен в контейнере");
            }
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException(
                    "ffmpeg не найден. Установите ffmpeg в образ backend (нужен для MP3 → PCM).",
                    ex
            );
        }
    }
}
