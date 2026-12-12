package com.shadrin.sales_helper.admin;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "sales-helper.admin")
public record AdminProperties(
        String token,
        String dataDir
) {
}
