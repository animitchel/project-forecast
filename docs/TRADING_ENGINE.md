# Trading engine

Status: proposed binary complete-set model. All numbers below are illustrative virtual-credit economics, not an approved commercial contract.

The [Stage 1 prototype](LOCAL_PROTOTYPE.md) implements 100-credit complete sets, independent outcome books, atomic reservations, matching, cancellation, and a cutoff maintenance command. Local fees are zero. Settlement and the advanced lifecycle states below remain planned.

## Contract and collateral
Each market has YES and NO shares. A complete pair pays exactly 100 minor units at normal final settlement: winner receives 100, loser 0. One share is indivisible in the MVP. Prices are integer minor units from 1 to 99. Label virtual units as credits, not cash. For a future NGN instrument this would represent a ₦1 face value only if the approved product specification adopts it.

Mint one YES and one NO only against 100 units of collateral. Merge one YES and one NO to release 100 before final settlement if permitted by market state. These explicit fully collateralized operations let users acquire inventory without introducing synthetic cross-book matching in the first version. The operator does not create unbacked shares. Separate YES and NO order books initially; complement matching and automatic minting from paired bids are deferred.

Example: Alice locks 100 credits to mint one pair, sells YES to Bob for 60, and retains NO. Bob receives 100 if YES wins; Alice receives 100 if NO wins. The 100 collateral is distinct from Bob's transfer to Alice. Fees never reduce payout backing.

## Orders and matching
GTC limit orders only. Same-outcome bids cross asks at equal or better limit, with price priority then durable acceptance sequence. Execute at resting order price. Partial fills retain priority; cancel/replace loses it. A cancel and a fill follow serialized command order. Reject self-trades under a documented beneficial-owner policy, reject invalid quantities and fail closed on unavailable eligibility checks.

Buy orders reserve price × quantity plus worst-case approved fee; sells reserve owned shares. Reserve atomically with order acceptance. On fills release price improvement and unused fee reserves, transfer consideration/shares, post fees and update remaining quantity in one transaction. Cancel releases only the unused reserve. No overdrafts, naked shorting, margin or floating-point arithmetic. Specify overflow bounds.

## Fees and lifecycle
Fee basis/rates and integer rounding are open decisions. Before implementation, define deterministic fee rounding and cumulative behavior for partial fills so splitting fills cannot overcharge. Store the applicable fee-schedule version on acceptance.

States: DRAFT → REVIEWED → OPEN → CLOSED → PROPOSED → FINAL → SETTLED; DISPUTED branches from PROPOSED and returns to a new proposal or final decision. HALTED prevents matching without erasing orders; controlled resume is allowed only before close. VOID is a final resolution outcome, then SETTLED. Closing atomically rejects new orders and cancels outstanding orders, releasing reserves; use server time and explicit UTC cutoffs. Initial sports markets close before play.

## Required proofs
Test price/time priority, partial fill/cancel races, duplicate requests, simultaneous cross-market spending, insufficient funds, overflow, fee bounds, self-trade handling, restart/fencing and replay. Assert per-currency journal balance, no negative available balances, reserved assets cover orders, and collateral equals outstanding complete-set obligations. Property-based state sequences should preserve these invariants across mint, trade, merge and settlement.
