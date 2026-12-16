package com.shadrin.sales_helper.stt;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param engine     gigaam (sidecar container, default in prod) | vosk (in-process, fallback)
 * @param gigaamUrl  WebSocket URL of the GigaAM sidecar, e.g. ws://sales-helper-stt:8200/stt
 */
@ConfigurationProperties(prefix = "sales-helper.stt")
public record SttProperties(String engine, String gigaamUrl) {

    public boolean gigaam() {
        return "gigaam".equalsIgnoreCase(engine) && gigaamUrl != null && !gigaamUrl.isBlank();
    }
}
