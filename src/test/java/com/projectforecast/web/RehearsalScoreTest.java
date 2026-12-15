package com.projectforecast.web;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.projectforecast.web.RehearsalScore.*;
import static org.assertj.core.api.Assertions.*;

class RehearsalScoreTest {
    @TempDir Path temp;
    private static final String PLAN = "book-100,YES,PULL,35,6,3\n";
    private static final String KEY = "d".repeat(64) + "\nX,book-100,YES,SELL,WITHDRAWAL,600,900,MATERIAL,Y\n";

    @Test
    void sealDoesNotPublishLabelsAndRejectsOverlapOrPlanChanges() throws Exception {
        var dir = temp.resolve("case");
        assertThatThrownBy(() -> seal(dir, PLAN, KEY + "Y,book-100,YES,SELL,WITHDRAWAL,900,950,BENIGN,Y\n",
                "a".repeat(40))).isInstanceOf(IllegalArgumentException.class);
        var pin = seal(dir, PLAN, KEY, "a".repeat(40));
        assertThat(verify(dir, pin)).isEqualTo(PLAN);
        assertThat(Files.readString(dir.resolve("manifest"))).doesNotContain("MATERIAL", "WITHDRAWAL");
        assertThatThrownBy(() -> score(dir, KEY, pin, "fake")).isInstanceOf(java.io.IOException.class);
        Files.writeString(dir.resolve("plan.csv"), PLAN.replace("35", "36"));
        assertThatThrownBy(() -> verify(dir, pin)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void countSilentCasesExtrasWrongSidesIncompleteAndUncertainDecisions() {
        var signal = new Signal("book-100", "YES", "SELL", "WITHDRAWAL");
        var other = new Signal("book-100", "YES", "BUY", "WITHDRAWAL");
        var labels = List.of(new Label("1", signal, 0, 300, true, true),
                new Label("2", signal, 301, 600, true, true),
                new Label("3", signal, 601, 900, false, true),
                new Label("4", signal, 901, 1200, true, false));
        var alerts = List.of(new Alert(2, signal, 300, "DUPLICATE", 10, 11, "OPENING"),
                new Alert(1, signal, 0, "EXPECTED", 9, 30, "SAMPLES"),
                new Alert(3, other, 500, "PENDING", -1, -1, "NONE"),
                new Alert(4, signal, 900, "FALSE_POSITIVE", 18, 20, "EXECUTIONS"),
                new Alert(5, signal, 1000, "INSUFFICIENT", 45, 90, "GAP"));
        var note = new Observation(signal, 410);
        assertThat(evaluate(labels, alerts, List.of(note, note))).contains("hits=2 misses=1 falseAlarms=1 quiet=0",
                "duplicates=1 unmatched=1", "correct=1/2", "silentDiscoveries=1/1", "incorrectDismissals=1",
                "inconclusive=1", "medianAck=10s medianReview=20s", "evidenceGaps=1");
        assertThat(evaluate(labels, List.of(), List.of())).contains("precision=n/a", "misses=3", "accuracy=n/a");
    }

    @Test
    void notesAreSeparateIdempotentAndClosedAtFreeze() {
        var session = new BlindSession(null);
        session.open(Instant.EPOCH, RehearsalBook.parse(PLAN));
        var key = UUID.randomUUID();
        var note = new BlindSession.Note(key, "book-100", "YES", "SELL", "WITHDRAWAL", 710, "HIGH", "Bids lost");
        session.record(note);
        session.record(note);
        assertThatThrownBy(() -> session.record(new BlindSession.Note(key, "book-100", "YES", "SELL",
                "WITHDRAWAL", 711, "HIGH", "Other"))).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThat(session.freeze()).containsExactly(note);
        assertThatThrownBy(() -> session.record(note)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }
}
