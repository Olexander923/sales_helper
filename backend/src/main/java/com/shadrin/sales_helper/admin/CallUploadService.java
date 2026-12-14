package com.shadrin.sales_helper.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class CallUploadService {

    public static final String STATUS_UPLOADED = "uploaded";
    public static final String STATUS_PROCESSING = "processing";
    public static final String STATUS_READY = "ready";
    public static final String STATUS_FAILED = "failed";
    public static final String STATUS_APPLIED = "applied";

    private static final String DIR_NAME = "call-uploads";
    private static final long MAX_BYTES = 80L * 1024 * 1024;
    private static final int MAX_IN_MEMORY = 100;

    private final AdminProperties properties;
    private final ObjectMapper objectMapper;
    private final Mp3TranscribeService transcribeService;
    private final CallAnalyzeService analyzeService;
    private final PlaybookAdminService playbookAdminService;

    private final CopyOnWriteArrayList<CallUploadRecord> records = new CopyOnWriteArrayList<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "call-upload-worker");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);

    @PostConstruct
    void loadExisting() {
        Path dir = uploadsDir();
        try {
            Files.createDirectories(dir);
            try (var stream = Files.list(dir)) {
                stream.filter(p -> p.getFileName().toString().endsWith(".json"))
                        .sorted(Comparator.reverseOrder())
                        .limit(MAX_IN_MEMORY)
                        .forEach(path -> {
                            try {
                                CallUploadRecord record = objectMapper.readValue(path.toFile(), CallUploadRecord.class);
                                records.add(record);
                            } catch (IOException ex) {
                                log.warn("Skip call upload {}: {}", path, ex.getMessage());
                            }
                        });
            }
            records.sort(Comparator.comparing(CallUploadRecord::uploadedAt, Comparator.nullsLast(Comparator.reverseOrder())));
            log.info("Call uploads loaded: {} from {}", records.size(), dir);
        } catch (IOException ex) {
            log.warn("Cannot prepare call-uploads dir: {}", ex.getMessage());
        }
    }

    @PreDestroy
    void shutdown() {
        shuttingDown.set(true);
        worker.shutdownNow();
    }

    public List<CallUploadRecord.Summary> list() {
        return records.stream().map(CallUploadRecord.Summary::from).toList();
    }

    public Optional<CallUploadRecord> get(String id) {
        return records.stream().filter(r -> r.id().equals(id)).findFirst();
    }

    public CallUploadRecord upload(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Файл обязателен");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new IllegalArgumentException("Файл больше 80 МБ");
        }
        String original = file.getOriginalFilename() == null ? "call.mp3" : file.getOriginalFilename();
        String lower = original.toLowerCase(Locale.ROOT);
        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".mp3") && !contentType.contains("mpeg") && !contentType.contains("mp3")) {
            throw new IllegalArgumentException("Нужен файл MP3");
        }

        String id = "upl-" + System.currentTimeMillis() + "-" + UUID.randomUUID().toString().substring(0, 6);
        String stored = id + ".mp3";
        Path dir = uploadsDir();
        Files.createDirectories(dir);
        Path target = dir.resolve(stored);
        file.transferTo(target);

        CallUploadRecord record = new CallUploadRecord(
                id,
                original,
                stored,
                Instant.now(),
                null,
                STATUS_UPLOADED,
                null,
                0,
                null,
                null,
                List.of()
        );
        persist(record);
        records.add(0, record);
        trimMemory();
        enqueue(id);
        return record;
    }

    public CallUploadRecord reanalyze(String id) {
        CallUploadRecord existing = get(id)
                .orElseThrow(() -> new IllegalArgumentException("Загрузка не найдена"));
        if (STATUS_PROCESSING.equals(existing.status())) {
            throw new IllegalStateException("Уже обрабатывается");
        }
        update(existing.id(), r -> withStatus(r, STATUS_UPLOADED, null));
        enqueue(id);
        return get(id).orElse(existing);
    }

    public CallUploadRecord applyPlaybook(String id, List<String> entryIds) throws IOException {
        CallUploadRecord record = get(id)
                .orElseThrow(() -> new IllegalArgumentException("Загрузка не найдена"));
        if (record.analysis() == null || record.analysis().playbookDraft() == null
                || record.analysis().playbookDraft().isEmpty()) {
            throw new IllegalArgumentException("Нет черновика плейбука — сначала дождитесь анализа");
        }
        List<PlaybookDocument.PlaybookEntryDto> draft = record.analysis().playbookDraft();
        List<PlaybookDocument.PlaybookEntryDto> selected;
        if (entryIds == null || entryIds.isEmpty()) {
            selected = draft;
        } else {
            Set<String> want = entryIds.stream().collect(Collectors.toSet());
            selected = draft.stream().filter(e -> want.contains(e.id())).toList();
        }
        if (selected.isEmpty()) {
            throw new IllegalArgumentException("Не выбрано ни одной записи");
        }
        playbookAdminService.appendEntries(selected);
        List<String> applied = selected.stream().map(PlaybookDocument.PlaybookEntryDto::id).toList();
        CallUploadRecord updated = new CallUploadRecord(
                record.id(),
                record.originalName(),
                record.storedName(),
                record.uploadedAt(),
                record.processedAt(),
                STATUS_APPLIED,
                null,
                record.durationSec(),
                record.transcript(),
                record.analysis(),
                applied
        );
        replace(updated);
        return updated;
    }

    public void delete(String id) throws IOException {
        CallUploadRecord record = get(id)
                .orElseThrow(() -> new IllegalArgumentException("Загрузка не найдена"));
        records.removeIf(r -> r.id().equals(id));
        Path json = uploadsDir().resolve(id + ".json");
        Files.deleteIfExists(json);
        if (record.storedName() != null) {
            Files.deleteIfExists(uploadsDir().resolve(record.storedName()));
        }
    }

    private void enqueue(String id) {
        if (shuttingDown.get()) {
            return;
        }
        worker.submit(() -> process(id));
    }

    private void process(String id) {
        CallUploadRecord current = get(id).orElse(null);
        if (current == null) {
            return;
        }
        update(id, r -> withStatus(r, STATUS_PROCESSING, null));
        try {
            Path mp3 = uploadsDir().resolve(current.storedName());
            Mp3TranscribeService.TranscriptResult transcript = transcribeService.transcribe(mp3);
            CallUploadRecord.Analysis analysis = analyzeService.analyze(id, transcript.text());
            CallUploadRecord ready = new CallUploadRecord(
                    current.id(),
                    current.originalName(),
                    current.storedName(),
                    current.uploadedAt(),
                    Instant.now(),
                    STATUS_READY,
                    null,
                    transcript.durationSecApprox(),
                    transcript.text(),
                    analysis,
                    List.of()
            );
            replace(ready);
            log.info("Call upload {} ready: draft={} entries", id,
                    analysis.playbookDraft() == null ? 0 : analysis.playbookDraft().size());
        } catch (Exception ex) {
            log.warn("Call upload {} failed: {}", id, ex.getMessage());
            update(id, r -> withStatus(r, STATUS_FAILED, ex.getMessage()));
        }
    }

    private CallUploadRecord withStatus(CallUploadRecord r, String status, String error) {
        return new CallUploadRecord(
                r.id(),
                r.originalName(),
                r.storedName(),
                r.uploadedAt(),
                r.processedAt(),
                status,
                error,
                r.durationSec(),
                r.transcript(),
                r.analysis(),
                r.appliedEntryIds() == null ? List.of() : r.appliedEntryIds()
        );
    }

    private synchronized void update(String id, java.util.function.UnaryOperator<CallUploadRecord> fn) {
        for (int i = 0; i < records.size(); i++) {
            if (records.get(i).id().equals(id)) {
                CallUploadRecord next = fn.apply(records.get(i));
                records.set(i, next);
                persist(next);
                return;
            }
        }
    }

    private synchronized void replace(CallUploadRecord record) {
        for (int i = 0; i < records.size(); i++) {
            if (records.get(i).id().equals(record.id())) {
                records.set(i, record);
                persist(record);
                return;
            }
        }
        records.add(0, record);
        persist(record);
    }

    private void persist(CallUploadRecord record) {
        try {
            Path dir = uploadsDir();
            Files.createDirectories(dir);
            objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValue(dir.resolve(record.id() + ".json").toFile(), record);
        } catch (IOException ex) {
            log.warn("Failed to persist call upload {}: {}", record.id(), ex.getMessage());
        }
    }

    private void trimMemory() {
        while (records.size() > MAX_IN_MEMORY) {
            records.remove(records.size() - 1);
        }
    }

    private Path uploadsDir() {
        return Path.of(properties.dataDir()).resolve(DIR_NAME);
    }

    public record ApplyRequest(List<String> entryIds) {
    }
}
