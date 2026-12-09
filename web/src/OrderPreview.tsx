import type { Outcome, PayoutTerms, Side } from './api';

const number = new Intl.NumberFormat('en');
const signed = new Intl.NumberFormat('en', { signDisplay: 'exceptZero' });

export function orderAmount(price: string, quantity: string) {
  const limit = Number(price);
  const shares = Number(quantity);
  if (!Number.isInteger(limit) || limit < 1 || limit > 99
      || !Number.isInteger(shares) || shares < 1 || shares > 1_000_000) return undefined;
  return { limit, shares, total: limit * shares };
}

export function OrderPreview({ side, outcome, amount, available, terms }: {
  side: Side; outcome: Outcome; amount: ReturnType<typeof orderAmount>; available: number | undefined;
  terms: PayoutTerms | null;
}) {
  const buy = side === 'BUY';
  const required = amount && (buy ? amount.total : amount.shares);
  const insufficient = required !== undefined && available !== undefined && required > available;
  const scenarios = amount && terms && [
    { label: `${outcome} wins`, payout: amount.shares * terms.winningPayout },
    { label: `${outcome} loses`, payout: 0 },
    { label: 'VOID', payout: amount.shares * terms.voidPayout },
  ];

  return <div className="order-preview" aria-label="Order preview">
    <div className="ticket-summary">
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
    {available === undefined ? <p className="muted">Waiting for a current portfolio balance.</p>
      : insufficient && <p className="error">{buy ? 'Insufficient available credits.' : `Insufficient available ${outcome} shares.`}</p>}
    {!amount && <p className="muted">Enter a whole price from 1 to 99 and quantity from 1 to 1,000,000.</p>}
    {buy && amount && scenarios && <section aria-label="Potential settlement">
      <h3>Potential settlement</h3>
      <div className="table-scroll"><table>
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
  </div>;
}
