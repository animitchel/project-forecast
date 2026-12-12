package com.projectforecast.web;

import java.security.Principal;

import org.springframework.context.annotation.Profile;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("local-web")
@RequestMapping("/api")
class PilotApi {
    private final PilotRehearsal pilot;
    private final PilotReconciliation reconciliation;
    private final PilotMetrics metrics;
    private final PilotIncidents incidents;
    private final CredentialLimits limits;
    private final PilotSessionWrites sessionWrites;

    PilotApi(PilotRehearsal pilot, PilotReconciliation reconciliation, PilotMetrics metrics,
             PilotIncidents incidents, CredentialLimits limits, PilotSessionWrites sessionWrites) {
        this.pilot = pilot;
        this.reconciliation = reconciliation;
        this.metrics = metrics;
        this.incidents = incidents;
        this.limits = limits;
        this.sessionWrites = sessionWrites;
    }

    @GetMapping("/pilot")
    PilotRehearsal.Description describe() { return pilot.describe(); }

    @PostMapping("/pilot/enroll")
    PilotRehearsal.Enrollment enroll(@RequestBody PilotRehearsal.EnrollInput input) {
        pilot.configured();
        return limits.enroll(input.code(), () -> pilot.enroll(input));
    }

    @PostMapping("/pilot/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset(@RequestBody PilotRehearsal.ResetInput input) {
        pilot.configured();
        limits.reset(input.code(), () -> { pilot.reset(input); return null; });
    }

    @GetMapping("/pilot/support")
    PilotRehearsal.SupportPage ownCases(Principal user, @RequestParam(required = false) Long before) {
        return pilot.ownCases(user.getName(), before);
    }

    @PostMapping("/pilot/support")
    @ResponseStatus(HttpStatus.CREATED)
    CaseNumber openCase(Authentication user, @RequestBody PilotRehearsal.CaseInput input) {
        return new CaseNumber(sessionWrites.executeWithExclusiveMemberLock(user, () -> pilot.openCase(user.getName(), input)));
    }

    @GetMapping("/staff/pilot")
    PilotRehearsal.Board board() { return pilot.board(); }

    @GetMapping("/staff/pilot/support")
    PilotRehearsal.SupportPage operatorCases(@RequestParam(defaultValue = "false") boolean closed,
                                             @RequestParam(required = false) Long before) {
        return pilot.operatorCases(closed, before);
    }

    @GetMapping("/staff/pilot/reconciliation")
    PilotReconciliation.Snapshot reconciliation() { return reconciliation.snapshot(); }

    @GetMapping("/staff/pilot/metrics")
    PilotMetrics.Snapshot metrics() { return metrics.snapshot(); }

    @PostMapping("/staff/pilot/start")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void start(Principal operator) { pilot.start(operator.getName()); }

    @PostMapping("/staff/pilot/pause")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void pause(Principal operator, @RequestBody Reason request) { incidents.pause(operator.getName(), request.reason()); }

    @GetMapping("/staff/pilot/incidents")
    PilotIncidents.Board incidents() { return incidents.board(); }

    @PostMapping("/staff/pilot/incidents/{id}/resume-requests")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void requestResume(Principal operator, @PathVariable long id, @RequestBody Reason request) {
        incidents.request(operator.getName(), id, request.reason());
    }

    @PostMapping("/staff/pilot/resume-requests/{id}/decision")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void decideResume(Principal reviewer, @PathVariable long id, @RequestBody Decision request) {
        incidents.decide(reviewer.getName(), id, request.approved(), request.reason());
    }

    @ExceptionHandler(ConcurrencyFailureException.class)
    ProblemDetail concurrentChange() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Concurrent rehearsal change. Refresh before retrying.");
    }

    @PostMapping("/staff/pilot/invites")
    @ResponseStatus(HttpStatus.CREATED)
    PilotRehearsal.Token invite(Principal operator) { return pilot.invite(operator.getName()); }

    @PostMapping("/staff/pilot/support/{id}/reply")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reply(Principal operator, @PathVariable long id, @RequestBody Reply request) {
        pilot.reply(operator.getName(), id, request.message());
    }

    @PostMapping("/staff/pilot/support/{id}/recovery")
    @ResponseStatus(HttpStatus.CREATED)
    PilotRehearsal.Token recovery(Principal operator, @PathVariable long id, @RequestBody Verification request) {
        return pilot.recovery(operator.getName(), id, request.verifiedSyntheticCase());
    }

    record Reply(String message) {}
    record Reason(String reason) {}
    record Decision(Boolean approved, String reason) {}
    record Verification(boolean verifiedSyntheticCase) {}
    record CaseNumber(String id) {}
}
