import { useState } from 'react';
import type { Market } from './api';
import { useRead } from './read';

import { correlation, periods, type Sample, type Side } from './watchAnalytics';

const stamp = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', year: 'numeric',
  hour: '2-digit', minute: '2-digit', second: '2-digit', timeZone: 'Africa/Lagos' });
const wat = (at: number) => stamp.format(at) + ' WAT';

type Stats = ReturnType<typeof periods>['current'];
type Track = Stats & { market: Market; label: string; previous?: Stats };

function Performance({ track }: { track: Track }) {
  const columns = track.previous ? [track, track.previous] : [track];
  const metrics: [string, (s: Stats) => string | number | undefined][] = [
    ['Quotes', s => s.count + ' of ' + s.rows.length],
    ['Low', s => s.low], ['Median', s => s.median], ['High', s => s.high],
    ['Net change', s => s.net != null && s.net > 0 ? '+' + s.net : s.net],
    ['Largest move', s => s.largest], ['Observed shares', s => s.traded?.toLocaleString('en')],
  ];
  return <div>
    <table aria-label={'Performance for ' + track.market.question}>
      <thead><tr><th scope="col">{track.label} · Metric</th><th scope="col">{track.previous ? 'Current' : 'Retained'}</th>
        {track.previous && <th scope="col">Previous</th>}</tr></thead>
      <tbody>{metrics.map(([title, read]) => <tr key={title}><th scope="row">{title}</th>
        {columns.map((stats, i) => <td key={i}>{read(stats) ?? '—'}</td>)}</tr>)}</tbody>
    </table>
    {columns.map((stats, i) => <p className="muted" key={i}>
      {track.previous ? (i ? 'Previous' : 'Current') : 'Retained'} · {stats.first && stats.last
        ? wat(Date.parse(stats.first.at)) + (stats.first === stats.last ? '' : ' to ' + wat(Date.parse(stats.last.at)))
        : 'No samples'}
    </p>)}
  </div>;
}

function Correlation({ a, b, side }: { a: Track; b: Track; side: Side }) {
  const { pairs, value } = correlation(a.lines, b.lines);
  const rounded = value === null ? null : Number(value.toFixed(2));
  return <section className="ask-correlation" aria-label="Market correlation">
    <h4>{side.toUpperCase()} ask correlation</h4>
    {rounded === null
      ? <p>{pairs < 5 ? 'At least five paired changes are needed.' : 'Both markets need variation in their changes.'}</p>
      : <>
        <p><b>{rounded.toFixed(2)}</b> · {rounded > 0 ? 'Positive' : rounded < 0 ? 'Negative' : 'Near zero'} linear relationship</p>
        <div className="correlation-scale" aria-hidden="true"><i style={{ left: (rounded + 1) * 50 + '%' }} /></div>
        <div className="trend-ends"><span>−1 Opposite</span><span>0</span><span>+1 Together</span></div>
      </>}
    <p className="muted">{pairs} paired changes · Pearson correlation uses shared sample times in this period, skipping gaps.
      Historical co-movement cannot predict the outcome.</p>
  </section>;
}

function Plot({ tracks }: { tracks: Track[] }) {
  const [selected, select] = useState<number>();
  const times = [...new Set(tracks.flatMap(t => t.rows.map(s => Date.parse(s.at))))].sort((a,b) => a - b);
  const start = times[0], end = times.at(-1);
  if (start == null || end == null) return <p>No saved observations in this range.</p>;
  const cursor = selected != null && times.includes(selected) ? selected : end;
  const x = (at: number) => start === end ? 300 : 8 + 584 * (at - start) / (end - start);
  const y = (price: number) => 208 - 2 * price;
  function inspect(svg: SVGSVGElement, clientX: number) {
    const box = svg.getBoundingClientRect();
    const px = (clientX - box.left) / box.width * 600;
    select(times.reduce((best, at) => Math.abs(x(at) - px) < Math.abs(x(best) - px) ? at : best));
  }
  return <>
    <div className="watch-plot">
      <div aria-hidden="true"><span>100</span><span>50</span><span>0</span></div>
      <svg viewBox="0 0 600 216" preserveAspectRatio="none" aria-hidden="true"
        onPointerDown={e => inspect(e.currentTarget, e.clientX)}
        onPointerMove={e => { if (e.pointerType === 'mouse' || e.buttons) inspect(e.currentTarget, e.clientX); }}>
        {[0, 25, 50, 75, 100].map(value => <line key={value} x1="0" x2="600" y1={y(value)} y2={y(value)} stroke="var(--line)" />)}
        {tracks.map(t => <g key={t.label} data-track={t.label}>
          {t.lines.map((line, i) => <g key={i}>
            <polyline points={line.map(p => x(p.at) + ',' + y(p.price)).join(' ')}
              stroke="currentColor" strokeWidth="3" fill="none" strokeDasharray={t.label === 'B' ? '8 6' : undefined} />
            {line.map((p, j) => <circle key={j} cx={x(p.at)} cy={y(p.price)} r={p.at === cursor ? 6 : 3} fill="currentColor" />)}
          </g>)}
        </g>)}
        <line x1={x(cursor)} x2={x(cursor)} y1="0" y2="216" stroke="var(--ink)" strokeDasharray="3 4" />
      </svg>
    </div>
    {times.length > 1 && <>
      <div className="trend-ends"><span>{wat(start)}</span><span>{wat(end)}</span></div>
      <label>Inspect observation
        <input type="range" min={0} max={times.length - 1} value={times.indexOf(cursor)}
          aria-valuetext={wat(cursor)} onChange={e => select(times[Number(e.target.value)])} />
      </label>
    </>}
    <div className="watch-reading" aria-live="polite">
      <b>{wat(cursor)}</b>
      {tracks.map(t => {
        const row = t.rows.find(s => Date.parse(s.at) === cursor);
        return <p key={t.label}><b data-track={t.label}>{t.label}</b> · {row
          ? 'YES ' + (row.yes ?? 'no ask') + ' · NO ' + (row.no ?? 'no ask') + ' · ' + row.volume + ' total shares'
          : 'No sample at this time'}</p>;
      })}
    </div>
    {selected != null && <button onClick={() => select(undefined)}>Follow latest</button>}
  </>;
}

function historyPath(id?: string) {
  return id ? '/notifications/history?market=' + encodeURIComponent(id) : undefined;
}

export function WatchHistory({ markets }: { markets: Market[] }) {
  const [primary, choose] = useState('');
  const [other, compare] = useState('');
  const [side, setSide] = useState<Side>('yes');
  const [hours, setHours] = useState(0);
  const a = markets.find(m => m.id === primary) ?? markets[0];
  const b = markets.find(m => m.id === other && m.id !== a?.id);
  const left = useRead<Sample[]>(historyPath(a?.id), 0);
  const right = useRead<Sample[]>(historyPath(b?.id), 0);
  if (!a) return null;
  const now = Date.now();
  function track(label: string, market: Market, samples: Sample[] = []): Track {
    const { current, previous } = periods(samples, side, hours, now);
    return { label, market, ...current, previous };
  }
  const tracks = [track('A', a, left.value)];
  if (b) tracks.push(track('B', b, right.value));
  const options = (rows: Market[]) => rows.map(m => <option key={m.id} value={m.id}>{m.question}</option>);
  return <div className="watch-history">
    <h3>Saved price history</h3>
    <div className="alert-options">
      <label>Market A<select value={a.id} onChange={e => {
        choose(e.target.value);
        if (e.target.value === other) compare('');
      }}>{options(markets)}</select></label>
      <label>Compare with<select value={b?.id ?? ''} onChange={e => compare(e.target.value)}>
        <option value="">Single market</option>{options(markets.filter(m => m.id !== a.id))}
      </select></label>
      <label>Chart outcome<select value={side} onChange={e => setSide(e.target.value === 'yes' ? 'yes' : 'no')}>
        <option value="yes">YES ask</option><option value="no">NO ask</option>
      </select></label>
      <label>Chart period<select value={hours} onChange={e => setHours(Number(e.target.value))}>
        <option value="0">All retained</option><option value="1">Last hour</option>
        <option value="24">Last 24 hours</option><option value="168">Last 7 days</option>
      </select></label>
    </div>
    <p className="muted">Sampled asks in virtual credits. Up to 120 observations per saved market.
      Removing a bookmark clears its history.</p>
    {left.error || right.error ? <p role="alert">History unavailable. Retrying…</p>
      : !left.value || (b && !right.value) ? <p>Loading saved observations…</p> : <>
        <div className="watch-comparison">{tracks.map(t => <article key={t.label}>
          <strong data-track={t.label}>{t.label} · {t.label === 'A' ? 'Solid' : 'Dashed'}</strong> {t.market.question}
          {t.last ? <>
            <p>Latest {side.toUpperCase()} ask · {t.last[side] ?? 'No ask'}<br />{wat(Date.parse(t.last.at))}</p>
            <p>{t.traded == null ? 'No continuous sample pair' : t.traded.toLocaleString('en') + ' observed shares traded'}</p>
          </> : <p>No observations in range</p>}
        </article>)}</div>
        {tracks[0] && tracks[1] && <Correlation a={tracks[0]} b={tracks[1]} side={side} />}
        <details className="alert-controls watch-performance">
          <summary>Market analytics · {side.toUpperCase()} ask</summary>
          <p>{hours ? 'Current and preceding ' + hours + '-hour windows.' : 'Choose a chart period to compare with the preceding window.'}
            {' '}Prices and moves are in virtual credits. The median weights each quote equally.</p>
          <div className="performance-grid">{tracks.map(t => <Performance key={t.label} track={t} />)}</div>
          <p className="muted">A dash means insufficient data. Net change needs uninterrupted asks. Largest move uses
            absolute changes between consecutive quotes. Share counts exclude sampling gaps. Retention may cover only part of a period.</p>
        </details>
        <Plot key={[a.id, b?.id, hours, side].join(':')} tracks={tracks} />
      </>}
  </div>;
}
