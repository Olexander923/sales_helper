package com.shadrin.sales_helper.crm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Read-only Salesap CRM client (JSON:API, Bearer token). Never writes to the CRM.
 * The API rate-limits aggressively (HTTP 429), so requests are retried with backoff and cached briefly.
 */
@Slf4j
@Component
public class SalesapClient {

    private static final long CONTEXT_TTL_MS = 5 * 60_000;
    private static final long SEARCH_TTL_MS = 30_000;

    private final String baseUrl;
    private final String token;
    private final ObjectMapper objectMapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final Map<String, Cached<ClientContext>> contexts = new ConcurrentHashMap<>();
    private final Map<String, Cached<List<CompanyHit>>> searches = new ConcurrentHashMap<>();

    public record CompanyHit(String id, String name, String phone, String city) {
    }

    private record Cached<T>(T value, long at) {
    }

    public SalesapClient(
            @Value("${sales-helper.salesap.url:https://app.salesap.ru/api/v1}") String baseUrl,
            @Value("${sales-helper.salesap.token:}") String token,
            ObjectMapper objectMapper
    ) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.token = token;
        this.objectMapper = objectMapper;
    }

    public boolean isEnabled() {
        return token != null && !token.isBlank();
    }

    public List<CompanyHit> searchCompanies(String query) {
        if (!isEnabled() || query == null || query.isBlank()) {
            return List.of();
        }
        String q = query.strip();
        Cached<List<CompanyHit>> cached = searches.get(q.toLowerCase());
        if (cached != null && System.currentTimeMillis() - cached.at < SEARCH_TTL_MS) {
            return cached.value;
        }
        Optional<JsonNode> body = get("/companies?filter[name]=" + enc(q) + "&page[size]=8");
        List<CompanyHit> hits = new ArrayList<>();
        body.ifPresent(root -> root.path("data").forEach(node -> hits.add(new CompanyHit(
                node.path("id").asText(),
                text(node.path("attributes"), "name"),
                firstNonBlank(node.path("attributes"), "general-phone", "work-phone", "mobile-phone"),
                text(node.path("attributes"), "city")
        ))));
        searches.put(q.toLowerCase(), new Cached<>(List.copyOf(hits), System.currentTimeMillis()));
        return hits;
    }

    public Optional<ClientContext> loadContext(String companyId) {
        if (!isEnabled() || companyId == null || !companyId.matches("\\d{1,18}")) {
            return Optional.empty();
        }
        Cached<ClientContext> cached = contexts.get(companyId);
        if (cached != null && System.currentTimeMillis() - cached.at < CONTEXT_TTL_MS) {
            return Optional.of(cached.value);
        }
        Optional<ClientContext> loaded = get("/companies/" + companyId + "?include=status,contacts,deals,responsible")
                .map(SalesapClient::parseContext);
        loaded.ifPresent(ctx -> contexts.put(companyId, new Cached<>(ctx, System.currentTimeMillis())));
        return loaded;
    }

    /** Parses a JSON:API company document with its included resources. */
    static ClientContext parseContext(JsonNode root) {
        JsonNode data = root.path("data");
        JsonNode a = data.path("attributes");
        Map<String, JsonNode> included = new HashMap<>();
        root.path("included").forEach(n -> included.put(n.path("type").asText() + ":" + n.path("id").asText(), n));

        String status = null;
        String responsible = null;
        List<ClientContext.Contact> contacts = new ArrayList<>();
        List<ClientContext.Deal> deals = new ArrayList<>();

        JsonNode rels = data.path("relationships");
        status = relatedName(rels.path("status"), included);
        JsonNode user = firstRelated(rels.path("responsible"), included);
        if (user != null) {
            responsible = (text(user.path("attributes"), "first-name") + " " + text(user.path("attributes"), "last-name")).strip();
        }
        for (JsonNode ref : rels.path("contacts").path("data")) {
            JsonNode c = included.get(ref.path("type").asText() + ":" + ref.path("id").asText());
            if (c != null) {
                JsonNode ca = c.path("attributes");
                String name = firstNonBlank(ca, "as-string", "last-name");
                String full = (text(ca, "first-name") + " " + text(ca, "last-name")).strip();
                contacts.add(new ClientContext.Contact(
                        full.isBlank() ? name : full,
                        text(ca, "position"),
                        firstNonBlank(ca, "mobile-phone", "general-phone", "work-phone"),
                        text(ca, "email")));
            }
        }
        for (JsonNode ref : rels.path("deals").path("data")) {
            JsonNode d = included.get(ref.path("type").asText() + ":" + ref.path("id").asText());
            if (d != null) {
                String stage = relatedName(d.path("relationships").path("stage"), included);
                deals.add(new ClientContext.Deal(text(d.path("attributes"), "name"), text(d.path("attributes"), "amount"), stage));
            }
        }

        String note = firstNonBlank(a, "description", "note");
        return new ClientContext(
                data.path("id").asText(),
                firstNonBlank(a, "name", "short-name", "full-name"),
                firstNonBlank(a, "general-phone", "work-phone", "mobile-phone"),
                text(a, "city"),
                text(a, "website"),
                text(a, "inn"),
                status,
                responsible,
                note,
                List.copyOf(contacts),
                List.copyOf(deals)
        );
    }

    private static JsonNode firstRelated(JsonNode relation, Map<String, JsonNode> included) {
        JsonNode ref = relation.path("data");
        if (ref.isArray()) {
            ref = ref.isEmpty() ? null : ref.get(0);
        }
        if (ref == null || ref.isMissingNode() || ref.isNull()) {
            return null;
        }
        return included.get(ref.path("type").asText() + ":" + ref.path("id").asText());
    }

    private static String relatedName(JsonNode relation, Map<String, JsonNode> included) {
        JsonNode node = firstRelated(relation, included);
        return node == null ? null : text(node.path("attributes"), "name");
    }

    private Optional<JsonNode> get(String path) {
        URI uri = URI.create(baseUrl + path.replace("[", "%5B").replace("]", "%5D"));
        for (int attempt = 1; attempt <= 4; attempt++) {
            try {
                HttpRequest request = HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(8))
                        .header("Authorization", "Bearer " + token)
                        .header("Accept", "application/vnd.api+json")
                        .GET()
                        .build();
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() == 429) {
                    Thread.sleep(700L * attempt);
                    continue;
                }
                if (response.statusCode() / 100 != 2) {
                    log.warn("Salesap {} -> HTTP {}", path.replaceAll("\\?.*", ""), response.statusCode());
                    return Optional.empty();
                }
                return Optional.of(objectMapper.readTree(response.body()));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            } catch (Exception ex) {
                log.warn("Salesap request failed: {}", ex.getMessage());
                return Optional.empty();
            }
        }
        log.warn("Salesap rate limit (429) persisted for {}", path.replaceAll("\\?.*", ""));
        return Optional.empty();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() ? "" : v.asText("").strip();
    }

    private static String firstNonBlank(JsonNode node, String... fields) {
        for (String f : fields) {
            String v = text(node, f);
            if (!v.isBlank()) {
                return v;
            }
        }
        return "";
    }
}
