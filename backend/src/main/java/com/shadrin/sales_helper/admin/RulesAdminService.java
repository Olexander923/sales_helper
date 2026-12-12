package com.shadrin.sales_helper.admin;

import com.shadrin.sales_helper.coach.CoachPromptLoader;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StreamUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

@Slf4j
@Service
@RequiredArgsConstructor
public class RulesAdminService {

    private static final String CLASSPATH = "sales-coach/AGENTS.md";
    private static final String FILE_NAME = "AGENTS.md";

    private final AdminProperties properties;
    private final CoachPromptLoader promptLoader;

    public RulesDto get() throws IOException {
        return new RulesDto(readAgentsMd(), promptLoader.systemPrompt());
    }

    public RulesDto save(RulesDto body) throws IOException {
        if (body == null || body.agentsMd() == null || body.agentsMd().isBlank()) {
            throw new IllegalArgumentException("agentsMd required");
        }
        Path target = dataFile();
        Files.createDirectories(target.getParent());
        Files.writeString(target, body.agentsMd(), StandardCharsets.UTF_8);
        promptLoader.reload();
        log.info("AGENTS.md saved → {}", target);
        return get();
    }

    private String readAgentsMd() throws IOException {
        Path override = dataFile();
        if (Files.isRegularFile(override)) {
            return Files.readString(override, StandardCharsets.UTF_8);
        }
        try (InputStream in = new ClassPathResource(CLASSPATH).getInputStream()) {
            return StreamUtils.copyToString(in, StandardCharsets.UTF_8);
        }
    }

    private Path dataFile() {
        return Path.of(properties.dataDir()).resolve(FILE_NAME);
    }

    public record RulesDto(String agentsMd, String effectiveSystemPrompt) {
    }
}
