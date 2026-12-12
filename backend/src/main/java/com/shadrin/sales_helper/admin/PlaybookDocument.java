package com.shadrin.sales_helper.admin;

import java.util.List;

public record PlaybookDocument(
        int version,
        String comment,
        List<PlaybookEntryDto> entries
) {
    public record PlaybookEntryDto(
            String id,
            String type,
            List<String> keywords,
            String title,
            String tip,
            String response
    ) {
    }
}
