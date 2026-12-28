package com.projectforecast.web;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

class NewsProviderTest {
    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");

    @Test
    void sendsKeyOnlyInHeader() {
        var request = NewsProvider.request("dummy-value");
        assertThat(request.uri().getHost()).isEqualTo("newsapi.org");
        assertThat(request.uri().getScheme()).isEqualTo("https");
        assertThat(request.uri().getQuery()).doesNotContain("dummy-value");
        assertThat(request.headers().firstValue("X-Api-Key")).contains("dummy-value");
        assertThat(request.timeout()).isPresent();
    }

    @Test
    void validatesMixedResultsAndTimeZones() {
        String row = """
                {"title":"NGX outlook","description":"Local test","publishedAt":"2026-12-28T00:30:00+01:00",
                "url":"https://www.premiumtimesng.com/example"}
                """;
        String rows = String.join(",", row, row.replace("2026", "2027"), row.replace("https", "http"),
                row.replace(".com/", ".com.example.org/"), row.replace("www.", "user@www."), "{}", row.replace("Local test",""));
        var batch = NewsProvider.parse(("{\"status\":\"ok\",\"articles\":[" + rows + "]}").getBytes(StandardCharsets.UTF_8), NOW);
        assertThat(batch.skipped()).isEqualTo(6);
        assertThat(batch.articles()).singleElement().satisfies(article -> {
            assertThat(article.item().date().toString()).isEqualTo("2026-12-27");
            assertThat(article.item().publisher()).isEqualTo("Premium Times");
        });
        assertThatIllegalArgumentException().isThrownBy(() -> NewsProvider.parse(new byte[524289], NOW));
        assertThatIllegalArgumentException().isThrownBy(() -> NewsProvider.parse(
                "{\"status\":\"error\",\"articles\":[]}".getBytes(StandardCharsets.UTF_8), NOW));
    }

    @Test
    void matchingUsesDistinctTermsAndLeavesTiesUnassigned() {
        assertThat(NewsMatch.suggest("MPC meeting", "NGX").event()).isEqualTo("mpc-309");
        assertThat(NewsMatch.suggest("The All-Share Index", "").event()).isEqualTo("ngx-26");
        assertThat(NewsMatch.suggest("Asake and Ayra Starr", "").event()).isNull();
        assertThat(NewsMatch.suggest("AFCON", "AFCON").event()).isEqualTo("afcon-27");
        assertThat(NewsMatch.suggest("unrelated", "AMPC and NGXchange").event()).isNull();
        assertThat(NewsMatch.suggest("Super Falcons", "Brazil 2027").event()).isNull();
    }
}
