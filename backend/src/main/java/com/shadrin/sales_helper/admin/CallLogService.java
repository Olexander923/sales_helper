package com.shadrin.sales_helper.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

@Slf4j
@Service
@RequiredArgsConstructor
public class CallLogService {

    private static final int MAX_IN_MEMORY = 200;
    private static final String DIR_NAME = "calls";

    private final AdminProperties properties;
    private final ObjectMapper objectMapper;
    private final CopyOnWriteArrayList<CallLogRecord> records = new CopyOnWriteArrayList<>();

    @PostConstruct
    void loadExisting() {
        Path dir = callsDir();
        try {
            Files.createDirectories(dir);
            try (var stream = Files.list(dir)) {
                stream.filter(p -> p.getFileName().toString().endsWith(".json"))
                        .sorted(Comparator.reverseOrder())
                        .limit(MAX_IN_MEMORY)
                        .forEach(path -> {
                            try {
                                CallLogRecord record = objectMapper.readValue(path.toFile(), CallLogRecord.class);
                                records.add(record);
                            } catch (IOException ex) {
                                log.warn("Skip call log {}: {}", path, ex.getMessage());
                            }
                        });
            }
            records.sort(Comparator.comparing(CallLogRecord::endedAt, Comparator.nullsLast(Comparator.reverseOrder())));
            log.info("Call log loaded: {} records from {}", records.size(), dir);
        } catch (IOException ex) {
            log.warn("Cannot prepare call log dir: {}", ex.getMessage());
        }
    }

    public List<CallLogRecord.Summary> list() {
        return records.stream().map(CallLogRecord.Summary::from).toList();
    }

    public List<CallLogRecord> all() {
        return List.copyOf(records);
    }

    public Optional<CallLogRecord> get(String id) {
        return records.stream().filter(r -> r.id().equals(id)).findFirst();
    }

    public void save(CallLogRecord record) {
        records.add(0, record);
        while (records.size() > MAX_IN_MEMORY) {
            records.remove(records.size() - 1);
        }
        try {
            Path dir = callsDir();
            Files.createDirectories(dir);
            Path file = dir.resolve(record.id() + ".json");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), record);
        } catch (IOException ex) {
            log.warn("Failed to persist call {}: {}", record.id(), ex.getMessage());
        }
    }

    public CallLogRecord finish(
            String id,
            Instant startedAt,
            List<CallLogRecord.SegmentDto> transcript,
            List<CallLogRecord.TipDto> tips
    ) {
        Instant ended = Instant.now();
        long duration = Math.max(0, ended.getEpochSecond() - startedAt.getEpochSecond());
        CallLogRecord record = new CallLogRecord(
                id,
                startedAt,
                ended,
                duration,
                transcript.size(),
                tips.size(),
                List.copyOf(transcript),
                List.copyOf(tips)
        );
        save(record);
        return record;
    }

    private Path callsDir() {
        return Path.of(properties.dataDir()).resolve(DIR_NAME);
    }

    /** Mutable buffer for one live WebSocket call. */
    public static final class Buffer {
        private final String id;
        private final Instant startedAt = Instant.now();
        private final List<CallLogRecord.SegmentDto> transcript = new ArrayList<>();
        private final List<CallLogRecord.TipDto> tips = new ArrayList<>();

        public Buffer(String id) {
            this.id = id;
        }

        public synchronized boolean hasContent() {
            return !transcript.isEmpty() || !tips.isEmpty();
        }

        public synchronized void addSegment(String speaker, String text) {
            if (text == null || text.isBlank()) {
                return;
            }
            transcript.add(new CallLogRecord.SegmentDto(speaker, text, Instant.now()));
        }

        public synchronized void addTips(List<CallLogRecord.TipDto> batch) {
            tips.addAll(batch);
        }

        /** @return true if a tip with this id exists in the call */
        public synchronized boolean setFeedback(String tipId, int value) {
            for (int i = 0; i < tips.size(); i++) {
                if (tipId != null && tipId.equals(tips.get(i).tipId())) {
                    tips.set(i, tips.get(i).withFeedback(value == 0 ? null : value));
                    return true;
                }
            }
            return false;
        }

        public synchronized CallLogRecord snapshotFinish(CallLogService store) {
            return store.finish(id, startedAt, transcript, tips);
        }
    }
}
