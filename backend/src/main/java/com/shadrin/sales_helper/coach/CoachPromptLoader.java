package com.shadrin.sales_helper.coach;

import com.shadrin.sales_helper.admin.AdminProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicReference;

/**
 * System prompt = sales-coach/AGENTS.md + every sales-coach/skills/{name}/SKILL.md.
 * Editing these files is how the coach is "trained"; no fine-tuning.
 * Admin can override AGENTS.md via dataDir/AGENTS.md.
 */
@Slf4j
@Component
public class CoachPromptLoader {

    private static final String FALLBACK_PROMPT =
            "Ты суфлёр менеджера по продажам. Верни только JSON {\"tips\":[{\"type\",\"text\",\"sourceId\"}],\"rationale\"}.";

    private final String configuredSystemPrompt;
    private final AdminProperties adminProperties;
    private final AtomicReference<String> systemPrompt = new AtomicReference<>();

    public CoachPromptLoader(
            @Value("${sales-helper.llm.system-prompt:}") String configuredSystemPrompt,
            AdminProperties adminProperties
    ) {
        this.configuredSystemPrompt = configuredSystemPrompt;
        this.adminProperties = adminProperties;
        this.systemPrompt.set(resolve());
    }

    public String systemPrompt() {
        return systemPrompt.get();
    }

    public synchronized void reload() {
        systemPrompt.set(resolve());
        log.info("Coach system prompt reloaded ({} chars)", systemPrompt.get().length());
    }

    private String resolve() {
        if (configuredSystemPrompt != null && !configuredSystemPrompt.isBlank()) {
            return configuredSystemPrompt;
        }
        return loadFromResources();
    }

    private String loadFromResources() {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        try {
            String agents = readAgentsMd(resolver);
            StringBuilder prompt = new StringBuilder(agents);
            Resource[] skills = resolver.getResources("classpath*:sales-coach/skills/*/SKILL.md");
            Arrays.sort(skills, Comparator.comparing(r -> String.valueOf(r.getDescription())));
            for (Resource skill : skills) {
                prompt.append("\n\n").append(read(skill));
            }
            log.info("Coach system prompt loaded: AGENTS.md + {} skills", skills.length);
            return prompt.toString();
        } catch (Exception ex) {
            log.warn("Cannot load sales-coach prompt resources: {}", ex.getMessage());
            return FALLBACK_PROMPT;
        }
    }

    private String readAgentsMd(PathMatchingResourcePatternResolver resolver) throws java.io.IOException {
        Path override = Path.of(adminProperties.dataDir()).resolve("AGENTS.md");
        if (Files.isRegularFile(override)) {
            return Files.readString(override, StandardCharsets.UTF_8);
        }
        return read(resolver.getResource("classpath:sales-coach/AGENTS.md"));
    }

    private static String read(Resource resource) throws java.io.IOException {
        return StreamUtils.copyToString(resource.getInputStream(), StandardCharsets.UTF_8);
    }
}
