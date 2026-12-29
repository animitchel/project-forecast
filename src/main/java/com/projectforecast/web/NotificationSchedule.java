package com.projectforecast.web;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

record NotificationSchedule(boolean smart, String quietStart, String quietEnd, String digestAt) {
    static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    private static final String TIME = "([01][0-9]|2[0-3]):[0-5][0-9]";

    boolean valid() {
        return quietStart != null && quietEnd != null && digestAt != null
                && (digestAt.isEmpty() || digestAt.matches(TIME))
                && ((quietStart.isEmpty() && quietEnd.isEmpty()) ||
                    (quietStart.matches(TIME) && quietEnd.matches(TIME) && !quietStart.equals(quietEnd)));
    }

    private ZonedDateTime outsideQuietHours(ZonedDateTime time) {
        if (quietStart.isEmpty()) return time;
        LocalTime start = LocalTime.parse(quietStart), end = LocalTime.parse(quietEnd), local = time.toLocalTime();
        boolean overnight = start.isAfter(end);
        boolean quiet = overnight ? !local.isBefore(start) || local.isBefore(end)
                : !local.isBefore(start) && local.isBefore(end);
        if (!quiet) return time;
        return time.with(end).plusDays(overnight && !local.isBefore(start) ? 1 : 0);
    }

    Instant due(Instant created, Instant retry, boolean email, boolean closing) {
        var time = created.atZone(LAGOS);
        if (email && !digestAt.isEmpty()) {
            // A digest scheduled in quiet hours includes alerts through the actual release time.
            var slot = time.with(LocalTime.parse(digestAt));
            var previous = outsideQuietHours(slot.minusDays(1));
            if (previous.isAfter(time)) time = previous;
            else {
                var today = outsideQuietHours(slot);
                time = today.isAfter(time) ? today : outsideQuietHours(slot.plusDays(1));
            }
        } else if (smart && !closing) {
            time = time.truncatedTo(ChronoUnit.MINUTES).plusMinutes(5 - time.getMinute() % 5);
        }
        return outsideQuietHours(time.toInstant().isBefore(retry) ? retry.atZone(LAGOS) : time).toInstant();
    }

    boolean quiet(Instant now) {
        var time = now.atZone(LAGOS);
        return outsideQuietHours(time).isAfter(time);
    }
}
