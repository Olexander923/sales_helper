package com.shadrin.sales_helper.stt;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "sales-helper.vosk")
public record VoskProperties(
        boolean enabled,
        String modelPath,
        int sampleRate
) {
    public boolean isConfigured() {
        return enabled && modelPath != null && !modelPath.isBlank();
    }
}
