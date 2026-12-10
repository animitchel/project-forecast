package com.projectforecast.web;

import java.security.Principal;
import java.util.List;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.projectforecast.TradeCommand;
import com.projectforecast.TradingEngine;

@RestController
@Profile("local-web")
@RequestMapping("/api")
class ExchangeApi {
    private final ExchangeReadModel reads;
    private final TradingEngine trading;

    ExchangeApi(ExchangeReadModel reads, TradingEngine trading) {
        this.reads = reads;
        this.trading = trading;
    }

    @GetMapping("/markets")
    List<ExchangeReadModel.Market> markets(Principal user) {
        return reads.markets(user.getName());
    }

    @GetMapping("/markets/{id}")
    ExchangeReadModel.MarketDetail market(@PathVariable String id, Principal user) {
        return reads.market(id, user.getName());
    }

    @GetMapping("/portfolio")
    ExchangeReadModel.Portfolio portfolio(Principal user) {
        return reads.portfolio(user.getName());
    }

    @GetMapping("/portfolio/history")
    ExchangeReadModel.Journal history(Principal user, @RequestParam(required = false) Long before) {
        return reads.journal(user.getName(), before == null ? Long.MAX_VALUE : before);
    }

    @GetMapping("/portfolio/settlements")
    ExchangeReadModel.SettlementHistory settlements(Principal user, @RequestParam(required = false) Long before) {
        return reads.settlements(user.getName(), before == null ? Long.MAX_VALUE : before);
    }

    @PostMapping("/markets/{id}/pairs")
    Result pairs(@PathVariable String id, @RequestHeader("Idempotency-Key") String key,
                 @RequestBody PairRequest body, Principal user) {
        return new Result(trading.execute(TradeCommand.pairs(id, user.getName(), body.operation(), key, body.quantity())));
    }

    @PostMapping("/markets/{id}/orders")
    Result order(@PathVariable String id, @RequestHeader("Idempotency-Key") String key,
                 @RequestBody OrderRequest body, Principal user) {
        return new Result(trading.execute(TradeCommand.order(id, user.getName(), key, body.outcome(),
                body.side(), body.price(), body.quantity())));
    }

    @PostMapping("/markets/{id}/orders/{sequence}/cancel")
    Result cancel(@PathVariable String id, @PathVariable long sequence, @RequestHeader("Idempotency-Key") String key,
                  Principal user) {
        return new Result(trading.execute(TradeCommand.cancel(id, user.getName(), key, sequence)));
    }

    @ExceptionHandler(TradeCommand.RejectedCommand.class)
    ProblemDetail rejected(TradeCommand.RejectedCommand error) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, error.getMessage());
    }

    record PairRequest(TradeCommand.Operation operation, long quantity) {}
    record OrderRequest(TradeCommand.Outcome outcome, TradeCommand.Side side, int price, long quantity) {}
    record Result(long result) {}
}
