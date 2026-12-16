package com.shadrin.sales_helper.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final PlaybookAdminService playbookAdminService;
    private final MarketFactsAdminService marketFactsAdminService;
    private final MarketFactsAnalyzeService marketFactsAnalyzeService;
    private final RulesAdminService rulesAdminService;
    private final CallLogService callLogService;
    private final CallUploadService callUploadService;

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }

    @GetMapping("/playbook")
    public PlaybookDocument playbook() throws IOException {
        return playbookAdminService.get();
    }

    @PutMapping("/playbook")
    public PlaybookDocument savePlaybook(@RequestBody PlaybookDocument body) {
        try {
            return playbookAdminService.save(body);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, ex.getMessage());
        }
    }

    @GetMapping("/market-facts")
    public MarketFactsDocument marketFacts() throws IOException {
        return marketFactsAdminService.get();
    }

    @PutMapping("/market-facts")
    public MarketFactsDocument saveMarketFacts(@RequestBody MarketFactsDocument body) {
        try {
            return marketFactsAdminService.save(body);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, ex.getMessage());
        }
    }

    @PostMapping("/market-facts/analyze")
    public MarketFactsAnalyzeService.AnalyzeResponse analyzeMarketFacts(
            @RequestBody MarketFactsAnalyzeService.AnalyzeRequest body
    ) {
        try {
            return marketFactsAnalyzeService.analyze(body);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
        } catch (IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage());
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, ex.getMessage());
        }
    }

    @PostMapping("/market-facts/attachments")
    public MarketFactsDocument.AttachmentDto uploadAttachment(
            @RequestParam("cardId") String cardId,
            @RequestParam("file") MultipartFile file
    ) {
        try {
            return marketFactsAdminService.storeAttachment(cardId, file);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, ex.getMessage());
        }
    }

    @GetMapping("/market-facts/attachments/{cardId}/{storedName}")
    public ResponseEntity<Resource> downloadAttachment(
            @PathVariable String cardId,
            @PathVariable String storedName
    ) {
        try {
            Path path = marketFactsAdminService.resolveAttachment(cardId, storedName);
            Resource resource = new FileSystemResource(path);
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + path.getFileName() + "\"")
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .body(resource);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage());
        }
    }

    @GetMapping("/rules")
    public RulesAdminService.RulesDto rules() throws IOException {
        return rulesAdminService.get();
    }

    @PutMapping("/rules")
    public RulesAdminService.RulesDto saveRules(@RequestBody RulesAdminService.RulesDto body) {
        try {
            return rulesAdminService.save(body);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, ex.getMessage());
        }
    }

    @GetMapping("/calls")
    public List<CallLogRecord.Summary> calls() {
        return callLogService.list();
    }

    /** Thumbs up/down on tips: totals per playbook entry / source plus the latest rated tips. */
    @GetMapping("/feedback")
    public Map<String, Object> feedback() {
        Map<String, int[]> perSource = new java.util.TreeMap<>();
        List<Map<String, Object>> recent = new java.util.ArrayList<>();
        for (CallLogRecord call : callLogService.all()) {
            for (CallLogRecord.TipDto tip : call.tips()) {
                if (tip.feedback() == null) {
                    continue;
                }
                String key = tip.sourceId() == null || tip.sourceId().isBlank() ? "(модель, без записи плейбука)" : tip.sourceId();
                int[] counts = perSource.computeIfAbsent(key, k -> new int[2]);
                counts[tip.feedback() > 0 ? 0 : 1]++;
                if (recent.size() < 60) {
                    Map<String, Object> row = new java.util.LinkedHashMap<>();
                    row.put("callId", call.id());
                    row.put("at", tip.at());
                    row.put("sourceId", tip.sourceId());
                    row.put("text", tip.text());
                    row.put("reply", tip.reply());
                    row.put("feedback", tip.feedback());
                    recent.add(row);
                }
            }
        }
        List<Map<String, Object>> sources = new java.util.ArrayList<>();
        perSource.forEach((k, v) -> sources.add(Map.of("source", k, "up", v[0], "down", v[1])));
        return Map.of("sources", sources, "recent", recent);
    }

    @GetMapping("/calls/{id}")
    public CallLogRecord call(@PathVariable String id) {
        return callLogService.get(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "call not found"));
    }

    @GetMapping("/call-uploads")
    public List<CallUploadRecord.Summary> callUploads() {
        return callUploadService.list();
    }

    @GetMapping("/call-uploads/{id}")
    public CallUploadRecord callUpload(@PathVariable String id) {
        return callUploadService.get(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "upload not found"));
    }

    @PostMapping("/call-uploads")
    public CallUploadRecord uploadCall(@RequestParam("file") MultipartFile file) {
        try {
            return callUploadService.upload(file);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, ex.getMessage());
        }
    }

    @PostMapping("/call-uploads/{id}/reanalyze")
    public CallUploadRecord reanalyzeCall(@PathVariable String id) {
        try {
            return callUploadService.reanalyze(id);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage());
        } catch (IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, ex.getMessage());
        }
    }

    @PostMapping("/call-uploads/{id}/apply-playbook")
    public CallUploadRecord applyCallPlaybook(
            @PathVariable String id,
            @RequestBody(required = false) CallUploadService.ApplyRequest body
    ) {
        try {
            List<String> entryIds = body == null ? List.of() : body.entryIds();
            return callUploadService.applyPlaybook(id, entryIds);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, ex.getMessage());
        }
    }

    @DeleteMapping("/call-uploads/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCallUpload(@PathVariable String id) {
        try {
            callUploadService.delete(id);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage());
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, ex.getMessage());
        }
    }
}
