import { CollectionAlerts } from './CollectionTracking';
import { alertSummary, BreachHistory } from './BreachHistory';
import { OrderRisk } from './OrderRisk';
import { useRiskLimits, type Risk } from './RiskPreferences';
import { PortfolioRisk } from './PortfolioRisk';
import { useWatchTrends } from './WatchDashboard';
import { WatchRules } from './WatchRules';
import type { NewsFeed } from './PracticeNews';
import { AlertCentre, useAlerts, useLive } from './Live';
import { DepthEstimate, estimateDepth, QuoteStrip } from './Liquidity';
import { Account, Guide, Updates, usePreferences } from './Participant';
import { createRoot } from 'react-dom/client';
import { lazy, Suspense, useEffect, useLayoutEffect, useRef, useState } from 'react';
import type { FormEvent, ReactNode } from 'react';
import { api, ApiError, errorMessage, post } from './api';
import type { ActivityPage, Journal, Market, MarketDetail, Outcome, Portfolio, Session, SettlementHistory, Side, Submit } from './api';
import { Icon } from './Icon';
import { ActivityFeed } from './ActivityFeed';
import { useMovements } from './MarketMotion';
import { MarketTrends, RelatedMarkets } from './MarketTrends';
import { artwork, Discovery, MarketPrices } from './Discovery';
import { date, usePageTitle, useRead } from './read';
import { TraderResolution } from './ResolutionViews';
import { PilotEntry, PilotSupport } from './PilotViews';
import { OrderPreview, orderAmount, validPrice, validQuantity } from './OrderPreview';
import { ThemeSwitch } from './Theme';
import './styles.css';
import './edition.css';
import './ticket.css';
import './portfolio.css';
import './entry.css';
import './forecast.css';

const Nigeria = lazy(() => import('./Nigeria'));

const number = new Intl.NumberFormat('en');
const signed = new Intl.NumberFormat('en', { signDisplay: 'exceptZero' });
const postingNames: Record<string, string> = {
  FIXTURE_GRANT: 'Starting credits', MINT: 'Pair backing locked', MERGE: 'Pair backing released',
  BUY_RESERVE: 'Order reserve', BUY_RELEASE: 'Reserve released', FILL: 'Fill consideration',
  PRICE_IMPROVEMENT: 'Price improvement',
  SETTLEMENT: 'Settlement credit',
  PILOT_GRANT: 'Rehearsal starting credits',
};

function App() {
  const [session, setSession] = useState<Session | null>();
  const [error, setError] = useState('');
  const previousSession = useRef<Session | null | undefined>(undefined);
  useEffect(() => {
    api<Session>('/session/me').then(setSession).catch(e => {
      if (!(e instanceof ApiError && e.status === 401)) setError(errorMessage(e));
      setSession(null);
    });
  }, []);
  useEffect(() => {
    if (previousSession.current !== undefined && previousSession.current !== session) {
      document.getElementById('main-content')?.focus();
    }
    previousSession.current = session;
  }, [session]);
  if (session === undefined) return <main className="shell"><p role="status">Connecting to the exchange…</p></main>;
  if (!session) return <SignIn error={error} onSignIn={user => { setError(''); setSession(user); }} />;
  if (session.authorities.some(role => role === 'ROLE_TRADER' || role === 'ROLE_PILOT_TRADER')) {
    return <Exchange key={session.username} session={session} signOut={() => setSession(null)} />;
  }
  return <Staff key={session.username} session={session} signOut={() => setSession(null)} />;
}

function PasswordField({ busy, describedBy }: { busy: boolean; describedBy: string }) {
  const [visible, setVisible] = useState(false);
  useEffect(() => { if (busy) setVisible(false); }, [busy]);
  return <div className="password-field">
    <label htmlFor="login-password">Password</label>
    <div>
      <input id="login-password" name="password" type={visible ? 'text' : 'password'}
        autoComplete="current-password" required maxLength={64} aria-describedby={describedBy} />
      <button type="button" disabled={busy} aria-controls="login-password" onClick={() => setVisible(!visible)}>
        {visible ? 'Hide' : 'Show'}<span className="password-target"> password</span>
      </button>
    </div>
  </div>;
}

function SignIn({ error, onSignIn }: { error: string; onSignIn(user: Session): void }) {
  const [feedback, setFeedback] = useState(error);
  const [busy, setBusy] = useState(false);
  const [entry, setEntry] = useState<'enroll' | 'reset'>();
  usePageTitle(entry === 'enroll' ? 'Rehearsal invitation' : entry === 'reset' ? 'Account recovery' : 'Sign in');
  const previousEntry = useRef(entry);
  useEffect(() => {
    if (previousEntry.current !== entry) document.getElementById('entry-heading')?.focus();
    previousEntry.current = entry;
  }, [entry]);
  const pilot = useRead<{ configured: boolean }>('/pilot', 0);
  async function login(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    setBusy(true);
    setFeedback('');
    try {
      await post('/session/login', new URLSearchParams({
        username: String(data.get('username')), password: String(data.get('password')),
        code: String(data.get('code')),
      }));
      onSignIn(await api<Session>('/session/me'));
    } catch (e) {
      setFeedback(e instanceof ApiError && e.status === 401
        ? 'Sign-in failed. Check your credentials or wait a minute and try again.' : errorMessage(e));
    }
    finally { setBusy(false); }
  }

  return <main className="login-shell" id="main-content" tabIndex={-1}>
    <div className="login-intro">
      <div className="login-brand"><Brand /><ThemeSwitch /></div>
      <h1>What’s your call?</h1>
      <p>Follow the stories you care about. Make a prediction with virtual credits and see how it plays out.</p>
      <span className="mode">Local simulation · Fictional markets</span>
    </div>
    {entry ? <PilotEntry mode={entry} close={() => setEntry(undefined)} /> : <form className="card login-form" aria-labelledby="entry-heading" onSubmit={login}>
      <h2 id="entry-heading" tabIndex={-1}>Sign in</h2>
      <p className="muted" id="signin-help">Use your local credentials{pilot.value?.configured ? ' or rehearsal account' : ''}.</p>
      <label>Username<input name="username" autoComplete="username" required maxLength={80} aria-describedby={feedback ? 'signin-help signin-feedback' : 'signin-help'} /></label>
      <PasswordField busy={busy} describedBy={feedback ? 'signin-help signin-feedback' : 'signin-help'} />
      <label>Authenticator code (staff only)<input name="code" inputMode="numeric" autoComplete="one-time-code"
        pattern="[0-9]{6}" maxLength={6} /></label>
      {feedback && <p className="error" role="alert" id="signin-feedback">{feedback}</p>}
      <button className="primary" disabled={busy}>{busy ? 'Signing in…' : 'Sign in'}</button>
      {pilot.value?.configured && <div className="entry-options">
        <button type="button" disabled={busy} onClick={() => setEntry('enroll')}>Use rehearsal invitation</button>
        <button type="button" disabled={busy} onClick={() => setEntry('reset')}>Use recovery code</button>
      </div>}
    </form>}
  </main>;
}

function Brand() {
  return <div className="brand"><svg width="30" height="30" viewBox="0 0 36 36" fill="currentColor" aria-hidden="true">
    <path d="M2 32V19L12 9v23zm12 0V14L24 4v28zm12 0V10l8-8v19z" />
  </svg>Project Forecast</div>;
}

function TopBar({ session, logout, children }: { session: Session; logout(): void; children?: ReactNode }) {
  return <><a className="skip-link" href="#main-content" onClick={event => {
    event.preventDefault();
    document.getElementById('main-content')?.focus();
  }}>Skip to main content</a><header className="topbar"><div className="topbar-inner">
    <Brand />
    {children}
    <div className="session"><ThemeSwitch /><span>{session.username}</span><button onClick={logout}>Sign out</button></div>
  </div></header></>;
}

const StaffRoutes = lazy(() => import('./StaffRoutes').catch(() => ({
  default: function WorkspaceUnavailable() {
    usePageTitle('Staff workspace unavailable');
    return <div className="notice error" role="alert">
      <p>Could not load the staff workspace. Check your connection and reload.</p>
      <button onClick={() => location.reload()}>Reload workspace</button>
    </div>;
  },
})));

function StaffLoading() {
  usePageTitle('Loading staff workspace');
  return <p role="status">Loading staff workspace…</p>;
}

function Staff({ session, signOut }: { session: Session; signOut(): void }) {
  const [error, setError] = useState('');
  async function logout() {
    try { await post('/session/logout'); signOut(); }
    catch (e) { setError(errorMessage(e)); }
  }
  return <>
    <TopBar session={session} logout={() => void logout()} />
    <main className="shell staff-shell" id="main-content" tabIndex={-1}>
      {error && <p className="error" role="alert">{error}</p>}
      <Suspense fallback={<StaffLoading />}>
        <StaffRoutes session={session} />
      </Suspense>
    </main>
  </>;
}

type Action = { path: string; body: unknown; key: string; message: (result: number) => string };

function Exchange({ session, signOut }: { session: Session; signOut(): void }) {
  const pilotAccount = session.authorities.includes('ROLE_PILOT_TRADER');
  const [route, setRoute] = useState(location.hash);
  useEffect(() => {
    const changed = () => setRoute(location.hash);
    window.addEventListener('hashchange', changed);
    return () => window.removeEventListener('hashchange', changed);
  }, []);
  const preferences = usePreferences();
  const nigeria = !pilotAccount && (route === '#nigeria' || route === '#nigeria/news');
  const [newsRevision, refreshNews] = useState(0);
  const news = useRead<NewsFeed>(pilotAccount ? undefined : '/discovery/news', newsRevision);
  const feed = news.error ? undefined : news.value;
  const unreadNews = feed?.updates.filter(update => update.unread).length ?? 0;
  const view = route === '#account' ? 'account' : route === '#updates' || route === '#scores' ? 'updates'
    : route === '#portfolio' ? 'portfolio' : pilotAccount && route === '#support' ? 'support' : 'markets';
  const setView = (next: string) => { location.hash = next; };
  const [topics, setTopics] = useState<string[]>([]);
  const [filter, setFilter] = useState(new URLSearchParams());
  const [revision, setRevision] = useState(0);
  const [feedback, setFeedback] = useState<{ text: string; bad: boolean }>();
  const [accepted, setAccepted] = useState<{ marketId: string; sequence: number }>();
  const [pending, setPending] = useState<Action>();
  const [busy, setBusy] = useState(false);
  const writing = useRef(false);
  const heading = useRef<HTMLHeadingElement>(null);
  const previousView = useRef(route);
  const feedbackRef = useRef<HTMLDivElement>(null);
  const focusFeedback = useRef(false);
  useEffect(() => {
    if (previousView.current === route) return;
    // An unresolved request must keep its original retry action across screens.
    setFeedback(message => message?.bad ? message : undefined);
    setAccepted(undefined);
    const previous = previousView.current;
    const returning = previous.startsWith('#market/') && view === 'markets' && !route.startsWith('#market/');
    const target = returning ? document.getElementById('story-' + previous.slice(8)) : null;
    (target ?? heading.current)?.focus();
    previousView.current = route;
  }, [route, view]);
  useEffect(() => {
    if (feedback) {
      if (focusFeedback.current || document.activeElement === document.body) feedbackRef.current?.focus();
      focusFeedback.current = false;
    }
  }, [feedback]);
  const markets = useRead<Market[]>('/markets', revision);
  const trends = useWatchTrends(markets.error ? undefined : markets.value, pilotAccount ? undefined : preferences.value?.watched);
  const { moves, history } = useMovements(markets.error ? undefined : markets.value);
  const portfolio = useRead<Portfolio>('/portfolio', revision);
  const currentPortfolio = portfolio.error ? undefined : portfolio.value;
  const risk = useRiskLimits(!pilotAccount, currentPortfolio, markets.error ? undefined : markets.value);
  const snapshot = portfolio.transient ? portfolio.value : currentPortfolio;
  const requested = route.startsWith('#market/') ? route.slice(8) : '';
  const title = nigeria ? 'Nigeria' : view === 'markets' ? requested ? 'Market' : 'Explore' : view === 'portfolio' ? 'Portfolio' : view === 'account' ? 'Account' : view === 'updates' ? 'Updates' : 'Support';
  usePageTitle(title);
  const connection = useLive();
  const alerts = useAlerts(markets.error ? undefined : markets.value, !!markets.error && !!markets.transient, preferences.value?.watched,
    !!preferences.value?.settings.tradeUpdates, pilotAccount ? undefined : preferences.value?.rules, pilotAccount && view === 'updates' && route !== '#scores',
    !pilotAccount && !!preferences.value?.rules);
  const newest = !markets.error ? alerts.unread[0] : undefined;
  const status = connection !== 'Offline' && !nigeria && markets.error ? 'Retrying' : connection;
  const watched = preferences.value?.watched ?? [];
  const savedOnly = filter.get('saved') === 'yes';
  function browse(saved: boolean) {
    setFilter(new URLSearchParams(saved ? 'saved=yes' : ''));
    if (view === 'markets' && !requested && !nigeria) {
      heading.current?.focus();
      window.scrollTo(0, 0);
      // Filtering this catalogue must not queue a second focus change via hashchange.
      return;
    }
    setView('markets');
  }
  const current = markets.value?.find(m => m.id === requested)?.id;
  const detail = useRead<MarketDetail>(view === 'markets' && current ? `/markets/${current}` : undefined, revision);

  async function execute(action: Action) {
    if (writing.current) return;
    writing.current = true;
    setBusy(true);
    setAccepted(undefined);
    setFeedback(undefined);
    try {
      const { result } = await post<{ result: number }>(action.path, action.body, action.key);
      if (action.path.endsWith('/orders')) setAccepted({ marketId: action.path.split('/')[2]!, sequence: result });
      setPending(undefined);
      focusFeedback.current = action.path.endsWith('/cancel') || action.path.endsWith('/orders');
      setFeedback({ text: action.message(result), bad: false });
      setRevision(value => value + 1);
    } catch (e) {
      const uncertain = !(e instanceof ApiError) || e.status >= 500;
      setPending(uncertain ? action : undefined);
      focusFeedback.current = true;
      setFeedback({ text: uncertain ? 'The result is unknown. Retry the same request to check its outcome.' : errorMessage(e), bad: true });
      setRevision(value => value + 1);
    } finally {
      writing.current = false;
      setBusy(false);
    }
  }

  const submit: Submit = async (path, body, message) => {
    if (!pending) await execute({ path, body, message, key: crypto.randomUUID() });
  };
  async function logout() {
    try { await post('/session/logout'); signOut(); }
    catch (e) { setFeedback({ text: errorMessage(e), bad: true }); }
  }

  return <>
    <TopBar session={session} logout={() => void logout()}>
        <nav aria-label="Main navigation">
          <button aria-current={view === 'markets' && (nigeria || !savedOnly) ? 'page' : undefined}
            onClick={() => browse(false)}><Icon name="Markets" />Markets</button>
          <button aria-current={view === 'markets' && !nigeria && savedOnly ? 'page' : undefined}
            onClick={() => browse(true)}><Icon name="Watchlist" />Watchlist</button>
          {(['Portfolio', 'Updates', 'Account', 'Support'] as const).map(name => {
            const target = name.toLowerCase();
            if (target === 'support' && !pilotAccount) return null;
            return <button key={name} data-unread={name === 'Updates' && !!newest}
              aria-describedby={name === 'Updates' && newest ? 'unread-alert' : undefined}
              aria-current={view === target ? 'page' : undefined}
              onClick={() => setView(target)}><Icon name={name} />{name}</button>;
          })}
        </nav>
    </TopBar>
    <main className="shell" id="main-content" tabIndex={-1}>
      <div className={view === 'portfolio' ? 'page-heading wallet' : requested ? 'page-heading compact-title' : 'page-heading'}>
        <div><span className="mode">{nigeria ? 'Local simulation · Practice only' : (pilotAccount ? 'Pilot rehearsal' : 'Local simulation') + ' · Virtual credits'}</span>
          <div className="live-title"><h1 ref={heading} tabIndex={-1}>{title}</h1>
            <span className="live-state" data-on={status === 'Live'}>{status}</span></div></div>
        {!nigeria && preferences.value?.settings.showBalances && currentPortfolio && <BalanceSummary portfolio={currentPortfolio} overview={view === 'portfolio'} />}
      </div>
      <span className="visually-hidden" id="unread-alert" aria-live="polite">
        {newest && 'New watchlist activity in Updates'}
      </span>
      {newest && view === 'markets' && !requested && !nigeria && <div className="live-notice">
        <a href="#updates"><Icon name="Pulse" /><span><span className="notice-question">{newest.market.question}</span><strong>{newest.message}</strong></span></a>
        <button onClick={() => { alerts.mark(newest, true); heading.current?.focus({ preventScroll: true }); }} aria-label="Dismiss notification">×</button>
      </div>}
      {unreadNews > 0 && !nigeria && !requested && <p className="notice" aria-live="polite">
        <a href="#nigeria/news">Unread news alerts ({unreadNews})</a>
      </p>}
      {!nigeria && view !== 'portfolio' && !!risk.pending.length && <p className="notice" aria-live="polite">
        <a href="#portfolio">Portfolio risk alerts · {alertSummary(risk.pending)} · Review exposure</a>
      </p>}
      {portfolio.error && <p className="notice error" role="alert">
        {view === 'portfolio' && snapshot ? 'Showing the last loaded portfolio. Balances and orders may have changed.'
          : 'Current portfolio unavailable.'} {portfolio.error} Retrying automatically.
      </p>}
      {feedback && <div ref={feedbackRef} tabIndex={-1} className={feedback.bad ? 'notice error' : 'notice'} role={feedback.bad ? 'alert' : 'status'}>
        {accepted && view !== 'portfolio' ? <OrderStatus {...accepted} portfolio={currentPortfolio} /> : feedback.text} {pending && <button disabled={busy} onClick={() => void execute(pending)}>Retry same request</button>}
      </div>}
      {preferences.error && <p role="alert" className="error">{preferences.error}
        <button onClick={preferences.reload}>Reload preferences</button></p>}
      {view === 'account' ? (preferences.value ? <Account preferences={preferences} username={session.username} />
        : !preferences.error && <p>Loading preferences…</p>) : view === 'updates' ? <div className="stack inbox-layout">
          {!pilotAccount && currentPortfolio && route !== '#scores' && <div className="card"><BreachHistory risk={risk} /><CollectionAlerts /></div>}
          {route !== '#scores' && <AlertCentre alerts={alerts} pilot={pilotAccount} news={unreadNews} />}
          <ActivityFeed markets={markets.error ? undefined : markets.value} watched={watched}
            history={history} scores={route === '#scores'} />
          <Updates />
        </div>
        : nigeria ? <Suspense fallback={<p>Loading Nigeria…</p>}><Nigeria topics={topics} setTopics={setTopics} feed={feed} failed={!!news.error}
          initialNews={route === '#nigeria/news'} refreshNews={() => refreshNews(n => n + 1)} /></Suspense>
        : view === 'support' ? <PilotSupport /> : view === 'markets' ?
        <div className="stack">
          {markets.error && (requested || markets.value) && <p role="alert" className="error">
            {markets.value ? 'Market information may be stale.' : 'Markets unavailable.'} {markets.error}
          </p>}
          {!requested ? <Discovery trends={trends} rules={pilotAccount ? undefined : preferences.value?.rules} nigeria={!pilotAccount} topics={topics} setTopics={setTopics} moves={moves} watch={preferences.value ? preferences.watch : undefined}
            saving={preferences.busy} watched={watched} markets={markets.value} error={markets.error} filter={filter} change={(key, value) => {
            const updated = new URLSearchParams(filter);
            if (key !== 'featured') updated.delete('featured');
            updated.set(key, value);
            setFilter(updated);
          }} reset={() => setFilter(new URLSearchParams())} open={id => setView('market/' + id)} /> : <div>
            <div className="market-tools">
              <button onClick={() => setView('markets')}>← All markets</button>
              {current && preferences.value && <button disabled={preferences.busy}
                aria-pressed={watched.includes(current)} onClick={() => void preferences.watch(current, !watched.includes(current))}>
                <Icon name="Watchlist" />{watched.includes(current) ? 'Remove from watchlist' : 'Add to watchlist'}</button>}
            </div>
            {!pilotAccount && current && watched.includes(current) &&
              <WatchRules key={current} id={current} preferences={preferences}
                market={markets.error ? undefined : markets.value?.find(m => m.id === current)} />}
            {markets.value && !current && <p role="alert">Market unavailable for this account.</p>}
            {current && !detail.value && !detail.error && <p>Loading market…</p>}
            {detail.error && <p role="alert" className="error">Quotes may be stale. {detail.error}</p>}
            {detail.value && <MarketPanel trends={!pilotAccount && !detail.error && !markets.error} key={detail.value.market.id} detail={detail.value} submit={submit}
              portfolio={currentPortfolio} risk={pilotAccount ? undefined : risk}
              disabled={busy || Boolean(pending) || Boolean(detail.error || markets.error)} />}
            {!pilotAccount && !markets.error && !detail.error && markets.value && detail.value &&
              <RelatedMarkets current={detail.value.market} markets={markets.value} watched={watched} />}
          </div>}
          {!requested && preferences.value?.settings.showGuide && <Guide />}
        </div>
        : <section className="portfolio-view" aria-label="Positions and orders">
          {!portfolio.error && !snapshot && <p role="status">Loading portfolio…</p>}
          {snapshot && <PortfolioView risk={risk} fresh={!!currentPortfolio} local={!pilotAccount} portfolio={snapshot} submit={submit}
            disabled={busy || Boolean(pending)} revision={revision} />}
        </section>
      }
    </main>
  </>;
}

function OrderStatus({ marketId, sequence, portfolio }: { marketId: string; sequence: number; portfolio?: Portfolio }) {
  const matches = (order: { marketId: string; sequence: number }) => order.marketId === marketId && order.sequence === sequence;
  const active = portfolio?.orders.find(matches);
  const closed = portfolio?.closedOrders.find(matches);
  const label = active ? active.remaining === active.quantity ? 'Resting' : 'Partially filled'
    : closed?.status === 'FILLED' ? 'Filled' : 'Cancelled';
  const order = active ?? closed;
  return <>Order #{sequence} accepted. {order
    ? <>{order.question} · {label} · {active ? active.quantity - active.remaining : closed!.filled} of {order.quantity} filled.
      {active && ' ' + active.remaining + ' waiting for a match.'}</>
    : 'Check your order history for execution details.'} <a href="#portfolio">View orders</a></>;
}

function BalanceSummary({ portfolio, overview }: { portfolio: Portfolio; overview: boolean }) {
  const total = BigInt(portfolio.available) + BigInt(portfolio.reserved);
  return <div className="balance-wrap"><dl className="balance" aria-label="Credit balances">
    <div><dt>{overview ? 'Available' : 'Available credits'}</dt><dd key={portfolio.available} data-testid="available">{number.format(portfolio.available)}</dd></div>
    <div><dt>{overview ? 'Reserved' : 'Reserved credits'}</dt><dd key={portfolio.reserved} data-testid="reserved">{number.format(portfolio.reserved)}</dd></div>
    {overview && <div><dt>Total credits</dt><dd>{number.format(total)}</dd></div>}
  </dl>
    {overview && total > 0n && <div className="allocation" aria-hidden="true">
      <span style={{ width: Number(BigInt(portfolio.available) * 10000n / total) / 100 + '%' }} />
    </div>}
  </div>;
}

function MarketPanel({ detail, submit, disabled, portfolio, trends, risk }: {
  risk?: Risk;
  trends: boolean;
  detail: MarketDetail; submit: Submit; disabled: boolean; portfolio: Portfolio | undefined;
}) {
  const { market, levels, rule, lastTrade } = detail;
  const [side, setSide] = useState<Side>('BUY');
  const [outcome, setOutcome] = useState<Outcome>('YES');
  const [price, setPrice] = useState('');
  const [quantity, setQuantity] = useState('1');
  const [review, setReview] = useState<{ hadMatch: boolean }>();
  const limitInput = useRef<HTMLInputElement>(null);
  const sideInput = useRef<HTMLSelectElement>(null);
  const sheet = useRef<HTMLDialogElement>(null);
  const reviewSummary = useRef<HTMLDivElement>(null);
  const [compact, setCompact] = useState(() => matchMedia('(max-width: 56rem)').matches);
  useLayoutEffect(() => {
    const media = matchMedia('(max-width: 56rem)');
    function changeLayout() {
      sheet.current?.close();
      setReview(undefined);
      setCompact(media.matches);
    }
    media.addEventListener('change', changeLayout);
    return () => media.removeEventListener('change', changeLayout);
  }, []);
  function openTicket(quote = false) {
    const dialog = sheet.current;
    if (dialog && !dialog.open) {
      dialog.showModal();
      dialog.scrollTop = 0;
    }
    (quote ? limitInput : sideInput).current?.focus();
  }
  function dismissTicket() {
    setReview(undefined);
    sheet.current?.close();
  }
  const closed = market.status === 'CLOSED';
  const ready = !closed && !disabled && !detail.tradingPaused && Boolean(portfolio);
  const amount = orderAmount(price, quantity);
  const estimate = ready && amount && portfolio
    ? estimateDepth({ levels, orders: portfolio.orders, marketId: market.id, outcome, side, amount }) : undefined;
  const lostMatch = review?.hadMatch && estimate?.filled === 0;
  const available = portfolio && (side === 'BUY' ? portfolio.available
    : portfolio.positions.find(position => position.marketId === market.id && position.outcome === outcome)?.available ?? 0);
  const canSubmit = ready && amount !== undefined && available !== undefined
    && available >= (side === 'BUY' ? amount.total : amount.shares);
  const unavailableReason = closed ? 'This market is closed. New orders and pair actions are unavailable.'
    : detail.tradingPaused ? 'Pilot trading is paused. New orders and pair actions are unavailable.'
      : !portfolio ? 'Waiting for current balances before trading. Your draft will be kept on this market.'
      : disabled ? 'Trading actions are temporarily unavailable. Check the current request or connection before retrying.' : undefined;

  useLayoutEffect(() => {
    if (!ready) setReview(undefined);
    else if (review) reviewSummary.current?.focus();
  }, [review, ready]);

  useLayoutEffect(() => {
    if (compact && review) reviewSummary.current?.scrollIntoView({ block: 'start' });
  }, [compact, review, lostMatch]);

  function reviewOrder(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (canSubmit && !review) setReview({ hadMatch: (estimate?.filled ?? 0) > 0 });
  }

  function place() {
    if (!review || !canSubmit || !amount) return;
    dismissTicket();
    void submit(`/markets/${market.id}/orders`, {
      outcome, side, price: amount.limit, quantity: amount.shares,
    }, sequence => 'Order #' + sequence + ' accepted.');
  }

  function selectQuote(level: { side: Side; outcome: Outcome; price: number }) {
    setReview(undefined);
    setSide(level.side === 'SELL' ? 'BUY' : 'SELL');
    setOutcome(level.outcome);
    setPrice(String(level.price));
    openTicket(true);
  }

  function pairs(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const operation = String(data.get('operation'));
    void submit(`/markets/${market.id}/pairs`, { operation, quantity: Number(data.get('pairs')) },
      result => `${number.format(result)} pair${result === 1 ? '' : 's'} ${operation === 'MINT' ? 'minted' : 'merged'}.`);
  }

  const ticket = (
    <form className="card ticket" aria-label="Limit order" onChange={() => setReview(undefined)} onSubmit={reviewOrder}>
      <div className="ticket-heading">
        <h2 id="ticket-title">Limit order</h2>
        {compact && <button type="button" onClick={dismissTicket}>Close ticket</button>}
      </div>
      {compact && <p className="ticket-question">{market.question}</p>}
      <div className="form-grid">
        <label>Side<select id="order-side" ref={sideInput} value={side} onChange={e => { setSide(e.target.value as Side); setPrice(''); }} aria-describedby="order-validation"><option value="BUY">Buy</option><option value="SELL">Sell</option></select></label>
        <label>Outcome<select name="outcome" value={outcome} onChange={e => { setOutcome(e.target.value as Outcome); setPrice(''); }} aria-describedby="order-validation">
          <option value="YES">YES</option><option value="NO">NO</option></select></label>
        <label>Price (credits)<input ref={limitInput} placeholder="1–99" type="number" min="1" max="99" step="1" required value={price} onChange={e => setPrice(e.target.value)}
          aria-invalid={price !== '' && !validPrice(price)} aria-describedby="order-input-help order-validation" /></label>
        <label>Quantity<input type="number" min="1" max="1000000" step="1" required value={quantity} onChange={e => setQuantity(e.target.value)}
          aria-invalid={!validQuantity(quantity)} aria-describedby="order-input-help order-validation" /></label>
      </div>
      <QuoteStrip levels={levels} side={side} disabled={!ready} select={selectQuote} />
      {estimate && <DepthEstimate estimate={estimate} side={side} />}
      <OrderPreview awaitingPrice={price === '' && validQuantity(quantity)} side={side} outcome={outcome}
        amount={amount} available={available} terms={detail.settlementTerms} unavailableReason={unavailableReason} />
      {review ? <div className="order-review">
        {amount && <div ref={reviewSummary} id="review-summary" className="notice" tabIndex={-1} role="group" aria-label="Review your order" aria-live="polite">
          <strong>{side} {amount.shares} {outcome} at a limit of {amount.limit} credits each</strong>
          <p>{market.question}</p>
          {lostMatch && <p className="error"><strong>No immediate matches remain at your limit.</strong>
            {' '}If you place this order now, the entire order may wait for a match.</p>}
          <p>{side === 'BUY' ? 'Reserve up to ' + amount.total + ' credits.' : 'Reserve ' + amount.shares + ' shares.'}
            {' '}The order may fill partially or wait for a match. Check the preview before confirming.</p>
          {risk && canSubmit && portfolio && <OrderRisk risk={risk} positions={portfolio.positions}
            order={{ market, side, outcome }} shares={amount.shares} immediate={estimate?.filled} />}
        </div>}
        <div className="order-confirm">
          <button className="primary" type="button" disabled={!canSubmit} onClick={place}
            aria-describedby="order-validation review-summary">Place limit order</button>
        </div>
      </div> : <button className="primary" type="submit" disabled={!canSubmit} aria-describedby="order-validation">Review order</button>}
    </form>
  );

  return <div className="stack">
    <section className="card market-heading">
      {artwork(market) && <img className="market-art" src={'/images/' + artwork(market) + '.webp'} alt="" />}
      <div className="market-meta"><span>{market.category}</span><span className={closed ? 'tag' : 'tag open'}>{closed ? 'Closed' : 'Open'}</span></div>
      <h2>{market.question}</h2>
      <div className="market-times">
        <span>Cutoff {date(market.closesAt)}</span>
        <span>{lastTrade ? `Last trade ${date(lastTrade)}` : 'No trades yet.'}</span>
      </div>
      {detail.tradingPaused && !closed && <p className="notice">Pilot trading paused. You can still cancel unfilled orders.</p>}

      <div className="market-actions">
        {!closed && <button className="primary" disabled={!ready}
          aria-haspopup={compact ? 'dialog' : undefined} onClick={() => openTicket()}>Go to order ticket</button>}
        <details className="rules">
          <summary>Market rules · Version {rule.version}</summary>
          <p>{rule.ruleText}</p>
          <p className="muted">Evidence source: {rule.evidenceSource}</p>
        </details>
      </div>
    </section>
    {!closed && <div className="trade-grid">
      {compact ? <dialog className="order-sheet" ref={sheet} aria-labelledby="ticket-title"
        onCancel={event => { event.preventDefault(); dismissTicket(); }}>
        {ticket}
      </dialog> : ticket}
      <div className="stack market-data">
        <section className="card book">
          <h2>Order book</h2>
          <p className="muted">Select a price to fill in the ticket. Review before submitting.</p>
          {levels.length === 0 ? <p className="muted">No resting orders.</p> :
            <Table headings={['Outcome', 'Side', 'Price', 'Shares']} rows={levels.map(level =>
              [level.outcome, level.side, <button disabled={!ready} className={level.side === 'BUY' ? 'bid' : 'ask'}
                aria-label={'Use ' + level.outcome + ' ' + level.side + ' quote at ' + level.price}
                onClick={() => selectQuote(level)}>{level.price}</button>, number.format(level.quantity)])} />}
        </section>
        <MarketPrices detail={detail} />
      </div>
    </div>}
    <TraderResolution marketId={market.id} closed={closed} />
    {closed && <MarketPrices detail={detail} />}
    {trends && <MarketTrends detail={detail} />}
    {!closed && <>
      <details className="card">
        <summary>How to make your first prediction</summary>
        <p>Use free practice credits only. You cannot buy, transfer or redeem them. Choose YES if you expect the event to happen, or NO otherwise.</p>
        <p>Choose a selling offer or enter your own maximum buy price. A match needs a seller of the same outcome.
          Unfilled orders reserve credits until cancelled or closed. You can cancel the remainder in Portfolio.</p>
        {detail.settlementTerms && <p>For example, buying one YES at 40 costs 40 if filled at that price. If held to settlement,
          YES pays {detail.settlementTerms.winningPayout}, NO pays zero and VOID pays {detail.settlementTerms.voidPayout} credits.</p>}
      </details>
      <form className="card" aria-label="Complete pairs" onSubmit={pairs}>
        <h2>Complete pairs</h2>
        <p className="muted">Minting one YES and one NO locks 100 credits. Merging releases 100 credits per available pair.</p>
        <div className="inline-form">
          <label>Pair action<select name="operation"><option value="MINT">Mint</option><option value="MERGE">Merge</option></select></label>
          <label>Pairs<input name="pairs" type="number" min="1" max="1000000" step="1" defaultValue="1" required /></label>
          <button disabled={!ready} aria-describedby="pair-availability">Submit pair action</button>
        </div>
        <p className="muted" id="pair-availability" aria-live="polite">{unavailableReason}</p>
      </form>
    </>}
  </div>;
}

function marketLink(item: { marketId: string; question: string }) {
  return <a href={'#market/' + item.marketId}>{item.question}</a>;
}

function averageBuy(cost: number | null, shares: number | null) {
  if (cost === null || !shares) return '—';
  const n = BigInt(shares);
  const hundredths = (BigInt(cost) * 100n + n / 2n) / n;
  return String(hundredths / 100n) + '.' + String(hundredths % 100n).padStart(2, '0');
}

function AllActivity({ revision }: { revision: number }) {
  const [pages, setPages] = useState<string[]>([]);
  const result = useRead<ActivityPage>('/portfolio/activity' + (pages.at(-1) ?? ''), revision);
  const last = result.value?.entries.at(-1);
  return <>
    {result.error && <p role="alert">{result.error}</p>}
    <p>Order rows show submitted limits and current status. Execution rows show actual fill prices.</p>
    {result.value && (last ? <Table headings={['When', 'Market', 'Order #', 'Type', 'Side', 'Price', 'Shares']}
      rows={result.value.entries.map(item => [date(item.acceptedAt), marketLink(item), item.sequence,
        item.kind, item.side + ' ' + item.outcome, item.price, item.quantity])} /> : <p>No trading activity.</p>)}
    <div className="pager">
      <button disabled={!pages.length} onClick={() => setPages(p => p.slice(0, -1))}>Newer activity</button>
      <button disabled={!last || !result.value?.more || !!result.error}
        onClick={() => last && setPages(p => [...p, '?before=' + last.cursorId + '&maker=' + last.cursorMaker])}>Older activity</button>
    </div>
  </>;
}

function cancellationRelease(order: Portfolio['orders'][number]) {
  const amount = order.side === 'BUY' ? order.price * order.remaining : order.remaining;
  const unit = order.side === 'BUY' ? 'credit' : order.outcome + ' share';
  return number.format(amount) + ' ' + unit + (amount === 1 ? '' : 's');
}

function focusSection(id: string) {
  const target = document.getElementById(id);
  target?.focus({ preventScroll: true });
  target?.scrollIntoView({ block: 'start' });
}

function MarketResults({ results, local }: { local: boolean; results: Portfolio['performance'] }) {
  const [scope, setScope] = useState('all');
  const completed = results.filter(item => item.complete);
  const peak = results.reduce((max, item) => Math.max(max, Math.abs(item.net)), 1);
  const visible = results.filter(item => scope === 'all' || item.complete === (scope === 'realised'));
  return <section className="card" aria-labelledby="net-title">
    <div className="portfolio-tools">
      <h2 id="net-title" tabIndex={-1}>Performance by market</h2>
      {results.length > 0 && <label>Result type
        <select value={scope} onChange={e => setScope(e.target.value)}>
          <option value="all">All markets</option>
          <option value="open">Open exposure</option>
          <option value="realised">Realised results</option>
        </select>
      </label>}
    </div>
    {local && completed.length > 0 && <p><strong>Realised net · {signed.format(completed.reduce(
      (total, item) => total + BigInt(item.net), 0n))} virtual credits</strong> across {completed.length} completed
      {completed.length === 1 ? ' market' : ' markets'}</p>}
    <p className="muted">Net credits include purchases, sales, pair backing and settlement.
      Reserve transfers cancel out. Starting grants are excluded.</p>
    {visible.length ? <Table headings={['Market', 'Net credits', 'Interpretation']}
      rows={visible.map(item => [marketLink(item),
        <div className={item.complete ? 'flow realised' : 'flow'} data-sign={Math.sign(item.net)}>
          {signed.format(item.net)}
          <span aria-hidden="true"><i style={{ width: Math.abs(item.net) / peak * 50 + '%' }} /></span>
        </div>,
        item.complete ? 'Realised result' : 'Open exposure · credit flow only'])} />
      : <p>{results.length ? 'No markets match this result type.' : 'No market activity yet.'}</p>}
  </section>;
}

function Positions({ positions }: { positions: Portfolio['positions'] }) {
  const [outcome, setOutcome] = useState('all');
  const [sort, setSort] = useState('market');
  const visible = positions.filter(item => outcome === 'all' || item.outcome === outcome);
  if (sort === 'shares') visible.sort((a, b) => b.available - a.available);
  if (sort === 'reserved') visible.sort((a, b) => b.reserved - a.reserved);
  if (sort === 'market') visible.sort((a, b) => a.question.localeCompare(b.question, 'en'));
  return <section className="card" aria-labelledby="positions">
    <div className="portfolio-tools">
      <h2 id="positions" tabIndex={-1}>Positions</h2>
      {positions.length > 0 && <>
        <label>Outcome
          <select value={outcome} onChange={e => setOutcome(e.target.value)}>
            <option value="all">All outcomes</option><option>YES</option><option>NO</option>
          </select>
        </label>
        <label>Sort positions
          <select value={sort} onChange={e => setSort(e.target.value)}>
            <option value="market">Market A–Z</option>
            <option value="shares">Most available shares</option>
            <option value="reserved">Most reserved shares</option>
          </select>
        </label>
      </>}
    </div>
    {visible.length ? <>
      <Table headings={['Market', 'Outcome', 'Available shares', 'Reserved shares', 'Average buy', 'Bid estimate']}
        rows={visible.map(item => [marketLink(item), item.outcome, number.format(item.available), number.format(item.reserved),
          averageBuy(item.cost, item.acquired), item.bidValue === null ? '—' : number.format(item.bidValue)])} />
      <p className="muted">Average buy price covers all purchases of that outcome, excluding minted pairs.
        A bid estimate requires enough depth at the best bid, no own order there and no reserved shares.
        A dash means unavailable. Execution is never guaranteed.</p>
    </> : <p className="muted">{positions.length ? 'No positions match this outcome.' : 'No positions yet.'}</p>}
  </section>;
}

function PortfolioView({ risk, local, fresh, portfolio, submit, disabled, revision }: {
  risk: Risk; fresh: boolean;
  local: boolean; portfolio: Portfolio; submit: Submit; disabled: boolean; revision: number;
}) {
  const [expanded, setExpanded] = useState(false);
  const activity = useRef<HTMLDetailsElement>(null);
  function showActivity() {
    if (!activity.current) return;
    activity.current.open = true;
    focusSection('trade-history');
  }
  return <div className="stack">
    <nav className="portfolio-links" aria-label="Portfolio shortcuts">
      <button onClick={() => focusSection('open-orders')}>Open orders ({portfolio.orders.length})</button>
      <button onClick={() => focusSection('settlement-history')}>Receipts</button>
      <button onClick={() => focusSection('net-title')}>Results</button>
      <button onClick={() => focusSection('positions')}>Positions</button>
      {local && fresh && <button onClick={() => focusSection('exposure-title')}>Exposure</button>}
      <button onClick={showActivity}>Trade history</button>
      <button onClick={() => focusSection('credit-history')}>Credit history</button>
    </nav>
    <section className="card compact-rows orders" aria-labelledby="open-orders">
      <h2 id="open-orders" tabIndex={-1}>Open orders</h2>
      {portfolio.orders.length ? <>
        <Table headings={['Market', 'Order', 'Limit (credits)', 'Progress', 'Cancel releases', 'Action']}
          rows={portfolio.orders.map(item => [
            marketLink(item), item.side + ' ' + item.outcome, number.format(item.price),
            <>{item.remaining === item.quantity ? 'Resting' : 'Partially filled'}
              <small className="muted">{number.format(item.quantity - item.remaining)} of {number.format(item.quantity)} filled</small>
              <span className="fill-track" aria-hidden="true">
                <span style={{ width: (item.quantity - item.remaining) / item.quantity * 100 + '%' }} />
              </span>
              <small>{number.format(item.remaining)} remaining</small></>,
            cancellationRelease(item),
            <button disabled={disabled}
              aria-label={`Cancel order: ${item.question}, ${item.side} ${item.outcome}, limit ${number.format(item.price)}, order ${item.sequence}, release up to ${cancellationRelease(item)}`}
              onClick={() => void submit(`/markets/${item.marketId}/orders/${item.sequence}/cancel`,
                undefined, remaining => `${number.format(remaining)} unfilled share${remaining === 1 ? '' : 's'} cancelled.`)}>
              Cancel order
            </button>,
          ])} />
        <p className="muted">Only unfilled shares can be cancelled. More fills may reduce the amount released.</p>
      </>
        : <p className="muted">No open orders.</p>}
    </section>
    <PersonalSettlementHistory revision={revision} />
    <MarketResults local={local} results={portfolio.performance} />
    <Positions positions={portfolio.positions} />
    {local && fresh && <PortfolioRisk portfolio={portfolio} risk={risk} />}
    <section className="card" aria-labelledby="closed-orders">
      <h2 id="closed-orders">Recent closed orders</h2>
      {portfolio.closedOrders.length ? <>
        <p className="muted">Up to 25 orders, newest submission first.</p>
        <Table headings={['Submitted (UTC)', 'Market', 'Order', 'Limit (credits)', 'Status', 'Ordered', 'Filled', 'Cancelled']}
          rows={portfolio.closedOrders.map(order => [
            date(order.acceptedAt), marketLink(order), `${order.side} ${order.outcome}`, number.format(order.price),
            order.status === 'FILLED' ? 'Filled' : 'Cancelled', number.format(order.quantity),
            number.format(order.filled), number.format(order.cancelled),
          ])} />
      </> : <p className="muted">No filled or cancelled orders yet.</p>}
    </section>
    <section className="card" aria-labelledby="recent-fills">
      <h2 id="recent-fills">Recent fills</h2>
      {portfolio.fills.length ? <Table headings={['When (UTC)', 'Market', 'Side', 'Outcome', 'Price', 'Shares']}
        rows={portfolio.fills.map(fill => [date(fill.acceptedAt), marketLink(fill), fill.side, fill.outcome,
          number.format(fill.price), number.format(fill.quantity)])} />
        : <p className="muted">No fills yet.</p>}
    </section>
    <details ref={activity} className="card" onToggle={event => setExpanded(event.currentTarget.open)}>
      <summary id="trade-history">All orders and executions</summary>
      {expanded && <AllActivity revision={revision} />}
    </details>
    <CreditHistory revision={revision} />
  </div>;
}

function PersonalSettlementHistory({ revision }: { revision: number }) {
  const [cursors, setCursors] = useState<string[]>([]);
  const before = cursors.at(-1);
  const history = useRead<SettlementHistory>(`/portfolio/settlements${before ? '?before=' + before : ''}`, revision);
  const page = history.value;
  const statuses = { REDEEMED: 'Redeemed', PENDING: 'Pending', BLOCKED: 'Blocked for review' };
  return <section className="card compact-rows receipts" aria-labelledby="settlement-history">
    <h2 id="settlement-history" tabIndex={-1}>Settlement history</h2>
    <p className="muted">Payouts exclude trading costs. See Results for net credits by market.</p>
    {history.error && <p className="error" role="alert">{history.error}</p>}
    {!history.error && !page && <p className="muted">Loading settlement history…</p>}
    {page && (page.entries.length ? <Table headings={['Market', 'Position', 'Final outcome', 'Shares', 'Planned credits',
      'Credits received', 'Status', 'Redeemed (UTC)']}
      rows={page.entries.map(item => [item.question, item.outcome, `${item.finalOutcome} · v${item.version}`,
        number.format(item.quantity), number.format(item.plannedCredits),
        item.receivedCredits === null ? '—' : number.format(item.receivedCredits), statuses[item.status],
        item.redeemedAt ? date(item.redeemedAt) : '—'])} />
      : <p className="muted">No settlement receipts yet. Check the market’s resolution for any decision or blocked payout plan.</p>)}
    {(cursors.length > 0 || page?.nextBefore) && <div className="pager">
      <button disabled={!cursors.length} onClick={() => setCursors(value => value.slice(0, -1))}>Newer receipts</button>
      <button disabled={!page?.nextBefore || Boolean(history.error)} onClick={() => {
        if (page?.nextBefore) setCursors(value => [...value, page.nextBefore!]);
      }}>Older receipts</button>
    </div>}
  </section>;
}

function CreditHistory({ revision }: { revision: number }) {
  const [cursors, setCursors] = useState<string[]>([]);
  const before = cursors.at(-1);
  const history = useRead<Journal>(`/portfolio/history${before ? '?before=' + before : ''}`, revision);
  const page = history.value;
  return <section className="card">
    <h2 id="credit-history" tabIndex={-1}>Credit history</h2>
    {history.error && <p className="error" role="alert">{history.error}</p>}
    {page && (page.entries.length ? <Table headings={['When (UTC)', 'Activity', 'Market', 'Available change', 'Reserved change']}
      rows={page.entries.map(entry => [entry.acceptedAt ? date(entry.acceptedAt) : 'Setup',
        postingNames[entry.reason] ?? entry.reason, entry.question ?? '—',
        signed.format(entry.availableDelta), signed.format(entry.reservedDelta)])} /> : <p className="muted">No entries.</p>)}
    {(cursors.length > 0 || page?.nextBefore) && <div className="pager">
      <button disabled={!cursors.length} onClick={() => setCursors(value => value.slice(0, -1))}>Newer entries</button>
      <button disabled={!page?.nextBefore} onClick={() => {
        if (page?.nextBefore) setCursors(value => [...value, page.nextBefore!]);
      }}>Older entries</button>
    </div>}
  </section>;
}

function Table({ headings, rows }: { headings: string[]; rows: ReactNode[][] }) {
  return <div className="table-scroll" tabIndex={0} role="region" aria-label={headings.join(', ')}><table aria-label={headings.join(', ')}>
    <thead><tr>{headings.map(heading => <th key={heading} scope="col">{heading}</th>)}</tr></thead>
    <tbody>{rows.map((row, i) => <tr key={i}>{row.map((cell, j) => <td key={j} data-heading={headings[j]}>{cell}</td>)}</tr>)}</tbody>
  </table></div>;
}

createRoot(document.getElementById('root')!).render(<App />);
