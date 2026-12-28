package com.projectforecast.web;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
@Profile("local-web")
class NewsProvider {
    private static final Map<String,String> SOURCES = Map.of(
            "punchng.com", "Punch", "premiumtimesng.com", "Premium Times",
            "channelstv.com", "Channels TV", "businessday.ng", "BusinessDay",
            "theguardian.com", "The Guardian");
    private static final URI ENDPOINT = URI.create("https://newsapi.org/v2/everything?language=en&sortBy=publishedAt"
            + "&pageSize=50&searchIn=title,description&q=Nigeria%20OR%20Nigerian%20OR%20AFCON%20OR%20Asake%20OR%20NGX"
            + "&domains=" + String.join(",", SOURCES.keySet().stream().sorted().toList()));
    private static final JsonMapper JSON = new JsonMapper();
    private final NewsImport inbox;
    private final boolean enabled;
    private final Path keyFile;
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile Health health;

    record Health(Instant scanned, String status, int received, int imported, int skipped) {}
    record Article(NewsImport.Item item, OffsetDateTime published) {}
    record Batch(List<Article> articles, int skipped) {}

    NewsProvider(NewsImport inbox, @Value("${forecast.newsapi.enabled:false}") boolean enabled,
                 @Value("${forecast.accounts-file}") Path accounts) {
        this.inbox = inbox;
        this.enabled = enabled;
        keyFile = accounts.resolveSibling("newsapi.key");
        health = new Health(null, enabled ? "Waiting for scan" : "Disabled", 0, 0, 0);
    }

    Health health() { return health; }

    @Scheduled(fixedDelayString = "PT15M")
    void poll() {
        if (enabled && running.compareAndSet(false, true)) Thread.startVirtualThread(this::fetch);
    }

    static HttpRequest request(String key) {
        return HttpRequest.newBuilder(ENDPOINT).header("X-Api-Key", key)
                .header("Accept", "application/json").timeout(Duration.ofSeconds(10)).GET().build();
    }

    private void fetch() {
        try {
            if (!Files.isRegularFile(keyFile, LinkOption.NOFOLLOW_LINKS) ||
                    !Files.getPosixFilePermissions(keyFile, LinkOption.NOFOLLOW_LINKS)
                            .equals(PosixFilePermissions.fromString("rw-------"))) {
                health = new Health(Instant.now(), "Private key file missing or permissions incorrect", 0, 0, 0);
                return;
            }
            String key;
            try (var input = Files.newInputStream(keyFile, LinkOption.NOFOLLOW_LINKS)) {
                key = new String(input.readNBytes(513), java.nio.charset.StandardCharsets.US_ASCII).strip();
                if (!key.matches("[A-Za-z0-9_-]{8,256}")) throw new IOException();
            }
            try (var client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                    .connectTimeout(Duration.ofSeconds(4)).build()) {
                var response = client.send(request(key), BodyHandlers.limiting(BodyHandlers.ofByteArray(), 524288));
                if (response.statusCode() != 200) {
                    health = new Health(Instant.now(), "HTTP " + response.statusCode(), 0, 0, 0);
                    return;
                }
                var batch = parse(response.body(), Instant.now());
                int imported = inbox.importProvider(batch.articles());
                health = new Health(Instant.now(), "Connected", batch.articles().size() + batch.skipped(),
                        imported, batch.skipped());
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException failure) {
            health = new Health(Instant.now(), "Scan failed. Check access, feed and database.", 0, 0, 0);
        } finally {
            running.set(false);
        }
    }

    static Batch parse(byte[] bytes, Instant now) {
        if (bytes.length > 524288) throw new IllegalArgumentException();
        var root = JSON.readTree(bytes);
        var rows = root.path("articles");
        if (!"ok".equals(root.path("status").asString("")) || !rows.isArray() || rows.size() > 50)
            throw new IllegalArgumentException();
        var accepted = new ArrayList<Article>();
        for (JsonNode row : rows) {
            try {
                String url = row.path("url").asString("");
                URI uri = URI.create(url);
                if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getRawUserInfo() != null
                        || uri.getPort() != -1 || !NewsImport.text(url, 1024)) continue;
                String publisher = SOURCES.get(uri.getHost().replaceFirst("^www[.]", ""));
                String title = row.path("title").asString("");
                String summary = row.path("description").asString("");
                if (publisher == null || !NewsImport.text(title, 180) || !NewsImport.text(summary, 800)
                        || title.equals("[Removed]") || summary.equals("[Removed]")) continue;
                var published = OffsetDateTime.parse(row.path("publishedAt").asString("")).withOffsetSameInstant(ZoneOffset.UTC);
                if (published.toInstant().isAfter(now)) continue;
                var item = new NewsImport.Item(null, publisher, url, published.toLocalDate(), title, summary);
                accepted.add(new Article(item, published));
            } catch (IllegalArgumentException | java.time.DateTimeException invalid) {
                // One malformed provider entry cannot suppress the rest of the batch.
            }
        }
        return new Batch(accepted, rows.size() - accepted.size());
    }
}
