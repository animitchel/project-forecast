package com.projectforecast.web;

import java.security.Principal;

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
@RequestMapping("/api/staff/markets")
class StaffMarketApi {
    private final StaffMarkets markets;

    StaffMarketApi(StaffMarkets markets) {
        this.markets = markets;
    }

    @GetMapping
    StaffMarkets.Board board() {
        return markets.board();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Created draft(Principal user, @RequestBody StaffMarkets.Draft request) {
        return new Created(markets.draft(user.getName(), request));
    }

    @PostMapping("/{id}/review")
    Stage review(Principal user, @PathVariable String id) {
        return new Stage(markets.move(id, StaffMarkets.Step.REVIEWED, user.getName()));
    }

    @PostMapping("/{id}/open")
    Stage open(Principal user, @PathVariable String id) {
        return new Stage(markets.move(id, StaffMarkets.Step.OPEN, user.getName()));
    }

    record Created(String id) {}
    record Stage(String state) {}
}
