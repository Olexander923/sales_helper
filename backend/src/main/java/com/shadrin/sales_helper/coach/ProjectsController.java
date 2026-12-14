package com.shadrin.sales_helper.coach;

import com.shadrin.sales_helper.admin.MarketFactsAdminService;
import com.shadrin.sales_helper.admin.MarketFactsDocument;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.io.IOException;
import java.util.List;

/**
 * Public read API for the desktop template picker (no admin token).
 * Data = admin «Наши проекты» (market-facts ourProjects).
 */
@RestController
@RequestMapping("/api/projects")
@RequiredArgsConstructor
public class ProjectsController {

    private final MarketFactsAdminService marketFactsAdminService;

    @GetMapping
    public List<ProjectTemplateDto> list() throws IOException {
        return marketFactsAdminService.get().ourProjects().stream()
                .map(ProjectTemplateDto::from)
                .toList();
    }

    @GetMapping("/{id}")
    public ProjectTemplateDto one(@PathVariable String id) throws IOException {
        return marketFactsAdminService.get().ourProjects().stream()
                .filter(p -> id.equals(p.id()))
                .findFirst()
                .map(ProjectTemplateDto::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "project not found"));
    }

    public record ProjectTemplateDto(
            String id,
            String name,
            String mediaType,
            List<String> keywords,
            String summary,
            String position,
            String level,
            String technologies,
            String context
    ) {
        static ProjectTemplateDto from(MarketFactsDocument.FactCardDto card) {
            String position = "magazine".equals(card.mediaType()) ? "Журнал" : "Портал";
            String level = card.mediaType() == null ? "—" : card.mediaType();
            String technologies = card.keywords() == null ? "" : String.join(", ", card.keywords());
            String context = card.summary() != null && !card.summary().isBlank()
                    ? card.summary()
                    : (card.rawText() == null ? "" : card.rawText());
            return new ProjectTemplateDto(
                    card.id(),
                    card.name(),
                    card.mediaType(),
                    card.keywords() == null ? List.of() : card.keywords(),
                    card.summary() == null ? "" : card.summary(),
                    position,
                    level,
                    technologies,
                    context
            );
        }
    }
}
