import { expect, test } from '@playwright/test';
import { authCode, credentials, csrf, login, testDatabase } from './fixtures';
import { assertAccessible, assertReflow } from './accessibility';

const initialPassword = 'synthetic-pilot-first-password';
const newPassword = 'synthetic-pilot-recovered-password';
const market = '/api/markets/pilot-rehearsal-award';

test('rehearses mobile invitation, pilot trading pause, support and session recovery', async ({ browser }) => {
  test.setTimeout(150_000);
  const alerts = '/api/staff/liquidity-alerts';
  const liquidity = '/api/staff/market-liquidity';
  const sampling = liquidity + '/sampling';
  const history = liquidity + '/history?market=resolution-harbour&outcome=YES';
  const execution = liquidity + '/execution?market=resolution-harbour&outcome=YES&side=BUY&limit=50&quantity=5';
  const adminContext = await browser.newContext();
  const mobile = await browser.newContext({ viewport: { width: 360, height: 780 }, isMobile: true, hasTouch: true });
  const recoveryContext = await browser.newContext();
  const reviewerContext = await browser.newContext();
  const operator = await adminContext.newPage();
  const trader = await mobile.newPage();
  const recovery = await recoveryContext.newPage();
  const reviewer = await reviewerContext.newPage();
  try {
    expect((await trader.request.get('/api/discovery')).status()).toBe(401);
    expect((await trader.request.get('/api/staff/pilot/reconciliation')).status()).toBe(401);
    expect((await trader.request.get('/api/staff/pilot/metrics')).status()).toBe(401);
    expect((await trader.request.get(liquidity)).status()).toBe(401);
    expect((await trader.request.get(sampling)).status()).toBe(401);
    expect((await trader.request.get(execution)).status()).toBe(401);
    expect((await trader.request.get(history)).status()).toBe(401);
    expect((await trader.request.get(alerts)).status()).toBe(401);
    await login(operator, 'pilot-operator', await authCode('pilot-operator'));
    expect((await reviewer.request.post('/api/session/login', { headers: await csrf(reviewer.request),
      form: { username: 'pilot-resume-reviewer', password: await credentials('pilot-resume-reviewer') } })).status()).toBe(401);
    await login(reviewer, 'pilot-resume-reviewer', await authCode('pilot-resume-reviewer'));
    await expect(reviewer.getByRole('heading', { name: 'Independent resumption review' })).toBeVisible();
    expect((await reviewer.request.get('/api/staff/pilot')).status()).toBe(403);
    expect((await reviewer.request.get('/api/staff/pilot/metrics')).status()).toBe(403);
    expect((await reviewer.request.get(liquidity)).status()).toBe(403);
    expect((await reviewer.request.get(sampling)).status()).toBe(403);
    expect((await reviewer.request.get(execution)).status()).toBe(403);
    expect((await reviewer.request.get(history)).status()).toBe(403);
    expect((await reviewer.request.post('/api/staff/pilot/pause', { headers: await csrf(reviewer.request), data: { reason: 'Not allowed' } })).status()).toBe(403);
    await expect(operator.getByRole('heading', { name: 'Pilot rehearsal' })).toBeVisible();
    const shortcuts = operator.getByRole('navigation', { name: 'Operator shortcuts' });
    await shortcuts.getByRole('button', { name: 'Liquidity' }).press('Enter');
    await expect(operator.getByText('Market liquidity · synthetic fixtures')).toBeFocused();
    await expect(operator.getByRole('region', { name: 'Market liquidity', exact: true })).toHaveCount(0);
    await shortcuts.getByRole('button', { name: 'Incidents' }).click();
    await expect(operator.getByRole('heading', { name: 'Incident and recovery' })).toBeFocused();
    const integrity = operator.getByRole('region', { name: 'Credit integrity and reconciliation' });
    const metrics = operator.getByRole('region', { name: 'Rehearsal performance' });
    const metric = (name: string) => metrics.getByRole('row').filter({ has: operator.getByRole('rowheader', { name, exact: true }) }).getByRole('cell');
    await expect(integrity.getByText('Start the rehearsal to view integrity checks.')).toBeVisible();
    await expect(metrics.getByText('Start the rehearsal to view performance metrics.')).toBeVisible();
    expect((await reviewer.request.get(alerts)).status()).toBe(403);
    const centre = operator.getByRole('region', { name: 'Liquidity alert centre' });
    await expect(centre.getByText('Collection disabled')).toBeVisible();
    const fixture = testDatabase();
    await fixture.connect();
    try {
      const { rows } = await fixture.query(`insert into liquidity_alert(market_id, outcome, side, kind, opened_at, evidence)
        values ('fictional-final', 'YES', 'BUY', 'WAITING', now() - interval '5 minutes',
          'Untouched best order waited 300 seconds. No opposing quote.') returning id`);
      const cases = '/api/staff/liquidity-investigations';
      const detail = cases + '/' + rows[0].id;
      const action = detail + '/actions';
      expect((await trader.request.get(cases)).status()).toBe(401);
      expect((await reviewer.request.get(cases)).status()).toBe(403);
      expect((await reviewer.request.get(detail)).status()).toBe(403);
      expect((await operator.request.post(action)).status()).toBe(403);
      expect((await reviewer.request.post(action, { headers: await csrf(reviewer.request) })).status()).toBe(403);
      await centre.getByRole('button', { name: 'Refresh alerts' }).click();
      const evidence = centre.getByText(/At opening · Untouched best order waited 300 seconds/);
      await expect(evidence).toBeVisible();
      await centre.getByRole('button', { name: /Investigate #/ }).click();
      const workspace = centre.getByRole('article', { name: /Investigation #/ });
      await workspace.getByRole('button', { name: /Acknowledge alert/ }).click();
      await workspace.getByLabel('Classification').selectOption('INSUFFICIENT');
      await workspace.getByLabel('Evidence reviewed').selectOption('OPENING');
      await workspace.getByLabel(/Rationale/).fill('The wait alone cannot establish intent.');
      await workspace.getByRole('button', { name: 'Record finding' }).click();
      await workspace.getByRole('button', { name: /Complete review with/ }).click();
      await expect(workspace.getByRole('button', { name: 'Append correction' })).toBeEnabled();
      await workspace.getByLabel('Classification').selectOption('EXPECTED');
      await workspace.getByLabel('Evidence reviewed').selectOption('OPENING');
      await workspace.getByLabel(/Rationale/).fill('Rechecked the resting quote.');
      await workspace.getByRole('button', { name: 'Append correction' }).click();
      await expect(workspace.getByText(/Latest finding · Expected market behaviour/)).toBeVisible();
      await workspace.getByText('Evidence and review timeline').click();
      await expect(workspace.getByText(/The wait alone/)).toBeVisible();
      await expect(workspace.getByText(/Rechecked the resting quote/)).toBeVisible();
      await centre.getByRole('button', { name: 'Open investigation report' }).click();
      const investigations = centre.getByRole('region', { name: 'Investigation report' });
      await investigations.getByLabel('Review status').selectOption('COMPLETED');
      await investigations.getByLabel('Question or market ID').fill('Foxes');
      await investigations.getByRole('button', { name: 'Apply report filters' }).click();
      await expect(investigations.getByText('1 expected')).toBeVisible();
      await operator.setViewportSize({ width: 360, height: 780 });
      await assertReflow(operator);
      await assertAccessible(operator, 'Mobile investigation timeline and report');
      await operator.setViewportSize({ width: 1280, height: 720 });
      await workspace.getByRole('button', { name: 'Close investigation view' }).click();
      await investigations.getByRole('button', { name: /Review #/ }).click();
      await expect(workspace.getByText(/Latest finding · Expected/)).toBeVisible();
      await workspace.getByRole('button', { name: 'Close investigation view' }).click();
      await centre.getByRole('button', { name: 'Hide investigation report' }).click();
      await centre.getByText(/Recent history .1 of/).click();
      await expect(evidence).toBeVisible();
      await expect(centre.getByText('Awaiting observed recovery')).toBeVisible();
    } finally { await fixture.end(); }
    const blind = '/api/staff/liquidity-investigations/blind';
    expect((await reviewer.request.get(blind)).status()).toBe(403);
    expect((await operator.request.post(blind + '/actions')).status()).toBe(403);
    await operator.goto('/?rehearsal=1');
    const exercise = operator.getByRole('region', { name: 'Blind rehearsal' });
    await exercise.getByText(/Replay evidence/).click();
    await exercise.getByLabel('Suspected condition').selectOption('WITHDRAWAL');
    await exercise.getByLabel('Affected incoming side').selectOption('SELL');
    await exercise.getByLabel('Seconds from replay start').fill('710');
    await exercise.getByLabel('Confidence').selectOption('MEDIUM');
    await exercise.getByLabel(/Observed evidence/).fill('Bid depth fell during a quiet interval.');
    await exercise.getByRole('button', { name: 'Record unalerted observation' }).click();
    await exercise.getByText('Observations (1)').click();
    await expect(exercise.getByText(/Bid depth fell/)).toBeVisible();
    await assertAccessible(operator, 'Blind operator observation');
    await operator.goto('/');
    await expect(exercise).toHaveCount(0);
    const toggle = operator.getByText('Market liquidity · synthetic fixtures');
    const report = operator.getByRole('region', { name: 'Market liquidity', exact: true });
    await toggle.press('Enter');
    await expect(report.getByRole('article', { name: /River Foxes/ })).toBeVisible();
    await expect(report.getByText(/Pilot orders are excluded/)).toBeVisible();
    const sampler = report.getByRole('region', { name: 'Sampling health' });
    await expect(sampler.getByText('HEALTHY')).toBeVisible();
    await sampler.getByText('Latest capture details').click();
    await expect(sampler.getByText(/Rows written/)).toBeVisible();
    await report.getByLabel('Market category').selectOption('ECONOMICS');
    await expect(report.getByRole('article', { name: /River Foxes/ })).toHaveCount(0);
    await report.getByLabel('Sort markets').selectOption('name');
    await expect(report.getByRole('article').first()).toHaveAccessibleName(/fictional basket index/);
    const harbour = report.getByRole('article', { name: /Harbour Gauge/ });
    await expect.poll(async () => (await (await operator.request.get(history)).json()).samples.length)
      .toBeGreaterThan(0);
    expect((await (await operator.request.get(history)).json()).health.state).toBe('EMPTY');
    const endBucket = 6000000;
    const sample = (offset: number, matchedShares: number) => ({
      observedAt: new Date((endBucket - offset) * 300000).toISOString(), closed: false,
      matchedShares, filledOrders: 2, cancelled: 0, bid: 44, ask: null, bidShares: 5, askShares: 0,
    });
    await operator.route('**/staff/market-liquidity/history**', route => route.fulfill({ json: {
      health: { state: 'INSUFFICIENT', reason: 'Waiting for three consecutive samples in the same category.' },
      intervalSeconds: 300, endBucket, samples: [sample(3, 1), sample(1, 5), sample(0, 8)],
    } }), { times: 1 });
    await harbour.getByText('Liquidity history').press('Enter');
    await expect(harbour.getByText('YES · Bids only for 2 consecutive samples')).toBeVisible();
    await expect(harbour.getByText('YES · Insufficient evidence')).toBeVisible();
    await harbour.getByText('How to read the indicator').press('Enter');
    await expect(harbour.getByText(/Depth includes all prices/)).toBeVisible();
    await harbour.getByLabel('History metric').selectOption('matchedShares');
    await expect(harbour.getByText('Latest 3 · Peak 3 · 3/12 samples')).toBeVisible();
    await expect(harbour.locator('.sample-chart rect')).toHaveCount(1);
    await harbour.getByText('Exact observations').press('Enter');
    await expect(harbour.getByRole('region', { name: 'Historical observations' }).getByText('Missing')).toHaveCount(9);
    expect((await operator.request.get(execution.replace('limit=50', 'limit=100'))).status()).toBe(400);
    expect((await operator.request.get(execution.replace('resolution-harbour', 'pilot-rehearsal-award'))).status()).toBe(404);
    await harbour.getByText('Price depth and execution').press('Enter');
    const analyse = harbour.getByRole('button', { name: 'Analyse execution' });
    const analysis = harbour.getByRole('region', { name: 'Execution analysis' });
    await analyse.press('Enter');
    await expect(analysis.getByText('No orders for this side and outcome.')).toBeVisible();
    await harbour.getByLabel('Limit (1–99)').fill('0');
    await expect(analyse).toBeDisabled();
    await expect(analysis).toHaveCount(0);
    await harbour.getByLabel('Limit (1–99)').fill('55');
    await harbour.getByLabel('Incoming side').selectOption('SELL');
    await analyse.click();
    await expect(analysis.getByText('All accepted SELL YES orders')).toBeVisible();
    await harbour.getByText('Order breakdown').press('Enter');
    await expect(harbour.getByText('Mean — · Median —')).toBeVisible();
    await operator.setViewportSize({ width: 320, height: 780 });
    await assertReflow(operator);
    await assertAccessible(operator, 'synthetic market liquidity');
    await operator.route('**/staff/market-liquidity/execution**', route => route.fulfill({ status: 503, json: {} }), { times: 1 });
    await analyse.click();
    await expect(harbour.getByRole('alert')).toContainText('Analysis unavailable');
    await expect(analysis).toHaveCount(0);
    await harbour.getByText('Price depth and execution').press('Enter');
    await operator.route('**/staff/market-liquidity/history**', route => route.fulfill({ status: 503, json: {} }), { times: 1 });
    await harbour.getByRole('button', { name: 'Refresh history' }).click();
    await expect(harbour.getByRole('alert')).toContainText('History unavailable');
    await expect(harbour.locator('.sample-chart')).toHaveCount(0);
    await expect(harbour.locator('.sample-health')).toHaveCount(0);
    const sampleTime = '2026-12-16T12:00:00Z';
    const failure = { startedAt: sampleTime, scheduledAt: sampleTime, observedAt: sampleTime,
      failure: 'LOCK_TIMEOUT', retries: 2, written: 0, expected: 30, durationMs: 1700, committed: false };
    await operator.route('**' + sampling, route => route.fulfill({ json: {
      state: 'GAP', intervalSeconds: 300, retriesEnabled: true, latest: failure, latestFailure: failure,
      asOf: sampleTime, lastSuccess: null, cycles: 1, successful: 0, consecutiveFailures: 1, recovered: 0,
    } }), { times: 1 });
    await report.getByRole('button', { name: 'Refresh snapshot' }).click();
    await expect(sampler.getByText('GAP', { exact: true })).toBeVisible();
    await expect(sampler.getByText(/lock timeout/)).toBeVisible();
    await expect(sampler.getByText(/Rows written 0/)).toBeVisible();
    await assertReflow(operator);
    await operator.route('**' + sampling, route => route.fulfill({ status: 503, json: {} }), { times: 1 });
    await report.getByRole('button', { name: 'Refresh snapshot' }).click();
    await expect(sampler.getByRole('alert')).toContainText('Sampling status unavailable');
    await expect(sampler.getByText('GAP', { exact: true })).toHaveCount(0);
    await operator.route('**' + liquidity, route => route.fulfill({ status: 503, json: {} }), { times: 1 });
    await report.getByRole('button', { name: 'Refresh snapshot' }).click();
    await expect(sampler.getByText('HEALTHY')).toBeVisible();
    await expect(report.getByRole('alert')).toContainText('Snapshot unavailable');
    await expect(report.getByRole('article')).toHaveCount(0);
    await report.getByRole('button', { name: 'Refresh snapshot' }).click();
    await expect(harbour).toBeVisible();
    await toggle.press('Enter');
    await operator.setViewportSize({ width: 1280, height: 900 });
    await operator.getByRole('button', { name: 'Start two-week rehearsal' }).click();
    await expect(integrity.getByText('All 9 integrity checks balanced.')).toBeVisible();
    await expect(metric('First-trade completion rate')).toHaveText('Not available');
    await expect(metric('Median time to first fill')).toHaveText('Not available (0 filled participants)');
    await assertAccessible(operator, 'pilot operator initial dashboard');
    await operator.getByRole('button', { name: 'Create synthetic invitation' }).click();
    const invitation = operator.getByLabel('Code to copy');
    await expect(invitation).toBeVisible();
    const inviteCode = await invitation.inputValue();
    await operator.getByRole('button', { name: 'Hide code' }).click();

    const connection = await mobile.newCDPSession(trader);
    await connection.send('Network.enable');
    await connection.send('Network.emulateNetworkConditions', {
      offline: false, latency: 150, downloadThroughput: 48_000, uploadThroughput: 16_000, connectionType: 'cellular3g',
    });
    await trader.goto('/');
    await expect(trader.getByRole('heading', { name: 'Sign in' })).toBeVisible();
    await assertReflow(trader);
    await assertAccessible(trader, 'mobile sign-in');
    const password = trader.getByLabel('Password', { exact: true });
    await expect(password).toHaveAttribute('type', 'password');
    await trader.getByRole('button', { name: 'Show password' }).press('Enter');
    await expect(password).toHaveAttribute('type', 'text');
    const join = trader.getByRole('button', { name: 'Use rehearsal invitation' });
    await join.focus();
    await trader.keyboard.press('Enter');
    const invitationInput = trader.getByLabel('Invitation code');
    await expect(trader.getByRole('heading', { name: 'Accept a rehearsal invitation' })).toBeFocused();
    await expect(invitationInput).toBeVisible();
    await trader.keyboard.press('Tab');
    await expect(invitationInput).toBeFocused();
    await assertAccessible(trader, 'synthetic enrollment');
    await invitationInput.fill(inviteCode);
    await invitationInput.press('Tab');
    await expect(trader.getByLabel('New password')).toBeFocused();
    await trader.getByLabel('New password').fill(initialPassword);
    await trader.getByRole('combobox', { name: 'Synthetic territory' }).selectOption('NG-LA');
    await trader.getByRole('checkbox', { name: /synthetic participant/ }).check();
    await trader.getByRole('checkbox', { name: /I accept/ }).check();
    await trader.getByRole('checkbox', { name: /I acknowledge/ }).check();
    await trader.getByRole('button', { name: 'Accept invitation' }).press('Enter');
    const usernameOutput = trader.getByLabel('New rehearsal username');
    await expect(usernameOutput).toHaveText(/^pilot-/);
    await expect(usernameOutput).toBeFocused();
    const username = (await usernameOutput.textContent())!;
    await trader.getByRole('button', { name: 'Back to sign in' }).click();
    await expect(trader.getByRole('heading', { name: 'Sign in' })).toBeFocused();
    await expect(password).toHaveAttribute('type', 'password');
    await trader.getByLabel('Username').fill(username);
    await trader.getByLabel('Password', { exact: true }).fill(initialPassword);
    await trader.getByRole('button', { name: 'Sign in' }).click();
    await expect(trader.getByTestId('available')).toHaveText('1,000');
    await expect(trader.getByRole('main')).toBeFocused();
    await expect(trader.getByRole('link', { name: 'Nigeria' })).toHaveCount(0);
    expect((await trader.request.get('/api/discovery')).status()).toBe(403);
    expect((await operator.request.get('/api/discovery')).status()).toBe(403);
    for (const path of ['/api/portfolio/risk', '/api/portfolio/risk/scenarios', '/api/portfolio/risk/profiles', '/api/portfolio/risk/versions', '/api/portfolio/risk/profiles/comparison', '/api/portfolio/risk/history', '/api/portfolio/risk/breaches', '/api/portfolio/risk/breaches/analytics/7', '/api/portfolio/risk/report', '/api/notifications', '/api/notifications/history?market=fictional-final', '/api/notifications/report', '/api/notifications/layout', '/api/discovery/news', '/api/staff/news', '/api/markets/fictional-final/trends', '/api/discovery/profiles', '/api/discovery/discussion/afcon-27', '/api/staff/discussions']) {
      expect((await trader.request.get(path)).status()).toBe(403);
      expect((await operator.request.get(path)).status()).toBe(403);
    }
    expect((await trader.request.post('/api/discovery/pick/afcon-27',
      { headers: await csrf(trader.request), data: { value: true } })).status()).toBe(403);
    const catalogue = trader.getByRole('region', { name: 'Market catalogue' });
    await expect(catalogue.getByRole('button', { name: 'Filters', exact: true })).toBeVisible();
    const permittedMarkets = catalogue.getByRole('button').and(catalogue.locator('.event'));
    await expect(permittedMarkets).toHaveCount(1);
    expect(await trader.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
    await assertAccessible(trader, 'mobile pilot discovery');
    await permittedMarkets.click();
    const ticket = trader.getByRole('button', { name: 'Go to order ticket' });
    await ticket.tap();
    await expect(trader.getByRole('dialog', { name: 'Limit order' })).toBeVisible();
    await expect(trader.getByLabel('Price (credits)')).toBeVisible();
    await assertAccessible(trader, 'mobile pilot market and order preview');
    expect((await trader.request.get('/api/markets/fictional-award')).status()).toBe(404);
    expect((await trader.request.post('/api/markets/pilot-rehearsal-award/alerts', {
      data: {}, headers: await csrf(trader.request),
    })).status()).toBe(403);
    expect((await trader.request.post('/api/markets/fictional-award/watch', {
      data: { saved: true }, headers: await csrf(trader.request),
    })).status()).toBe(404);
    expect((await operator.request.get('/api/portfolio/preferences')).status()).toBe(403);
    expect((await trader.request.get('/api/markets/fictional-award/resolution')).status()).toBe(404);
    expect((await trader.request.get('/api/staff/pilot')).status()).toBe(403);
    expect((await trader.request.get('/api/staff/pilot/reconciliation')).status()).toBe(403);
    expect((await trader.request.get('/api/staff/pilot/metrics')).status()).toBe(403);
    expect((await trader.request.get(liquidity)).status()).toBe(403);
    expect((await trader.request.get(sampling)).status()).toBe(403);
    expect((await trader.request.get(execution)).status()).toBe(403);
    await connection.detach();
    await trader.setViewportSize({ width: 320, height: 780 });
    await trader.reload();
    await expect(trader.getByTestId('available')).toHaveText('1,000');
    await trader.keyboard.press('Tab');
    await expect(trader.getByRole('link', { name: 'Skip to main content' })).toBeFocused();
    await trader.keyboard.press('Enter');
    await expect(trader.getByRole('main')).toBeFocused();
    await expect(trader).toHaveURL(/#market\/pilot-rehearsal-award$/);
    await assertReflow(trader);
    await ticket.press('Enter');
    await expect(trader.getByRole('combobox', { name: 'Side', exact: true })).toBeFocused();
    await trader.getByLabel('Price (credits)').fill('60');
    await trader.getByLabel('Quantity', { exact: true }).focus();
    await trader.keyboard.press('Tab');
    await expect(trader.getByRole('region', { name: 'Payout scenario table' })).toBeFocused();
    await trader.keyboard.press('Tab');
    await expect(trader.getByRole('button', { name: 'Review order' })).toBeFocused();
    await trader.keyboard.press('Enter');
    const summary = trader.getByRole('group', { name: 'Review your order' });
    await expect(summary).toBeFocused();
    await expect(summary.locator('.order-risk')).toHaveCount(0);
    await trader.keyboard.press('Enter');
    await expect(summary).toBeFocused();
    await trader.keyboard.press('Tab');
    await expect(trader.getByRole('button', { name: 'Place limit order' })).toBeFocused();
    await trader.keyboard.press('Enter');
    await expect(trader.getByTestId('reserved')).toHaveText('60');
    await expect(trader.getByRole('dialog')).toHaveCount(0);
    await ticket.tap();
    await expect(metric('Enrolled participants')).toHaveText('1');
    await expect(metric('Participants placing orders')).toHaveText('1');
    await expect(metric('First-trade completion rate')).toHaveText('0%');
    await expect(metric('Currently open orders')).toHaveText('1');
    const reserved = integrity.getByRole('row').filter({ hasText: 'Reserved credits vs journal' });
    await expect(reserved.getByRole('cell')).toHaveText(['60 credits', '60 credits', '0', 'Balanced']);
    const drill = testDatabase();
    await drill.connect();
    try {
      // Deliberate isolated test-only discrepancy. The dashboard must not repair it or auto-pause.
      await drill.query('update credit_account set balance = balance + 1 where id = $1', ['available/' + username]);
      await expect(integrity.getByRole('alert')).toContainText('integrity checks need review');
      await expect(integrity.getByRole('row').filter({ hasText: 'Available credits vs journal' })).toContainText('Review required');
      await expect(operator.getByRole('button', { name: 'Pause pilot trading' })).toBeEnabled();
      await operator.getByLabel('Pause reason').fill('Synthetic ledger discrepancy drill.');
      await operator.getByRole('button', { name: 'Pause pilot trading' }).click();
      await expect(trader.getByRole('button', { name: 'Review order' })).toBeDisabled();
      await trader.getByRole('button', { name: 'Close ticket' }).tap();
      await expect(ticket).toBeDisabled();
      expect((await trader.request.post(market + '/orders', {
        data: { side: 'BUY', outcome: 'YES', price: 60, quantity: 1 },
        headers: { ...await csrf(trader.request), 'Idempotency-Key': 'during-pause' },
      })).status()).toBe(409);
      await trader.getByRole('button', { name: 'Portfolio' }).focus();
      await trader.keyboard.press('Enter');
      await expect(trader.getByRole('heading', { name: 'Portfolio', exact: true })).toBeFocused();
      await expect(trader.locator('.exposure')).toHaveCount(0);
      await trader.getByRole('button', { name: 'Cancel order' }).focus();
      await trader.keyboard.press('Enter');
      await expect(trader.getByTestId('reserved')).toHaveText('0');
      await expect(trader.getByText('1 unfilled share cancelled.')).toBeFocused();
      await assertReflow(trader);
      await assertAccessible(trader, 'mobile paused portfolio');
      await expect(trader.getByTestId('available')).toHaveText('1,001');
      await expect(reserved.getByRole('cell')).toHaveText(['0 credits', '0 credits', '0', 'Balanced']);
      await expect(integrity.getByRole('alert')).toBeVisible();
      await operator.getByLabel('Investigation and resumption rationale').fill('Synthetic investigation recorded.');
      await operator.getByRole('button', { name: 'Request resumption' }).click();
      await expect(operator.getByText('Resumption requested.')).toBeVisible();
      const incident = await (await operator.request.get('/api/staff/pilot/incidents')).json();
      const requestId = incident.requests[0].id;
      const decisionPath = `/api/staff/pilot/resume-requests/${requestId}/decision`;
      expect((await operator.request.post('/api/staff/pilot/resume', { headers: await csrf(operator.request) })).status()).toBe(403);
      expect((await operator.request.post(decisionPath, { headers: await csrf(operator.request), data: { approved: true, reason: 'Self approval' } })).status()).toBe(403);
      expect((await reviewer.request.post(decisionPath, { headers: await csrf(reviewer.request), data: { approved: true, reason: 'Unbalanced fixture' } })).status()).toBe(409);
      expect((await (await operator.request.get('/api/staff/pilot/incidents')).json()).paused).toBe(true);
      // Restore the test fixture only; no application repair route exists.
      await drill.query('update credit_account set balance = balance - 1 where id = $1', ['available/' + username]);
      await expect(integrity.getByText('All 9 integrity checks balanced.')).toBeVisible();
    } finally { await drill.end(); }
    await expect(trader.getByTestId('available')).toHaveText('1,000');
    await expect(metric('Cancelled orders')).toHaveText('1');
    const { closedOrders } = await (await trader.request.get('/api/portfolio')).json();
    expect(closedOrders).toEqual([expect.objectContaining({
      marketId: 'pilot-rehearsal-award', status: 'CANCELLED', filled: 0, cancelled: 1,
    })]);
    await trader.getByRole('button', { name: 'Support', exact: true }).focus();
    await trader.keyboard.press('Enter');
    await expect(trader.getByRole('heading', { name: 'Support', exact: true })).toBeFocused();
    await trader.keyboard.press('Tab');
    await expect(trader.getByLabel('Support topic')).toBeFocused();
    await trader.keyboard.press('Tab');
    await expect(trader.getByLabel('Synthetic support message')).toBeFocused();
    await trader.getByLabel('Synthetic support message').fill('Synthetic case to rehearse account recovery.');
    await trader.keyboard.press('Tab');
    await expect(trader.getByRole('button', { name: 'Send support request' })).toBeFocused();
    await trader.keyboard.press('Enter');
    await expect(trader.getByText('Support case opened.')).toBeVisible();
    await expect(metric('Open cases')).toHaveText('1');
    await assertAccessible(trader, 'mobile support and case');
    await assertReflow(trader);
    await expect(metric('Median time to reply')).toHaveText('Not available (0 closed cases)');
    await operator.getByRole('checkbox', { name: 'I verified this synthetic case.' }).check();
    await operator.getByRole('button', { name: 'Issue recovery code' }).click();
    const issued = operator.getByLabel('Code to copy');
    await expect(issued).toBeVisible();
    const recoveryCode = await issued.inputValue();
    await operator.getByRole('button', { name: 'Hide code' }).click();
    await operator.getByLabel('Support reply').fill('Verified the synthetic fixture and issued the recovery code.');
    await operator.getByRole('button', { name: 'Reply and close' }).click();
    const supportQueue = operator.getByRole('region', { name: 'Support queue' });
    await expect(supportQueue.getByRole('button', { name: 'Issue recovery code' })).toHaveCount(0);
    await supportQueue.getByRole('button', { name: 'Closed cases' }).click();
    await expect(supportQueue.getByText(/Verified the synthetic fixture and issued the recovery code/)).toBeVisible();
    await expect(trader.getByText(/Verified the synthetic fixture and issued the recovery code/)).toBeVisible();
    await expect(metric('Closed cases')).toHaveText('1');
    await expect(metric('Median time to reply')).toHaveText(/\d.*\(1 closed case\)/);

    await recovery.goto('/');
    await recovery.getByRole('button', { name: 'Use recovery code' }).click();
    await expect(recovery.getByLabel('Recovery code')).toBeVisible();
    await assertAccessible(recovery, 'synthetic recovery form');
    await recovery.getByLabel('Recovery code').fill(recoveryCode);
    await recovery.getByLabel('New password').fill(newPassword);
    await recovery.getByRole('button', { name: 'Reset password' }).click();
    await expect(recovery.getByText(/Password changed/)).toBeVisible();
    expect((await trader.request.get('/api/portfolio')).status()).toBe(401);
    expect((await recovery.request.post('/api/pilot/reset', {
      data: { code: recoveryCode, password: initialPassword }, headers: await csrf(recovery.request),
    })).status()).toBe(400);
    expect((await recovery.request.post('/api/session/login', {
      form: { username, password: initialPassword }, headers: await csrf(recovery.request),
    })).status()).toBe(401);
    await recovery.getByRole('button', { name: 'Back to sign in' }).click();
    await recovery.getByLabel('Username').fill(username);
    await recovery.getByLabel('Password', { exact: true }).fill(newPassword);
    await recovery.getByRole('button', { name: 'Sign in' }).click();
    await expect(recovery.getByTestId('available')).toHaveText('1,000');

    const db = testDatabase();
    await db.connect();
    try {
      const { rows } = await db.query(`
        select count(*)::int as grants, sum(amount)::int as credits
        from credit_journal where pilot_trader_id = $1
      `, [username]);
      expect(rows).toEqual([{ grants: 1, credits: 1000 }]);
    } finally { await db.end(); }

    // A second synthetic account completes a matched trade with the recovered account.
    await reviewer.getByLabel('Resumption decision').selectOption('reject');
    await assertAccessible(reviewer, 'independent review request');
    await reviewer.getByLabel('Review rationale').fill('Require updated reconciliation evidence.');
    await reviewer.getByRole('button', { name: 'Record resumption decision' }).click();
    await expect(reviewer.getByText('Resumption rejected.')).toBeVisible();
    await operator.getByLabel('Investigation and resumption rationale').fill('Synthetic fixture now reconciles.');
    await operator.getByRole('button', { name: 'Request resumption' }).click();
    await expect(operator.getByText('Resumption requested.')).toBeVisible();
    await reviewer.getByLabel('Resumption decision').selectOption('approve');
    await reviewer.getByLabel('Review rationale').fill('Independent review confirmed all checks.');
    await reviewer.getByRole('button', { name: 'Record resumption decision' }).click();
    await expect(reviewer.getByText('Pilot trading resumed by independent approval.')).toBeVisible();
    await expect(operator.getByRole('button', { name: 'Pause pilot trading' })).toBeEnabled();
    const invite = await operator.request.post('/api/staff/pilot/invites', { headers: await csrf(operator.request) });
    expect(invite.status()).toBe(201);
    const { code } = await invite.json();
    const policy = await (await trader.request.get('/api/pilot')).json();
    const enrollment = await trader.request.post('/api/pilot/enroll', {
      headers: await csrf(trader.request), data: { code, password: initialPassword, territory: 'NG-LA', syntheticAdult: true,
        termsVersion: policy.termsVersion, privacyVersion: policy.privacyVersion, acceptedTerms: true, acknowledgedPrivacy: true },
    });
    expect(enrollment.ok()).toBe(true);
    const second = (await enrollment.json()).username;
    expect((await trader.request.post('/api/session/login', { headers: await csrf(trader.request),
      form: { username: second, password: initialPassword } })).status()).toBe(204);
    // Four first writes in the same newly authenticated browser session.
    const statuses = await trader.evaluate(async () => Promise.all(Array.from({ length: 4 }, async () => {
      const csrfResponse = await fetch('/api/session/csrf');
      if (!csrfResponse.ok) throw new Error('Unable to initialise support request');
      const { header, token } = await csrfResponse.json();
      const response = await fetch('/api/pilot/support', {
        method: 'POST', headers: { 'Content-Type': 'application/json', [header]: token },
        body: JSON.stringify({ topic: 'TRADING', message: 'Synthetic concurrent browser request.' }),
      });
      return response.status;
    })));
    expect(statuses.sort()).toEqual([201, 201, 201, 409]);
    const support = await trader.request.get('/api/pilot/support');
    expect(support.status()).toBe(200);
    expect((await support.json()).cases).toHaveLength(3);

    expect((await trader.request.post(market + '/pairs', { headers: { ...await csrf(trader.request), 'Idempotency-Key': 'metrics-mint' },
      data: { operation: 'MINT', quantity: 1 } })).ok()).toBe(true);
    expect((await trader.request.post(market + '/orders', { headers: { ...await csrf(trader.request), 'Idempotency-Key': 'metrics-sell' },
      data: { outcome: 'YES', side: 'SELL', price: 60, quantity: 1 } })).ok()).toBe(true);
    expect((await recovery.request.post(market + '/orders', { headers: { ...await csrf(recovery.request), 'Idempotency-Key': 'metrics-buy' },
      data: { outcome: 'YES', side: 'BUY', price: 60, quantity: 1 } })).ok()).toBe(true);
    await expect(metric('Enrolled participants')).toHaveText('2');
    await expect(metric('Participants completing a fill')).toHaveText('2');
    await expect(metric('First-trade completion rate')).toHaveText('100%');
    await expect(metric('Median time to first fill')).toHaveText(/\d.*\(2 filled participants\)/);
    await expect(metric('Matched fills')).toHaveText('1');
    await expect(metric('Matched shares')).toHaveText('1');
    await expect(integrity.getByText('All 9 integrity checks balanced.')).toBeVisible();
  } finally {
    await Promise.all([adminContext.close(), mobile.close(), recoveryContext.close(), reviewerContext.close()]);
  }
});
