package com.shadrin.sales_helper.admin;

import java.util.List;
import java.util.Map;

public record MarketFactsDocument(
        int version,
        String comment,
        /** Flat key list (compat / search). Prefer {@link #criteriaByType}. */
        List<String> criteria,
        Map<String, List<CriterionDto>> criteriaByType,
        List<FactCardDto> ourProjects,
        List<FactCardDto> competitors
) {
    public record CriterionDto(
            String key,
            String label
    ) {
    }

    public record LinkSetDto(
            String website,
            String mediakit,
            String pdf,
            List<NamedLinkDto> other
    ) {
    }

    public record NamedLinkDto(
            String label,
            String url
    ) {
    }

    public record AttachmentDto(
            String id,
            String name,
            String storedName,
            String contentType,
            long sizeBytes
    ) {
    }

    public record FactCardDto(
            String id,
            String name,
            /** magazine | portal */
            String mediaType,
            List<String> keywords,
            String summary,
            LinkSetDto links,
            List<AttachmentDto> attachments,
            Map<String, String> facts,
            String rawText
    ) {
    }
}
