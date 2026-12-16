package com.shadrin.sales_helper.admin;

import java.time.Instant;
import java.util.List;

public record CallLogRecord(
        String id,
        Instant startedAt,
        Instant endedAt,
        long durationSec,
        int segmentCount,
        int tipCount,
        List<SegmentDto> transcript,
        List<TipDto> tips
) {
    public record SegmentDto(String speaker, String text, Instant at) {
    }

    public record TipDto(
            String type,
            String text,
            String sourceId,
            String source,
            long latencyMs,
            Instant at,
            String tipId,
            String reply,
            Integer feedback
    ) {
        public TipDto withFeedback(Integer value) {
            return new TipDto(type, text, sourceId, source, latencyMs, at, tipId, reply, value);
        }
    }

    public record Summary(
            String id,
            Instant startedAt,
            Instant endedAt,
            long durationSec,
            int segmentCount,
            int tipCount
    ) {
        static Summary from(CallLogRecord record) {
            return new Summary(
                    record.id(),
                    record.startedAt(),
                    record.endedAt(),
                    record.durationSec(),
                    record.segmentCount(),
                    record.tipCount()
            );
        }
    }
}
