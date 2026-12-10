package com.shadrin.sales_helper.coach;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;

/**
 * System prompt = sales-coach/AGENTS.md + every sales-coach/skills/{name}/SKILL.md.
 * Editing these files is how the coach is "trained"; no fine-tuning.
 */
@Slf4j
@Component
public class CoachPromptLoader {

    private static final String FALLBACK_PROMPT =
            "Ты суфлёр менеджера по продажам. Верни только JSON {\"tips\":[{\"type\",\"text\",\"sourceId\"}],\"rationale\"}.";

    private final String systemPrompt;

    public CoachPromptLoader(@Value("${sales-helper.llm.system-prompt:}") String configuredSystemPrompt) {
        this.systemPrompt = configuredSystemPrompt != null && !configuredSystemPrompt.isBlank()
                ? configuredSystemPrompt
                : loadFromResources();
    }

    public String systemPrompt() {
        return systemPrompt;
    }

    private static String loadFromResources() {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        try {
            StringBuilder prompt = new StringBuilder(read(resolver.getResource("classpath:sales-coach/AGENTS.md")));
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

    private static String read(Resource resource) throws java.io.IOException {
        return StreamUtils.copyToString(resource.getInputStream(), StandardCharsets.UTF_8);
    }
}
