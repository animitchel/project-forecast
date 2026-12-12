package com.projectforecast.web;

import java.security.Principal;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("local-web")
class ResolutionApi {
    private final Resolutions resolutions;
    private final PilotSessionWrites sessionWrites;

    ResolutionApi(Resolutions resolutions, PilotSessionWrites sessionWrites) {
        this.resolutions = resolutions;
        this.sessionWrites = sessionWrites;
    }

    @GetMapping("/api/staff/resolutions")
    Resolutions.StaffBoard queue() {
        return resolutions.staffBoard();
    }

    @GetMapping("/api/markets/{id}/resolution")
    Resolutions.TraderView market(@PathVariable String id, Principal user) {
        return resolutions.traderView(id, user.getName());
    }

    @PostMapping("/api/staff/resolutions/{id}/proposals")
    @ResponseStatus(HttpStatus.CREATED)
    Version propose(@PathVariable String id, Principal user, @RequestBody Resolutions.ProposalInput input) {
        return new Version(resolutions.propose(id, user.getName(), input));
    }

    @PostMapping("/api/staff/resolutions/{id}/{version}/publish")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void publish(@PathVariable String id, @PathVariable int version, Principal user) {
        resolutions.publish(id, version, user.getName());
    }

    @PostMapping("/api/markets/{id}/resolution/{version}/challenges")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void challenge(@PathVariable String id, @PathVariable int version, Authentication user, @RequestBody Challenge input) {
        sessionWrites.execute(user, () -> {
            resolutions.challenge(id, version, user.getName(), input.reason());
            return null;
        });
    }

    @PostMapping("/api/staff/resolutions/{id}/{version}/challenges/{challenge}/decision")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void decide(@PathVariable String id, @PathVariable int version, @PathVariable long challenge, Principal user,
                @RequestBody Resolutions.DecisionInput input) {
        resolutions.decide(id, version, challenge, user.getName(), input);
    }

    @PostMapping("/api/staff/resolutions/{id}/{version}/finalize")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void approve(@PathVariable String id, @PathVariable int version, Principal user) {
        resolutions.finalizeOutcome(id, version, user.getName());
    }

    record Challenge(String reason) {}
    record Version(int version) {}
}
