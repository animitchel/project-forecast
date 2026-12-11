package com.projectforecast.web;

import java.security.Principal;
import java.util.List;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("local-web")
@RequestMapping("/api")
class PilotApi {
    private final PilotRehearsal pilot;
    private final PilotReconciliation reconciliation;
    private final PilotMetrics metrics;

    PilotApi(PilotRehearsal pilot, PilotReconciliation reconciliation, PilotMetrics metrics) {
        this.pilot = pilot;
        this.reconciliation = reconciliation;
        this.metrics = metrics;
    }

    @GetMapping("/pilot")
    PilotRehearsal.Description describe() { return pilot.describe(); }

    @PostMapping("/pilot/enroll")
    PilotRehearsal.Enrollment enroll(@RequestBody PilotRehearsal.EnrollInput input) { return pilot.enroll(input); }

    @PostMapping("/pilot/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset(@RequestBody PilotRehearsal.ResetInput input) { pilot.reset(input); }

    @GetMapping("/pilot/support")
    List<PilotRehearsal.SupportCase> ownCases(Principal user) { return pilot.ownCases(user.getName()); }

    @PostMapping("/pilot/support")
    @ResponseStatus(HttpStatus.CREATED)
    CaseNumber openCase(Principal user, @RequestBody PilotRehearsal.CaseInput input) {
        return new CaseNumber(pilot.openCase(user.getName(), input));
    }

    @GetMapping("/staff/pilot")
    PilotRehearsal.Board board() { return pilot.board(); }

    @GetMapping("/staff/pilot/reconciliation")
    PilotReconciliation.Snapshot reconciliation() { return reconciliation.snapshot(); }

    @GetMapping("/staff/pilot/metrics")
    PilotMetrics.Snapshot metrics() { return metrics.snapshot(); }

    @PostMapping("/staff/pilot/start")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void start(Principal operator) { pilot.start(operator.getName()); }

    @PostMapping("/staff/pilot/pause")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void pause(Principal operator) { pilot.pause(operator.getName(), true); }

    @PostMapping("/staff/pilot/resume")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resume(Principal operator) { pilot.pause(operator.getName(), false); }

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
    record Verification(boolean verifiedSyntheticCase) {}
    record CaseNumber(String id) {}
}
