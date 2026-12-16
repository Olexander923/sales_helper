package com.shadrin.sales_helper.stt;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;

import java.nio.file.Files;
import java.nio.file.Path;

@Slf4j
@Configuration
@EnableConfigurationProperties({VoskProperties.class, SttProperties.class})
public class VoskConfig {

    private Model model;

    @Bean
    @ConditionalOnProperty(prefix = "sales-helper.vosk", name = "enabled", havingValue = "true", matchIfMissing = true)
    Model voskModel(VoskProperties properties) throws Exception {
        Path path = Path.of(properties.modelPath());
        if (!Files.isDirectory(path)) {
            throw new IllegalStateException(
                    "Vosk model not found at " + path.toAbsolutePath()
                            + ". Download vosk-model-small-ru-0.22 into that directory."
            );
        }
        LibVosk.setLogLevel(LogLevel.WARNINGS);
        model = new Model(path.toAbsolutePath().toString());
        log.info("Vosk model loaded from {}", path.toAbsolutePath());
        return model;
    }

    @PreDestroy
    void close() {
        if (model != null) {
            model.close();
        }
    }
}
