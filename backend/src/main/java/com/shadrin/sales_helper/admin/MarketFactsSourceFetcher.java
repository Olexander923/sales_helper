package com.shadrin.sales_helper.admin;

import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
public class MarketFactsSourceFetcher {

    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final int MAX_CHARS_PER_SOURCE = 22_000;
    private static final int MAX_CHARS_HOMEPAGE = 8_000;
    private static final int MAX_DISCOVERED = 8;
    private static final String BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private static final Pattern HREF = Pattern.compile(
            "href\\s*=\\s*[\"']([^\"'#]+)",
            Pattern.CASE_INSENSITIVE
    );

    private static final List<String> RELATED_HINTS = List.of(
            "media_index", "mediakit", "media-kit", "media_kit",
            "reklama", "advert", "banner", "requirements",
            "/ads", "размещ", "прайс", "price-list", "tarif",
            "audience", "аудитор", "stat/", "statistics",
            "corp."
    );

    public record FetchedSource(String label, String text, String warning) {
    }

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(12))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public List<FetchedSource> collect(
            MarketFactsDocument.LinkSetDto links,
            List<MarketFactsDocument.AttachmentDto> attachments,
            String cardId,
            String rawText,
            PathResolver pathResolver
    ) {
        List<FetchedSource> sources = new ArrayList<>();
        Set<String> fetched = new LinkedHashSet<>();

        if (rawText != null && !rawText.isBlank()) {
            sources.add(new FetchedSource("rawText", truncate(rawText, MAX_CHARS_PER_SOURCE), null));
        }

        List<String> seedUrls = new ArrayList<>();
        if (links != null) {
            addSeed(seedUrls, links.website());
            addSeed(seedUrls, links.mediakit());
            addSeed(seedUrls, links.pdf());
            if (links.other() != null) {
                for (MarketFactsDocument.NamedLinkDto other : links.other()) {
                    if (other != null) {
                        addSeed(seedUrls, other.url());
                    }
                }
            }
        }

        List<String> queue = new ArrayList<>(seedUrls);
        int discoveredBudget = MAX_DISCOVERED;

        while (!queue.isEmpty()) {
            String url = queue.remove(0);
            String normalized = normalizeUrl(url);
            if (normalized == null || !fetched.add(normalized)) {
                continue;
            }
            boolean isSeed = seedUrls.stream().anyMatch(s -> normalized.equals(normalizeUrl(s)));
            String label = isSeed ? labelForSeed(links, url) : "related";
            FetchOutcome outcome = fetchUrl(label, url);
            sources.add(outcome.source());
            // From seed HTML pages, follow advertiser/mediakit links (e.g. corp.* / Реклама).
            if (outcome.html() != null && discoveredBudget > 0 && isSeed) {
                List<String> related = discoverRelated(url, outcome.html());
                // Always prefer corp home — advertising KPIs often live there, not on the catalog.
                related = withCorpHomes(related);
                for (String next : related) {
                    String nextNorm = normalizeUrl(next);
                    if (nextNorm == null || fetched.contains(nextNorm)) {
                        continue;
                    }
                    queue.add(next);
                    discoveredBudget--;
                    if (discoveredBudget <= 0) {
                        break;
                    }
                }
            }
        }

        if (attachments != null && cardId != null && !cardId.isBlank()) {
            for (MarketFactsDocument.AttachmentDto attachment : attachments) {
                if (attachment == null || attachment.storedName() == null || attachment.storedName().isBlank()) {
                    continue;
                }
                try {
                    Path path = pathResolver.resolve(cardId, attachment.storedName());
                    extractFile(attachment.name(), path).ifPresent(sources::add);
                } catch (Exception ex) {
                    sources.add(new FetchedSource(
                            attachment.name() == null ? "attachment" : attachment.name(),
                            "",
                            "не удалось прочитать файл: " + ex.getMessage()
                    ));
                }
            }
        }
        // Mediakit / corp / related first: homepage catalogs are huge and crowd out stats.
        sources.sort((a, b) -> Integer.compare(sourcePriority(b.label()), sourcePriority(a.label())));
        return sources;
    }

    private static int sourcePriority(String label) {
        if (label == null) {
            return 0;
        }
        String low = label.toLowerCase(Locale.ROOT);
        if (low.startsWith("rawtext")) return 100;
        if (low.startsWith("mediakit") || low.startsWith("pdf") || low.startsWith("file:")) return 90;
        if (low.startsWith("related")) return 80;
        if (low.contains("corp.")) return 75;
        if (low.startsWith("website")) return 20;
        return 40;
    }

    private static void addSeed(List<String> seedUrls, String url) {
        if (url != null && !url.isBlank()) {
            seedUrls.add(url.trim());
        }
    }

    private static String labelForSeed(MarketFactsDocument.LinkSetDto links, String url) {
        if (links == null) {
            return "source";
        }
        if (urlEquals(links.website(), url)) {
            return "website";
        }
        if (urlEquals(links.mediakit(), url)) {
            return "mediakit";
        }
        if (urlEquals(links.pdf(), url)) {
            return "pdf";
        }
        if (links.other() != null) {
            for (MarketFactsDocument.NamedLinkDto other : links.other()) {
                if (other != null && urlEquals(other.url(), url)) {
                    return other.label() == null || other.label().isBlank() ? "other" : other.label();
                }
            }
        }
        return "source";
    }

    private static boolean urlEquals(String a, String b) {
        String na = normalizeUrl(a);
        String nb = normalizeUrl(b);
        return na != null && na.equals(nb);
    }

    private record FetchOutcome(FetchedSource source, String html) {
    }

    private FetchOutcome fetchUrl(String label, String url) {
        if (url == null || url.isBlank()) {
            return new FetchOutcome(new FetchedSource(label, "", "пустая ссылка"), null);
        }
        String trimmed = url.trim();
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return new FetchOutcome(
                    new FetchedSource(label, "", "пропуск: нужна http(s) ссылка — " + trimmed),
                    null
            );
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(trimmed))
                    .timeout(Duration.ofSeconds(25))
                    .header("User-Agent", BROWSER_UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/pdf,text/plain;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.8")
                    .GET()
                    .build();
            HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() >= 400) {
                return new FetchOutcome(
                        new FetchedSource(label, "", "HTTP " + response.statusCode() + " для " + trimmed),
                        null
                );
            }
            byte[] body = response.body();
            if (body == null || body.length == 0) {
                return new FetchOutcome(new FetchedSource(label, "", "пустой ответ: " + trimmed), null);
            }
            if (body.length > MAX_BYTES) {
                body = slice(body, MAX_BYTES);
            }
            String contentType = response.headers().firstValue("content-type").orElse("").toLowerCase(Locale.ROOT);
            String path = URI.create(trimmed).getPath();
            boolean looksPdf = contentType.contains("pdf")
                    || (path != null && path.toLowerCase(Locale.ROOT).endsWith(".pdf"));
            if (looksPdf || startsWithPdf(body)) {
                String text = extractPdf(body);
                if (text == null || text.isBlank()) {
                    return new FetchOutcome(
                            new FetchedSource(label, "", "не удалось извлечь текст PDF: " + trimmed),
                            null
                    );
                }
                return new FetchOutcome(
                        new FetchedSource(label + " (" + trimmed + ")", truncate(text, MAX_CHARS_PER_SOURCE), null),
                        null
                );
            }
            String html = null;
            String text;
            if (contentType.contains("html") || looksLikeHtml(body)) {
                html = new String(body, guessCharset(contentType));
                text = htmlToText(html);
            } else {
                text = new String(body, guessCharset(contentType));
            }
            if (text == null || text.isBlank()) {
                return new FetchOutcome(
                        new FetchedSource(label, "", "не удалось извлечь текст: " + trimmed),
                        html
                );
            }
            int limit = "website".equals(label) ? MAX_CHARS_HOMEPAGE : MAX_CHARS_PER_SOURCE;
            return new FetchOutcome(
                    new FetchedSource(label + " (" + trimmed + ")", truncate(text, limit), null),
                    html
            );
        } catch (Exception ex) {
            log.warn("Fetch failed for {}: {}", trimmed, ex.getMessage());
            return new FetchOutcome(
                    new FetchedSource(label, "", "ошибка загрузки " + trimmed + ": " + ex.getMessage()),
                    null
            );
        }
    }

    private static List<String> withCorpHomes(List<String> related) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String url : related) {
            out.add(url);
            try {
                URI uri = URI.create(url);
                String host = host(uri);
                if (host != null && host.startsWith("corp.")) {
                    out.add(uri.getScheme() + "://" + host + "/");
                }
            } catch (Exception ignored) {
                // skip
            }
        }
        List<String> ranked = new ArrayList<>(out);
        ranked.sort((a, b) -> Integer.compare(scoreRelated(b), scoreRelated(a)));
        return ranked;
    }

    List<String> discoverRelated(String baseUrl, String html) {
        if (html == null || html.isBlank()) {
            return List.of();
        }
        URI base;
        try {
            base = URI.create(baseUrl);
        } catch (Exception ex) {
            return List.of();
        }
        LinkedHashSet<String> found = new LinkedHashSet<>();
        Matcher matcher = HREF.matcher(html);
        while (matcher.find()) {
            String href = matcher.group(1).trim();
            if (href.startsWith("javascript:") || href.startsWith("mailto:") || href.startsWith("tel:")) {
                continue;
            }
            String absolute = resolveUrl(base, href);
            if (absolute == null) {
                continue;
            }
            String low = absolute.toLowerCase(Locale.ROOT);
            boolean hint = RELATED_HINTS.stream().anyMatch(low::contains);
            // same site corp.* subdomain is valuable for advertiser pages
            boolean corpSibling = isCorpSibling(base, absolute);
            if (!(hint || corpSibling)) {
                continue;
            }
            if (!sameSiteFamily(base, absolute)) {
                continue;
            }
            found.add(absolute);
            if (found.size() >= MAX_DISCOVERED) {
                break;
            }
        }
        // Prefer media/reklama pages first
        List<String> ranked = new ArrayList<>(found);
        ranked.sort((a, b) -> Integer.compare(scoreRelated(b), scoreRelated(a)));
        return ranked;
    }

    private static int scoreRelated(String url) {
        String low = url.toLowerCase(Locale.ROOT);
        int score = 0;
        if (low.contains("media_index") || low.contains("mediakit")) score += 50;
        if (low.contains("reklama") || low.contains("advert") || low.contains("banner")) score += 40;
        if (low.contains("requirements") || low.contains("corp.")) score += 30;
        if (low.contains("trade") && low.contains("corp.")) score += 20;
        // bare corp home often holds audience KPIs
        if (low.matches("https?://corp\\.[^/]+/?")) score += 45;
        return score;
    }

    private static boolean isCorpSibling(URI base, String absolute) {
        try {
            URI other = URI.create(absolute);
            String bh = host(base);
            String oh = host(other);
            if (bh == null || oh == null) {
                return false;
            }
            String root = registrableHint(bh);
            return oh.startsWith("corp.") && oh.endsWith(root);
        } catch (Exception ex) {
            return false;
        }
    }

    private static boolean sameSiteFamily(URI base, String absolute) {
        try {
            URI other = URI.create(absolute);
            String bh = host(base);
            String oh = host(other);
            if (bh == null || oh == null) {
                return false;
            }
            String br = registrableHint(bh);
            String or = registrableHint(oh);
            return br.equals(or);
        } catch (Exception ex) {
            return false;
        }
    }

    private static String host(URI uri) {
        return uri.getHost() == null ? null : uri.getHost().toLowerCase(Locale.ROOT);
    }

    /** crude eTLD+1-ish: exkavator.ru from www.exkavator.ru / corp.exkavator.ru */
    private static String registrableHint(String host) {
        String[] parts = host.split("\\.");
        if (parts.length >= 2) {
            return parts[parts.length - 2] + "." + parts[parts.length - 1];
        }
        return host;
    }

    private static String resolveUrl(URI base, String href) {
        try {
            URI resolved = base.resolve(href);
            if (!"http".equalsIgnoreCase(resolved.getScheme()) && !"https".equalsIgnoreCase(resolved.getScheme())) {
                return null;
            }
            // drop fragments/query noise for dedupe later via normalize
            return resolved.toString();
        } catch (Exception ex) {
            return null;
        }
    }

    private static String normalizeUrl(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(url.trim());
            String scheme = Optional.ofNullable(uri.getScheme()).orElse("https").toLowerCase(Locale.ROOT);
            String host = Optional.ofNullable(uri.getHost()).orElse("").toLowerCase(Locale.ROOT);
            if (host.isBlank()) {
                return null;
            }
            String path = uri.getPath() == null || uri.getPath().isBlank() ? "/" : uri.getPath();
            if (path.length() > 1 && path.endsWith("/")) {
                path = path.substring(0, path.length() - 1);
            }
            return scheme + "://" + host + path;
        } catch (Exception ex) {
            return url.trim().toLowerCase(Locale.ROOT);
        }
    }

    private Optional<FetchedSource> extractFile(String name, Path path) throws IOException {
        String lower = name == null ? path.getFileName().toString() : name;
        lower = lower.toLowerCase(Locale.ROOT);
        byte[] bytes = Files.readAllBytes(path);
        if (bytes.length > MAX_BYTES) {
            bytes = slice(bytes, MAX_BYTES);
        }
        String text;
        if (lower.endsWith(".pdf") || startsWithPdf(bytes)) {
            text = extractPdf(bytes);
        } else if (lower.endsWith(".html") || lower.endsWith(".htm")) {
            text = htmlToText(new String(bytes, StandardCharsets.UTF_8));
        } else {
            text = new String(bytes, StandardCharsets.UTF_8);
        }
        if (text == null || text.isBlank()) {
            return Optional.of(new FetchedSource(name, "", "пустой текст из файла " + name));
        }
        return Optional.of(new FetchedSource("file:" + name, truncate(text, MAX_CHARS_PER_SOURCE), null));
    }

    private static String extractPdf(byte[] bytes) throws IOException {
        try (PDDocument document = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(document);
        }
    }

    static String htmlToText(String html) {
        if (html == null) {
            return "";
        }
        String withoutScripts = html
                .replaceAll("(?is)<script[^>]*>.*?</script>", " ")
                .replaceAll("(?is)<style[^>]*>.*?</style>", " ")
                .replaceAll("(?is)<noscript[^>]*>.*?</noscript>", " ")
                .replaceAll("(?is)<svg[^>]*>.*?</svg>", " ");
        String text = withoutScripts.replaceAll("(?is)<[^>]+>", " ");
        text = text
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">");
        // drop leftover JS snippets common on Tilda pages
        text = text.replaceAll("(?i)function\\s+\\w+\\s*\\([^)]*\\)\\s*\\{[^}]{0,400}\\}", " ");
        return text.replaceAll("\\s+", " ").trim();
    }

    private static boolean looksLikeHtml(byte[] body) {
        String head = new String(body, 0, Math.min(body.length, 200), StandardCharsets.ISO_8859_1)
                .toLowerCase(Locale.ROOT);
        return head.contains("<html") || head.contains("<!doctype");
    }

    private static boolean startsWithPdf(byte[] body) {
        return body.length >= 4
                && body[0] == '%'
                && body[1] == 'P'
                && body[2] == 'D'
                && body[3] == 'F';
    }

    private static Charset guessCharset(String contentType) {
        if (contentType != null && contentType.contains("charset=")) {
            try {
                String raw = contentType.substring(contentType.indexOf("charset=") + 8).trim();
                int semi = raw.indexOf(';');
                if (semi > 0) {
                    raw = raw.substring(0, semi);
                }
                return Charset.forName(raw.replace("\"", ""));
            } catch (Exception ignored) {
                // fall through
            }
        }
        return StandardCharsets.UTF_8;
    }

    private static byte[] slice(byte[] body, int max) {
        byte[] copy = new byte[max];
        System.arraycopy(body, 0, copy, 0, max);
        return copy;
    }

    private static String truncate(String text, int maxChars) {
        if (text.length() <= maxChars) {
            return text;
        }
        // keep head + tail: stats often sit in hero/footer blocks
        int head = (int) (maxChars * 0.7);
        int tail = maxChars - head - 20;
        if (tail < 100) {
            return text.substring(0, maxChars) + "\n…[обрезано]";
        }
        return text.substring(0, head) + "\n…[середина обрезана]…\n" + text.substring(text.length() - tail);
    }

    @FunctionalInterface
    public interface PathResolver {
        Path resolve(String cardId, String storedName);
    }
}
