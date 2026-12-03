package com.projectforecast.web;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.projectforecast.Settlement;
import com.projectforecast.PilotPolicy;

@Service
@Profile("local-web")
class Resolutions {
    private static final String PROPOSALS = """
            select p.version, p.resolver, p.outcome, p.source_kind, p.evidence, p.rationale, p.proposed_at,
                pub.reviewed_at as published_at, fin.reviewed_at as finalized_at, pub.reviewer, fin.reviewer as final_reviewer,
                t.challenge_hours
            from resolution_proposal p
            join resolution_terms t on t.market_id = p.market_id
            left join resolution_review pub on pub.market_id = p.market_id and pub.version = p.version and pub.step = 'PUBLISHED'
            left join resolution_review fin on fin.market_id = p.market_id and fin.version = p.version and fin.step = 'FINAL'
            where p.market_id = :market
            """;
    private static final String CHALLENGES = """
            select c.id, c.version, c.reason, c.submitted_at, c.trader_id,
                d.upheld, d.rationale as decision, d.reviewer, d.decided_at
            from resolution_challenge c left join challenge_decision d on d.challenge_id = c.id
            where c.market_id = :market
            """;

    private final JdbcClient db;
    private final Settlement settlement;
    private final Clock clock;
    private final PilotPolicy pilot;

    Resolutions(JdbcClient db, Settlement settlement, Clock clock, PilotPolicy pilot) {
        this.db = db;
        this.settlement = settlement;
        this.clock = clock;
        this.pilot = pilot;
    }

    @Transactional
    public int propose(String market, String actor, ProposalInput input) {
        lockClosed(market);
        staff(market, actor, "RESOLVER");
        OffsetDateTime now = now();
        if (input.outcome() == null || input.sourceKind() == null) {
            throw error(HttpStatus.BAD_REQUEST, "Choose an outcome and evidence source");
        }
        if (input.sourceKind() != Source.PRIMARY && now.isBefore(terms(market).evidenceDeadline())) {
            throw error(HttpStatus.CONFLICT, "Wait until the published evidence deadline to use fallback or no-source evidence");
        }
        if (input.sourceKind() == Source.NONE && input.outcome() != Outcome.VOID) {
            throw error(HttpStatus.BAD_REQUEST, "No-source evidence can only support VOID");
        }
        Proposal previous = latest(market);
        if (previous != null) {
            var challenges = challenges(market, previous.version());
            require(previous.finalizedAt() == null && (previous.publishedAt() == null
                    || (challenges.stream().anyMatch(c -> Boolean.TRUE.equals(c.upheld()))
                    && challenges.stream().noneMatch(c -> c.upheld() == null))),
                    "Resolve challenges before replacing a published proposal");
        }
        int version = previous == null ? 1 : Math.incrementExact(previous.version());
        db.sql("""
                insert into resolution_proposal(market_id, version, resolver, outcome, source_kind, evidence, rationale, proposed_at)
                values (:market, :version, :actor, :outcome, :source, :evidence, :rationale, :now)
                """).param("market", market).param("version", version).param("actor", actor)
                .param("outcome", input.outcome().name()).param("source", input.sourceKind().name())
                .param("evidence", text(input.evidence(), 4000, "Evidence snapshot"))
                .param("rationale", text(input.rationale(), 2000, "Rationale")).param("now", now).update();
        return version;
    }

    @Transactional
    public void publish(String market, int version, String actor) {
        lockClosed(market);
        Proposal proposal = active(market, version);
        reviewAuthority(market, proposal, actor);
        require(proposal.publishedAt() == null, "The proposal has already been published");
        review(market, version, actor, "PUBLISHED", now());
    }

    @Transactional
    public void challenge(String market, int version, String trader, String reason) {
        lockClosed(market);
        requireTraderMarket(market, trader);
        Proposal proposal = active(market, version);
        boolean eligible = db.sql("""
                select eligible from trader where id = :actor for update
                """).param("actor", trader).query(Boolean.class).optional().orElse(false);
        if (!eligible) {
            throw error(HttpStatus.FORBIDDEN, "Only eligible traders can challenge this market");
        }
        OffsetDateTime now = now();
        require(proposal.finalizedAt() == null && proposal.deadline() != null && now.isBefore(proposal.deadline()),
                "The proposal is outside its challenge window");
        int inserted = db.sql("""
                insert into resolution_challenge(market_id, version, trader_id, reason, submitted_at)
                values (:market, :version, :actor, :reason, :now)
                on conflict (market_id, version, trader_id) do nothing
                """).param("market", market).param("version", version).param("actor", trader)
                .param("reason", text(reason, 2000, "Challenge reason")).param("now", now).update();
        require(inserted == 1, "You have already challenged this proposal");
    }

    @Transactional
    public void decide(String market, int version, long challenge, String actor, DecisionInput input) {
        lockClosed(market);
        Proposal proposal = active(market, version);
        reviewAuthority(market, proposal, actor);
        require(proposal.publishedAt() != null && proposal.finalizedAt() == null, "The proposal is not awaiting review");
        if (input.upheld() == null) {
            throw error(HttpStatus.BAD_REQUEST, "Choose whether to uphold or reject the challenge");
        }
        int created = db.sql("""
                insert into challenge_decision(challenge_id, reviewer, upheld, rationale, decided_at)
                select id, :actor, :upheld, :reason, :now from resolution_challenge
                where id = :id and market_id = :market and version = :version
                on conflict (challenge_id) do nothing
                """).param("id", challenge).param("market", market).param("version", version).param("actor", actor)
                .param("upheld", input.upheld()).param("reason", text(input.rationale(), 2000, "Decision rationale"))
                .param("now", now()).update();
        require(created == 1, "Challenge is unavailable or already decided");
    }

    @Transactional
    public void finalizeOutcome(String market, int version, String actor) {
        lockClosed(market);
        Proposal proposal = active(market, version);
        reviewAuthority(market, proposal, actor);
        OffsetDateTime now = now();
        require(proposal.finalizedAt() == null && proposal.deadline() != null && !now.isBefore(proposal.deadline()),
                "The challenge window must end before final approval");
        staff(market, proposal.reviewer(), "RESOLUTION_REVIEWER");
        require(challenges(market, version).stream().allMatch(c -> Boolean.FALSE.equals(c.upheld())),
                "Pending or upheld challenges prevent final approval");
        review(market, version, actor, "FINAL", now);
        settlement.plan(market, version, proposal.outcome(), now);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TraderView traderView(String market, String trader) {
        requireTraderMarket(market, trader);
        Terms terms = termsOrNull(market);
        if (terms == null) {
            return new TraderView(null, List.of(), null, null, false);
        }
        var published = db.sql(PROPOSALS + " and pub.reviewed_at is not null order by p.version desc")
                .param("market", market).query(Proposal.class).list();
        Proposal active = latest(market);
        Challenge own = active == null || active.publishedAt() == null ? null :
                db.sql(CHALLENGES + " and c.version = :version and c.trader_id = :trader")
                        .param("market", market).param("version", active.version()).param("trader", trader)
                        .query(Challenge.class).optional().orElse(null);
        boolean canChallenge = active != null && active.deadline() != null && active.finalizedAt() == null
                && now().isBefore(active.deadline()) && own == null
                && db.sql("select eligible from trader where id = :trader").param("trader", trader)
                .query(Boolean.class).optional().orElse(false);
        return new TraderView(terms, published, own, progress(market), canChallenge);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public StaffBoard staffBoard() {
        OffsetDateTime now = now();
        var markets = db.sql("""
                select m.id, m.question, m.closes_at from market m join resolution_terms t on t.market_id = m.id
                where m.closed order by m.closes_at desc, m.id
                """).query(Market.class).list();
        return new StaffBoard(markets.stream().map(m -> staffView(m, now)).toList());
    }

    private StaffView staffView(Market market, OffsetDateTime now) {
        String id = market.id();
        var proposals = db.sql(PROPOSALS + " order by p.version desc").param("market", id).query(Proposal.class).list();
        var challenges = db.sql(CHALLENGES + " order by c.version desc, c.id").param("market", id).query(Challenge.class).list();
        var latest = proposals.isEmpty() ? null : proposals.getFirst();
        var current = challenges.stream().filter(c -> latest != null && c.version() == latest.version()).toList();
        Progress settlement = progress(id);
        String status = status(latest, current, settlement);
        boolean canPropose = latest == null || latest.publishedAt() == null || status.equals("REVISION_REQUIRED");
        boolean canFinalize = status.equals("CHALLENGE_WINDOW") && latest != null && !now.isBefore(latest.deadline());
        return new StaffView(market, terms(id), proposals, challenges, settlement, status, canPropose, canFinalize);
    }

    private static String status(Proposal latest, List<Challenge> challenges, Progress progress) {
        if (progress != null) return progress.status();
        if (latest == null) return "AWAITING_PROPOSAL";
        if (latest.publishedAt() == null) return "AWAITING_PUBLICATION";
        if (challenges.stream().anyMatch(c -> c.upheld() == null)) return "CHALLENGED";
        if (challenges.stream().anyMatch(c -> Boolean.TRUE.equals(c.upheld()))) return "REVISION_REQUIRED";
        return "CHALLENGE_WINDOW";
    }

    private Progress progress(String market) {
        return db.sql("""
                select b.status, b.collateral, b.failure, b.finished_at,
                    count(i.id) as total_positions, count(r.item_id) as redeemed_positions
                from settlement_batch b left join settlement_item i on i.market_id = b.market_id
                left join settlement_redemption r on r.item_id = i.id where b.market_id = :market
                group by b.market_id
                """).param("market", market).query(Progress.class).optional().orElse(null);
    }

    private void lockClosed(String market) {
        Boolean closed = db.sql("select closed from market where id = :market and publication_state = 'OPEN' for update")
                .param("market", market).query(Boolean.class).optional().orElse(null);
        if (closed == null) throw error(HttpStatus.NOT_FOUND, "Market not found");
        require(closed, "The cutoff job must close the market first");
        terms(market);
    }

    private void requireTraderMarket(String market, String trader) {
        if (!db.sql("""
                select exists(select 1 from market where id = :market and publication_state = 'OPEN' and pilot_only = :pilot)
                """).param("market", market).param("pilot", pilot.isMember(trader)).query(Boolean.class).single()) {
            throw error(HttpStatus.NOT_FOUND, "Market not found");
        }
    }

    private Terms terms(String market) {
        Terms terms = termsOrNull(market);
        require(terms != null, "This market does not have published resolution terms");
        return terms;
    }

    private Terms termsOrNull(String market) {
        return db.sql("""
                select r.evidence_source as primary_source, t.fallback_source, t.evidence_deadline,
                    t.winning_payout, t.void_payout, t.challenge_hours
                from resolution_terms t join market_rule r on r.market_id = t.market_id where t.market_id = :market
                """).param("market", market).query(Terms.class).optional().orElse(null);
    }

    private Proposal latest(String market) {
        return db.sql(PROPOSALS + " order by p.version desc limit 1").param("market", market)
                .query(Proposal.class).optional().orElse(null);
    }

    private Proposal active(String market, int version) {
        Proposal proposal = latest(market);
        require(proposal != null && proposal.version() == version, "This proposal is no longer current");
        return proposal;
    }

    private List<Challenge> challenges(String market, int version) {
        return db.sql(CHALLENGES + " and c.version = :version order by c.id")
                .param("market", market).param("version", version).query(Challenge.class).list();
    }

    private void reviewAuthority(String market, Proposal proposal, String actor) {
        staff(market, actor, "RESOLUTION_REVIEWER");
        staff(market, proposal.resolver(), "RESOLVER");
        if (actor.equals(proposal.resolver())) {
            throw error(HttpStatus.FORBIDDEN, "A separate reviewer is required");
        }
    }

    private void staff(String market, String actor, String role) {
        boolean allowed = db.sql("""
                select exists(select 1 from web_account w where w.username = :actor and w.role = :role
                  and not exists (select 1 from position p where p.market_id = :market
                    and (p.trader_id = w.username or p.trader_id = w.trader_id) and (p.available > 0 or p.reserved > 0)))
                """).param("market", market).param("actor", actor).param("role", role).query(Boolean.class).single();
        if (!allowed) throw error(HttpStatus.FORBIDDEN, "This staff account cannot decide the market");
    }

    private void review(String market, int version, String actor, String step, OffsetDateTime now) {
        db.sql("""
                insert into resolution_review(market_id, version, step, reviewer, reviewed_at)
                values (:market, :version, :step, :reviewer, :now)
                """).param("market", market).param("version", version).param("step", step)
                .param("reviewer", actor).param("now", now).update();
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static String text(String value, int limit, String label) {
        if (value == null || value.isBlank() || value.strip().length() > limit || value.indexOf(0) >= 0) {
            throw error(HttpStatus.BAD_REQUEST, label + " must contain 1–" + limit + " characters");
        }
        return value.strip();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw error(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }

    enum Outcome { YES, NO, VOID }
    enum Source { PRIMARY, FALLBACK, NONE }
    record ProposalInput(Outcome outcome, Source sourceKind, String evidence, String rationale) {}
    record DecisionInput(Boolean upheld, String rationale) {}
    record Terms(String primarySource, String fallbackSource, OffsetDateTime evidenceDeadline,
                 int winningPayout, int voidPayout, int challengeHours) {}
    record Proposal(int version, String resolver, String outcome, String sourceKind, String evidence, String rationale,
                    OffsetDateTime proposedAt, OffsetDateTime publishedAt, OffsetDateTime finalizedAt, String reviewer,
                    String finalReviewer, int challengeHours) {
        public OffsetDateTime getDeadline() { return deadline(); }
        OffsetDateTime deadline() { return publishedAt == null ? null : publishedAt.plusHours(challengeHours); }
    }
    record Challenge(long id, int version, String reason, OffsetDateTime submittedAt, String traderId,
                     Boolean upheld, String decision, String reviewer, OffsetDateTime decidedAt) {}
    record Progress(String status, long collateral, String failure, OffsetDateTime finishedAt,
                    long totalPositions, long redeemedPositions) {}
    record Market(String id, String question, OffsetDateTime closesAt) {}
    record TraderView(Terms terms, List<Proposal> proposals, Challenge ownChallenge, Progress settlement, boolean canChallenge) {}
    record StaffView(Market market, Terms terms, List<Proposal> proposals, List<Challenge> challenges,
                     Progress settlement, String status, boolean canPropose, boolean canFinalize) {}
    record StaffBoard(List<StaffView> markets) {}
}
