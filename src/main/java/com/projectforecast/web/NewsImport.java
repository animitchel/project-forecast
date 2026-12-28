package com.projectforecast.web;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@Component
@Profile("local-web")
class NewsImport {
    private static final Map<String,String> HOSTS = Map.of(
            "CAF", "www.cafonline.com", "INEC", "www.inecnigeria.org", "CBN", "www.cbn.gov.ng",
            "Recording Academy", "www.grammy.com", "Nigerian Exchange", "doclib.ngxgroup.com");
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private final JdbcClient db;
    private final TransactionTemplate transactions;
    private final Path inbox;

    record Item(String eventId, String publisher, String url, LocalDate date, String headline, String summary) {}
    record Health(Instant scanned, String status, int imported) {}
    private volatile Health health = new Health(null, "Waiting for first scan", 0);

    NewsImport(JdbcClient db, PlatformTransactionManager manager, @Value("${forecast.accounts-file}") Path accounts) {
        this.db = db;
        this.transactions = new TransactionTemplate(manager);
        this.transactions.setTimeout(4);
        inbox = accounts.resolveSibling("incoming-news.json");
    }

    static boolean text(String value, int limit) {
        return value != null && !value.isBlank() && value.length() <= limit &&
                value.chars().noneMatch(c -> c == 0 || Character.getType(c) == Character.FORMAT);
    }

    static void validate(Item item, LocalDate today) {
        if (item == null || !text(item.url(), 1024) || (item.eventId() != null && !text(item.eventId(), 100))
                || !text(item.headline(), 180) || !text(item.summary(), 800)
                || item.date() == null || item.date().isAfter(today) || item.publisher() == null)
            throw new IllegalArgumentException();
        var uri = URI.create(item.url());
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null ||
                !uri.getHost().equals(HOSTS.get(item.publisher())) || uri.getRawUserInfo() != null || uri.getPort() != -1)
            throw new IllegalArgumentException();
    }

    private int insert(Item item, java.time.OffsetDateTime published) {
        var match = item.eventId() == null ? NewsMatch.suggest(item.headline(), item.summary()) :
                new NewsMatch(item.eventId(), "Provided");
        return db.sql("""
                insert into news_candidate(event_id,publisher,url,source_date,headline,summary,origin,match_reason,source_time)
                values (:event,:publisher,:url,:date,:headline,:summary,:origin,:reason,:published)
                on conflict (url) do nothing
                """).param("event", match.event()).param("publisher", item.publisher())
                .param("url", item.url()).param("date", item.date()).param("headline", item.headline())
                .param("summary", item.summary()).param("origin", published == null ? "Inbox" : "NewsAPI")
                .param("reason", match.reason()).param("published", published).update();
    }

    int importProvider(java.util.List<NewsProvider.Article> articles) {
        return transactions.execute(status -> {
            db.sql("set local lock_timeout='500ms'").update();
            int count = 0;
            for (var article : articles) count += insert(article.item(), article.published());
            return count;
        });
    }

    Health health() { return health; }

    @Scheduled(fixedDelayString = "${forecast.news-delay:PT1M}")
    synchronized void scan() {
        boolean sample = Files.notExists(inbox, LinkOption.NOFOLLOW_LINKS);
        if (!sample && !Files.isRegularFile(inbox, LinkOption.NOFOLLOW_LINKS)) {
            health = new Health(Instant.now(), "Scan failed. Expected a regular file.", 0);
            return;
        }
        try (InputStream input = sample ? getClass().getResourceAsStream("/news-inbox.json") :
                Files.newInputStream(inbox, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(262145);
            if (bytes.length > 262144) throw new IllegalArgumentException();
            var items = JSON.readValue(bytes, Item[].class);
            if (items.length > 100) throw new IllegalArgumentException();
            int added = transactions.execute(status -> {
                db.sql("set local lock_timeout='500ms'").update();
                var today = db.sql("select (now() at time zone 'UTC')::date").query(LocalDate.class).single();
                int count = 0;
                for (var item : items) {
                    validate(item, today);
                    count += insert(item, null);
                }
                return count;
            });
            health = new Health(Instant.now(), sample ? "Bundled example" : "Local inbox", added);
        } catch (IOException | RuntimeException e) {
            health = new Health(Instant.now(), "Scan failed. Check the file, question IDs and database.", 0);
        }
    }
}
