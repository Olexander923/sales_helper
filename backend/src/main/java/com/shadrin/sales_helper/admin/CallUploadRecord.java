package com.shadrin.sales_helper.admin;

import java.time.Instant;
import java.util.List;

public record CallUploadRecord(
        String id,
        String originalName,
        String storedName,
        Instant uploadedAt,
        Instant processedAt,
        String status,
        String error,
        long durationSec,
        String transcript,
        Analysis analysis,
        List<String> appliedEntryIds
) {
    public record Analysis(
            String summary,
            List<String> mistakes,
            List<String> wins,
            List<String> recommendations,
            List<PlaybookDocument.PlaybookEntryDto> playbookDraft
    ) {
    }

    public record Summary(
            String id,
            String originalName,
            Instant uploadedAt,
            Instant processedAt,
            String status,
            String error,
            long durationSec,
            int draftCount,
            boolean applied
    ) {
        static Summary from(CallUploadRecord record) {
            Analysis a = record.analysis();
            int drafts = a == null || a.playbookDraft() == null ? 0 : a.playbookDraft().size();
            boolean applied = record.appliedEntryIds() != null && !record.appliedEntryIds().isEmpty();
            return new Summary(
                    record.id(),
                    record.originalName(),
                    record.uploadedAt(),
                    record.processedAt(),
                    record.status(),
                    record.error(),
                    record.durationSec(),
                    drafts,
                    applied
            );
        }
    }
}
