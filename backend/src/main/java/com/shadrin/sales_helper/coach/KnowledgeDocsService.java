package com.shadrin.sales_helper.coach;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shadrin.sales_helper.admin.AdminProperties;
import com.shadrin.sales_helper.llm.EmbeddingClient;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Company documents (price lists, product descriptions, cases, scripts) for the coach.
 * Text is split into overlapping chunks, embedded (bge-m3) and searched by cosine similarity.
 * Stored as plain JSON files under dataDir/knowledge — no external vector DB needed at this scale.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeDocsService {

    static final int CHUNK_CHARS = 700;
    static final int CHUNK_OVERLAP = 120;
    static final int MAX_DOC_CHARS = 300_000;

    private final AdminProperties adminProperties;
    private final ObjectMapper objectMapper;
    private final EmbeddingClient embeddings;

    private volatile List<Doc> docs = List.of();
    private volatile List<Chunk> chunks = List.of();

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Doc(String id, String name, int chars, int chunkCount, boolean indexed, Instant createdAt) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Chunk(String docId, String docName, String text, float[] vector) {
    }

    public record DocHit(String docName, String text, double score) {
    }

    @PostConstruct
    void load() {
        try {
            Path docsFile = dir().resolve("docs.json");
            Path chunksFile = dir().resolve("chunks.json");
            if (Files.isRegularFile(docsFile)) {
                docs = objectMapper.readValue(docsFile.toFile(), new TypeReference<List<Doc>>() { });
            }
            if (Files.isRegularFile(chunksFile)) {
                chunks = objectMapper.readValue(chunksFile.toFile(), new TypeReference<List<Chunk>>() { });
            }
            log.info("Knowledge docs loaded: {} docs, {} chunks", docs.size(), chunks.size());
        } catch (Exception ex) {
            log.warn("Cannot load knowledge docs: {}", ex.getMessage());
        }
    }

    public List<Doc> list() {
        return docs;
    }

    public synchronized Doc add(String name, String text) throws IOException {
        String clean = text == null ? "" : text.replace("\r", "").strip();
        if (clean.length() < 20) {
            throw new IllegalArgumentException("Документ пустой или слишком короткий");
        }
        if (clean.length() > MAX_DOC_CHARS) {
            clean = clean.substring(0, MAX_DOC_CHARS);
        }
        String id = UUID.randomUUID().toString().substring(0, 8);
        String docName = name == null || name.isBlank() ? "документ " + id : name.strip();
        List<String> pieces = split(clean);

        List<float[]> vectors;
        boolean indexed = true;
        try {
            vectors = embeddings.embedAll(pieces);
        } catch (Exception ex) {
            log.warn("Document {} stored without embeddings: {}", docName, ex.getMessage());
            vectors = new ArrayList<>();
            for (int i = 0; i < pieces.size(); i++) {
                vectors.add(new float[0]);
            }
            indexed = false;
        }

        List<Chunk> nextChunks = new ArrayList<>(chunks);
        for (int i = 0; i < pieces.size(); i++) {
            nextChunks.add(new Chunk(id, docName, pieces.get(i), vectors.get(i)));
        }
        List<Doc> nextDocs = new ArrayList<>(docs);
        Doc doc = new Doc(id, docName, clean.length(), pieces.size(), indexed, Instant.now());
        nextDocs.add(doc);
        persist(nextDocs, nextChunks);
        return doc;
    }

    public synchronized boolean delete(String id) throws IOException {
        List<Doc> nextDocs = docs.stream().filter(d -> !d.id().equals(id)).toList();
        if (nextDocs.size() == docs.size()) {
            return false;
        }
        persist(new ArrayList<>(nextDocs), chunks.stream().filter(c -> !c.docId().equals(id)).toList());
        return true;
    }

    /** Best chunks for an already embedded query. */
    public List<DocHit> search(float[] queryVector, int limit, double minScore) {
        if (queryVector == null || chunks.isEmpty()) {
            return List.of();
        }
        List<DocHit> hits = new ArrayList<>();
        for (Chunk chunk : chunks) {
            if (chunk.vector() == null || chunk.vector().length == 0) {
                continue;
            }
            double score = EmbeddingClient.dot(queryVector, chunk.vector());
            if (score >= minScore) {
                hits.add(new DocHit(chunk.docName(), chunk.text(), score));
            }
        }
        hits.sort(Comparator.comparingDouble(DocHit::score).reversed());
        return hits.size() <= limit ? hits : hits.subList(0, limit);
    }

    // ---- text extraction -------------------------------------------------------------------

    public static String extractText(MultipartFile file) throws IOException {
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        byte[] bytes = file.getBytes();
        if (name.endsWith(".pdf")) {
            try (var pdf = Loader.loadPDF(bytes)) {
                return new PDFTextStripper().getText(pdf);
            }
        }
        if (name.endsWith(".docx")) {
            return docxText(new ByteArrayInputStream(bytes));
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    static String docxText(InputStream in) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if ("word/document.xml".equals(entry.getName())) {
                    String xml = new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                    return xml.replace("</w:p>", "\n").replaceAll("<[^>]+>", "")
                            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"");
                }
            }
        }
        throw new IOException("В .docx не найден word/document.xml");
    }

    // ---- chunking --------------------------------------------------------------------------

    /** Paragraph-aware splitting into ~700 char pieces with a small overlap. */
    static List<String> split(String text) {
        List<String> out = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String paragraph : text.split("\n\\s*\n|\n")) {
            String p = paragraph.strip();
            if (p.isEmpty()) {
                continue;
            }
            while (p.length() > CHUNK_CHARS) {
                int cut = bestCut(p, CHUNK_CHARS);
                flush(out, current);
                out.add(p.substring(0, cut).strip());
                p = p.substring(Math.max(0, cut - CHUNK_OVERLAP)).strip();
                if (p.length() <= CHUNK_OVERLAP) {
                    p = "";
                }
            }
            if (p.isEmpty()) {
                continue;
            }
            if (current.length() + p.length() + 1 > CHUNK_CHARS) {
                String tail = tail(current);
                flush(out, current);
                current.append(tail);
            }
            if (current.length() > 0) {
                current.append('\n');
            }
            current.append(p);
        }
        flush(out, current);
        return out;
    }

    private static int bestCut(String p, int max) {
        int cut = Math.max(p.lastIndexOf(". ", max), Math.max(p.lastIndexOf("; ", max), p.lastIndexOf(", ", max)));
        return cut > max / 2 ? cut + 1 : max;
    }

    private static String tail(StringBuilder current) {
        if (current.length() <= CHUNK_OVERLAP) {
            return "";
        }
        return current.substring(current.length() - CHUNK_OVERLAP).strip() + "\n";
    }

    private static void flush(List<String> out, StringBuilder current) {
        String s = current.toString().strip();
        if (s.length() >= 20) {
            out.add(s);
        }
        current.setLength(0);
    }

    // ---- persistence -----------------------------------------------------------------------

    private Path dir() {
        return Path.of(adminProperties.dataDir()).resolve("knowledge");
    }

    private void persist(List<Doc> nextDocs, List<Chunk> nextChunks) throws IOException {
        Files.createDirectories(dir());
        objectMapper.writeValue(dir().resolve("docs.json").toFile(), nextDocs);
        objectMapper.writeValue(dir().resolve("chunks.json").toFile(), nextChunks);
        this.docs = List.copyOf(nextDocs);
        this.chunks = List.copyOf(nextChunks);
    }
}
