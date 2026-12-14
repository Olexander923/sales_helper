package com.shadrin.sales_helper.admin;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CallAnalyzeServiceTest {

    @Test
    void repairsTruncatedArrayJson() {
        String broken = """
                {"summary":"ok","mistakes":["a","b","incomplete
                """;
        String fixed = CallAnalyzeService.repairTruncatedJson(broken);
        assertThat(fixed).contains("\"summary\"");
        assertThat(fixed.trim()).endsWith("}");
    }
}
