package com.projectforecast.web;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class NewsImportTest {
    private final LocalDate today = LocalDate.of(2026, 12, 27);

    private NewsImport.Item item(String url, LocalDate day) {
        return new NewsImport.Item("mpc-309", "CBN", url, day, "Meeting", "Calendar update");
    }

    @Test
    void restrictsSourceAndPublicationDate() {
        String valid = "https://www.cbn.gov.ng/MonetaryPolicy/calendar.html";
        NewsImport.validate(item(valid, today), today);
        for (String url : List.of("http://www.cbn.gov.ng/", "https://www.cbn.gov.ng.example.org/",
                "https://www.cbn.gov.ng@example.org/", "https://user@www.cbn.gov.ng/",
                "https://www.cbn.gov.ng:8443/", "https://www.cafonline.com/", "file:///tmp/inbox")) {
            assertThatIllegalArgumentException().isThrownBy(() -> NewsImport.validate(item(url, today), today));
        }
        assertThatIllegalArgumentException().isThrownBy(() -> NewsImport.validate(item(valid, today.plusDays(1)), today));
    }
}
