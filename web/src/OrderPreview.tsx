import type { Outcome, PayoutTerms, Side } from './api';

const number = new Intl.NumberFormat('en');
const signed = new Intl.NumberFormat('en', { signDisplay: 'exceptZero' });

const wholeWithin = (value: string, max: number) => Number.isInteger(Number(value)) && Number(value) >= 1 && Number(value) <= max;
export const validPrice = (price: string) => wholeWithin(price, 99);
export const validQuantity = (quantity: string) => wholeWithin(quantity, 1_000_000);

export function orderAmount(price: string, quantity: string) {
  const limit = Number(price);
  const shares = Number(quantity);
  if (!validPrice(price) || !validQuantity(quantity)) return undefined;
  return { limit, shares, total: limit * shares };
}

export function OrderPreview({ side, outcome, amount, available, terms, unavailableReason, awaitingPrice }: {
  awaitingPrice: boolean;
  side: Side; outcome: Outcome; amount: ReturnType<typeof orderAmount>; available: number | undefined;
  terms: PayoutTerms | null; unavailableReason?: string;
}) {
  const buy = side === 'BUY';
  const required = amount && (buy ? amount.total : amount.shares);
  const insufficient = required !== undefined && available !== undefined && required > available;
  const scenarios = amount && terms && [
    { label: `${outcome} wins`, payout: amount.shares * terms.winningPayout },
    { label: `${outcome} loses`, payout: 0 },
    { label: 'VOID', payout: amount.shares * terms.voidPayout },
  ];

  const validation = unavailableReason ?? (available === undefined ? 'Waiting for a current portfolio balance.'
    : awaitingPrice ? 'Choose a quote or enter your limit.'
    : !amount ? 'Check the price and quantity.'
      : insufficient ? (buy ? 'Insufficient available credits.' : `Insufficient available ${outcome} shares.`) : '');

  return <section className="order-preview" aria-label="Order preview">
    <p className="muted" id="order-input-help">Enter a whole price from 1 to 99 and quantity from 1 to 1,000,000.</p>
    <div className="ticket-summary" aria-live="polite" aria-atomic="true">
      <span>{buy ? 'Spendable credits' : `Available ${outcome} shares`} <strong data-testid="order-available">
        {available === undefined ? 'Unavailable' : number.format(available)}
      </strong></span>
      {amount && <>
        <span>{buy ? 'Maximum debit' : 'Shares reserved'} <strong>
          {buy ? `${number.format(amount.total)} credits` : number.format(amount.shares)}
        </strong></span>
        {!buy && <span>Minimum proceeds if fully filled <strong>{number.format(amount.total)} credits</strong></span>}
      </>}
      <span>Fee <strong>0 credits</strong></span>
    </div>
    <p id="order-validation" className={insufficient || (!amount && !awaitingPrice) ? 'error' : 'muted'} aria-live="polite" aria-atomic="true">{validation}</p>
    {buy && amount && scenarios && <section aria-label="Potential settlement">
      <h3>Potential settlement</h3>
      <div className="table-scroll" tabIndex={0} role="region" aria-label="Payout scenario table"><table aria-label="Payout scenarios">
        <thead><tr><th scope="col">Result</th><th scope="col">Payout</th><th scope="col">Net change</th></tr></thead>
        <tbody>{scenarios.map(result => <tr key={result.label}>
          <th scope="row">{result.label}</th><td>{number.format(result.payout)}</td>
          <td>{signed.format(result.payout - amount.total)}</td>
        </tr>)}</tbody>
      </table></div>
      <p className="muted">Credits, assuming all shares fill at your limit and you hold them through settlement.
        Partial fills reduce the quantity; better execution prices change the cost.</p>
    </section>}
    {buy && amount && !terms && <p className="muted">Payout preview unavailable: this market has no published settlement terms.</p>}
    {!buy && amount && <p className="muted">Proceeds may be lower if only part of the order fills, or higher per share if the price improves.
      Sold shares belong to the buyer. Net gain depends on your acquisition cost.</p>}
  </section>;
}
