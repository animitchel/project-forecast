package com.projectforecast.web;

import java.security.Principal;
import java.util.List;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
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
    private final LiveUpdates live;
    private final ExchangeReadModel reads;
    private final LiquidityDashboard liquidity;
    private final TradingEngine trading;
    private final PilotSessionWrites sessionWrites;

    ExchangeApi(ExchangeReadModel reads, TradingEngine trading, PilotSessionWrites sessionWrites, LiquidityDashboard liquidity, LiveUpdates live) {
        this.live = live;
        this.liquidity = liquidity;
        this.reads = reads;
        this.trading = trading;
        this.sessionWrites = sessionWrites;
    }

    @GetMapping("/staff/market-liquidity")
    MarketLiquidity.Snapshot liquidity() {
        return liquidity.snapshot();
    }

    @GetMapping("/live/prints")
    List<ExchangeReadModel.Execution> prints(Principal user) {
        return reads.executions(user.getName());
    }

    @GetMapping("/markets")
    List<ExchangeReadModel.Market> markets(Principal user) {
        return reads.markets(user.getName());
    }

    @GetMapping("/markets/{id}")
    ExchangeReadModel.MarketDetail market(@PathVariable String id, Principal user) {
        return reads.market(id, user.getName());
    }

    @GetMapping("/markets/{id}/trends")
    ExchangeReadModel.Trends trends(@PathVariable String id, Principal user) {
        return reads.trends(id, user.getName());
    }

    @GetMapping("/portfolio")
    ExchangeReadModel.Portfolio portfolio(Principal user) {
        return reads.portfolio(user.getName());
    }

    @GetMapping("/portfolio/activity")
    ExchangeReadModel.ActivityPage activity(Principal user, @RequestParam(required = false) Long before,
                                             @RequestParam(required = false) Long maker) {
        return reads.activity(user.getName(), before, maker);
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
                 @RequestBody PairRequest body, Authentication user) {
        return execute(user, TradeCommand.pairs(id, user.getName(), body.operation(), key, body.quantity()));
    }

    @PostMapping("/markets/{id}/orders")
    Result order(@PathVariable String id, @RequestHeader("Idempotency-Key") String key,
                 @RequestBody OrderRequest body, Authentication user) {
        return execute(user, TradeCommand.order(id, user.getName(), key, body.outcome(),
                body.side(), body.price(), body.quantity()));
    }

    @PostMapping("/markets/{id}/orders/{sequence}/cancel")
    Result cancel(@PathVariable String id, @PathVariable long sequence, @RequestHeader("Idempotency-Key") String key,
                  Authentication user) {
        return execute(user, TradeCommand.cancel(id, user.getName(), key, sequence));
    }

    private Result execute(Authentication user, TradeCommand command) {
        long result = sessionWrites.execute(user, () -> trading.execute(command));
        if (command.operation() == TradeCommand.Operation.ORDER || command.operation() == TradeCommand.Operation.CANCEL) {
            live.changed(user.getPrincipal() instanceof LocalSecurity.PilotUser);
        }
        return new Result(result);
    }

    @ExceptionHandler(TradeCommand.RejectedCommand.class)
    ProblemDetail rejected(TradeCommand.RejectedCommand error) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, error.getMessage());
    }

    record PairRequest(TradeCommand.Operation operation, long quantity) {}
    record OrderRequest(TradeCommand.Outcome outcome, TradeCommand.Side side, int price, long quantity) {}
    record Result(long result) {}
}
