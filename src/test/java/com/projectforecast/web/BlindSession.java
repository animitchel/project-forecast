package com.projectforecast.web;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Test classpath only. Uses the existing MFA investigation routes and CSRF filter. */
@Profile("blind-run")
@RestController
@RequestMapping("/api/staff/liquidity-investigations/blind")
public class BlindSession {
    record Book(String market, String outcome) {}
    record Note(UUID key, String market, String outcome, String side, String rule, int second,
                String confidence, String evidence) {}
    record Board(Instant start, List<Book> books, List<Note> observations, InvestigationEvidence.Window window) {}

    private final JdbcClient db;
    private final LinkedHashMap<UUID, Note> notes = new LinkedHashMap<>();
    private Instant start;
    private List<Book> books;

    BlindSession(JdbcClient db) { this.db = db; }

    public synchronized void openBrowserFixture() {
        start = Instant.now().minusSeconds(1200);
        books = List.of(new Book("fictional-final", "YES"));
    }

    synchronized void open(Instant start, List<RehearsalBook> plan) {
        this.start = start;
        books = plan.stream().map(b -> new Book(b.market(), b.outcome().name())).toList();
    }

    @GetMapping
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 10)
    public synchronized Board read(@RequestParam(required = false) String market) {
        if (books == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var book = books.stream().filter(b -> market == null || market.equals(b.market)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var window = InvestigationEvidence.read(db, book.market, book.outcome,
                start.plusSeconds(600).atOffset(ZoneOffset.UTC), start.plusSeconds(1200).atOffset(ZoneOffset.UTC));
        return new Board(start, books, List.copyOf(notes.values()), window);
    }

    @PostMapping("/actions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void record(@RequestBody Note note) {
        if (books == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (note.key == null || !books.contains(new Book(note.market, note.outcome))
                || note.second < 0 || note.second > 1200 || note.rule == null || note.side == null
                || !Set.of("SHORTAGE", "WAITING", "SLIPPAGE", "WITHDRAWAL").contains(note.rule)
                || !(note.rule.equals("SHORTAGE") ? note.side.equals("BOOK") : Set.of("BUY","SELL").contains(note.side))
                || note.confidence == null || !Set.of("LOW","MEDIUM","HIGH").contains(note.confidence)
                || note.evidence == null || note.evidence.isBlank() || note.evidence.length() > 500
                || note.evidence.chars().anyMatch(Character::isISOControl))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (notes.size() >= 200 && !notes.containsKey(note.key)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        var prior = notes.putIfAbsent(note.key, note);
        if (prior != null && !prior.equals(note)) throw new ResponseStatusException(HttpStatus.CONFLICT);
    }

    synchronized List<Note> freeze() {
        books = null;
        return List.copyOf(notes.values());
    }
}
