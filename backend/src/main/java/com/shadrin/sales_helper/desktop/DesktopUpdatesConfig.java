package com.shadrin.sales_helper.desktop;

import com.shadrin.sales_helper.admin.AdminProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Serves Electron auto-update artifacts (latest.yml + NSIS exe) from data/desktop-updates/.
 * Public — clients need no admin token to check for updates.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class DesktopUpdatesConfig implements WebMvcConfigurer {

    private final AdminProperties adminProperties;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        Path dir = Path.of(adminProperties.dataDir()).resolve("desktop-updates").toAbsolutePath().normalize();
        try {
            Files.createDirectories(dir);
        } catch (Exception ex) {
            log.warn("Cannot create desktop-updates dir {}: {}", dir, ex.getMessage());
        }
        String location = dir.toUri().toString();
        if (!location.endsWith("/")) {
            location = location + "/";
        }
        registry.addResourceHandler("/desktop-updates/**")
                .addResourceLocations(location)
                .setCachePeriod(60);
        log.info("Desktop updates served from {} at /desktop-updates/", dir);
    }
}
