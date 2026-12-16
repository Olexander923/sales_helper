package com.shadrin.sales_helper.admin;

import com.shadrin.sales_helper.coach.KnowledgeDocsService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** Company documents for the live coach (price lists, product info, scripts). */
@RestController
@RequestMapping("/api/admin/knowledge")
@RequiredArgsConstructor
public class KnowledgeAdminController {

    private final KnowledgeDocsService docs;

    @GetMapping("/docs")
    public List<KnowledgeDocsService.Doc> list() {
        return docs.list();
    }

    /** Either a file (txt, md, pdf, docx) or pasted text. */
    @PostMapping("/docs")
    public KnowledgeDocsService.Doc add(
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "text", required = false) String text,
            @RequestParam(value = "name", required = false) String name
    ) {
        try {
            String body = text;
            String docName = name;
            if (file != null && !file.isEmpty()) {
                body = KnowledgeDocsService.extractText(file);
                if (docName == null || docName.isBlank()) {
                    docName = file.getOriginalFilename();
                }
            }
            return docs.add(docName, body);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, ex.getMessage());
        }
    }

    @DeleteMapping("/docs/{id}")
    public Map<String, Object> delete(@PathVariable String id) {
        try {
            if (!docs.delete(id)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Документ не найден");
            }
            return Map.of("deleted", id);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, ex.getMessage());
        }
    }
}
