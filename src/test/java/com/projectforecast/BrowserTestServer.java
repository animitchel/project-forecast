package com.projectforecast;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.support.GenericApplicationContext;

/** Test-classpath launcher. The application jar does not contain the adjustable clock. */
public final class BrowserTestServer {
    public static void main(String[] args) {
        String schema = System.getenv("SPRING_FLYWAY_SCHEMAS");
        String clockFile = System.getenv("FORECAST_E2E_CLOCK");
        if (schema == null || !schema.matches("browser_[0-9a-f]{32}") || clockFile == null) {
            throw new IllegalStateException("The browser test server requires an isolated schema and clock");
        }
        var clock = new AdjustableClock(Path.of(clockFile), ZoneOffset.UTC);
        new SpringApplicationBuilder(ForecastApplication.class).profiles("blind-run")
                .initializers(app -> ((GenericApplicationContext) app).registerBean(
                        "browserClock", Clock.class, () -> clock, definition -> definition.setPrimary(true)))
                .run(args).getBean(com.projectforecast.web.BlindSession.class).openBrowserFixture();
    }

    private static final class AdjustableClock extends Clock {
        private final Path file;
        private final ZoneId zone;

        private AdjustableClock(Path file, ZoneId zone) {
            this.file = file;
            this.zone = zone;
        }

        @Override public ZoneId getZone() { return zone; }
        @Override public Clock withZone(ZoneId zone) { return new AdjustableClock(file, zone); }

        @Override
        public Instant instant() {
            try {
                return Instant.now().plusSeconds(Long.parseLong(Files.readString(file).strip()));
            } catch (java.nio.file.NoSuchFileException e) {
                return Instant.now();
            } catch (IOException e) {
                throw new IllegalStateException("Could not read browser test clock", e);
            }
        }
    }
}
