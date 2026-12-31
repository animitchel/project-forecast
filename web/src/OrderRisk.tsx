import type { Position } from './api';
import { diversity, limitWarnings, projectFill, type Analysis, type DraftOrder } from './exposure';
import type { Risk } from './RiskPreferences';
import { weight } from './riskReview';

const fmt = (n: bigint) => n.toLocaleString('en');

function summary(data: Analysis, { market }: DraftOrder) {
  const row = data.rows.find(m => m.marketId === market.id);
  const amount = row?.directional ?? 0n;
  const category = data.categories.get(market.category) ?? 0n;
  const side = row && amount ? (row.yes > row.no ? ' YES' : ' NO') : '';
  const share = (n: bigint) => data.total ? ' (' + weight(String(n), String(data.total)) + ')' : '';
  return [
    ['Directional shares', fmt(data.total)],
    ['This market', fmt(amount) + side + share(amount)],
    [market.category, fmt(category) + share(category)],
    ['Paired shares (pairs)', fmt(data.pairs)],
    ['Effective markets', diversity(data.rows.map(m => m.directional))?.effective ?? '—'],
    ['Effective categories', diversity([...data.categories.values()])?.effective ?? '—'],
  ] as const;
}

function LimitImpact({ risk, projected }: { risk: Risk; projected: Analysis }) {
  if (!risk.limits || !risk.analysis) return <p>{risk.error
    ? 'Personal limits unavailable. Warnings could not be checked.' : 'Checking personal limits…'}</p>;
  const { marketPercent, categoryPercent, totalShares, rules } = risk.limits;
  if (!marketPercent && !categoryPercent && !totalShares && !rules?.some(r => r.percentLimit)) {
    return <p>Personal exposure limits are off.</p>;
  }
  const before = limitWarnings(risk.analysis, risk.limits);
  const after = limitWarnings(projected, risk.limits);
  if (!before.size && !after.size) return <p>No personal limit reached in this projection.</p>;
  return <div className="order-limits">
    <strong>Personal limits · advisory</strong>
    <ul>
      {[...after].map(([id, text]) => <li key={id}>
        <b>{before.has(id) ? 'Still active' : 'New warning'}</b> · {text}
      </li>)}
      {[...before].filter(([id]) => !after.has(id)).map(([id, text]) =>
        <li key={id}><b>Would clear</b> · Currently {text}</li>)}
    </ul>
  </div>;
}

export function OrderRisk({ risk, positions, order, shares, immediate }: {
  risk: Risk; positions: Position[]; order: DraftOrder; shares: number; immediate?: number;
}) {
  if (!risk.analysis) return <p>Portfolio risk preview unavailable.</p>;
  const current = summary(risk.analysis, order);
  const cases = [{ label: 'Full fill', quantity: shares }];
  if (immediate && immediate < shares) cases.push({ label: 'Estimated immediate fill', quantity: immediate });
  return <section className="order-risk" aria-label="Pre-trade risk preview">
    <h3>Portfolio impact</h3>
    <p>Now → if filled. No fill leaves exposure unchanged. Assumes no other orders fill.</p>
    {cases.map(({ label, quantity }) => {
      const projected = projectFill(positions, order, quantity);
      if (!projected) return <p key={label}>Projection unavailable.</p>;
      return <div key={label}>
        <h4>{label} · {quantity.toLocaleString('en')} {quantity === 1 ? 'share' : 'shares'}</h4>
        <dl>{summary(projected, order).map(([name, value], i) =>
          <div key={name}><dt>{name}</dt><dd>{current[i]![1]} → <b>{value}</b></dd></div>)}</dl>
        <LimitImpact risk={risk} projected={projected} />
      </div>;
    })}
    <p>Percentages use directional shares. Higher effective counts mean more evenly spread exposure.
      A dash means no directional shares. Fills are uncertain.</p>
  </section>;
}
