import { expect, test, type Locator } from '@playwright/test';
import { csrf, login, testDatabase } from './fixtures';
import { assertAccessible, assertReflow, measureJourney } from './accessibility';

const market = 'Will the River Foxes win the fictional cup final?';

// The mobile dock can cover a target that is inside the viewport.
async function clickAboveDock(target: Locator) {
  await target.evaluate(element => element.scrollIntoView({ block: 'center', behavior: 'instant' }));
  await target.click();
}

test('two traders mint, partially fill, cancel and reconcile balances and shares', async ({ browser }) => {
  test.setTimeout(75_000);
  const aliceSession = await browser.newContext();
  const bobSession = await browser.newContext({ viewport: { width: 390, height: 844 } });
  const alice = await aliceSession.newPage();
  const bob = await bobSession.newPage();
  const frames: string[] = [];
  bob.on('websocket', socket => {
    if (socket.url().endsWith('/api/live')) socket.on('framereceived', frame => frames.push(String(frame.payload)));
  });
  try {
    await login(alice, 'alice');
    await bob.route('**/api/portfolio/risk', route => route.fulfill({
      json: { totalShares: 2, marketPercent: 0, categoryPercent: 0 },
    }));
    await login(bob, 'bob');
    await expect(bob.locator('.live-state')).toHaveText('Live');
    expect(frames).toContain('ready');
    const foreign = await bob.request.get('/api/live', {
      headers: { Origin: 'https://other.invalid', Upgrade: 'websocket', Connection: 'Upgrade' },
    });
    expect(foreign.status()).toBe(403);
    // Keep the failing action visible in CI instead of exhausting the scenario deadline.
    alice.setDefaultTimeout(12_000);
    bob.setDefaultTimeout(12_000);
    expect((await bob.request.get('/api/staff/liquidity-alerts')).status()).toBe(403);
    expect((await bob.request.get('/api/staff/market-liquidity')).status()).toBe(403);
    expect((await bob.request.get('/api/staff/market-liquidity/execution?market=fictional-award&outcome=YES&side=BUY&limit=50&quantity=5')).status()).toBe(403);
    expect((await bob.request.get('/api/staff/market-liquidity/history?market=fictional-award&outcome=YES')).status()).toBe(403);
    await expect(bob.locator('.lead')).toBeVisible();
    await bob.evaluate(() => document.fonts.ready.then(() => undefined));
    await measureJourney(bob, 'discovery', bob.locator('.event').first());
    await alice.getByRole('button', { name: market }).click();
    await clickAboveDock(bob.getByRole('button', { name: market }));
    const launch = bob.getByRole('button', { name: 'Go to order ticket' });
    await launch.click();
    await expect(bob.getByLabel('Price (credits)')).toHaveValue('');
    await bob.getByLabel('Price (credits)').fill('60');
    await expect(bob.getByText(/Payout preview unavailable/)).toBeVisible();
    await expect(bob.getByRole('region', { name: 'Potential settlement' })).toHaveCount(0);
    await bob.getByLabel('Quantity', { exact: true }).fill('0');
    await expect(bob.getByLabel('Quantity', { exact: true })).toHaveAttribute('aria-invalid', 'true');
    await expect(bob.getByLabel('Quantity', { exact: true })).toHaveAccessibleDescription(/Check the price and quantity/);
    await expect(bob.getByLabel('Price (credits)')).toHaveAttribute('aria-invalid', 'false');
    await expect(bob.getByRole('button', { name: 'Review order' })).toBeDisabled();
    await bob.getByLabel('Quantity', { exact: true }).fill('10000');
    await expect(bob.getByText('Insufficient available credits.')).toBeVisible();
    await expect(bob.getByLabel('Quantity', { exact: true })).toHaveAccessibleDescription(/Insufficient available credits/);
    await assertAccessible(bob, 'invalid buy order');
    await expect(bob.getByRole('button', { name: 'Review order' })).toBeDisabled();
    await bob.keyboard.press('Escape');
    await expect(launch).toBeFocused();
    await alice.getByRole('button', { name: 'Submit pair action' }).click();
    await expect(alice.getByRole('status')).toHaveText('1 pair minted.');
    await expect(alice.getByTestId('available')).toHaveText('900');
    await alice.getByRole('combobox', { name: 'Side', exact: true }).selectOption('SELL', { timeout: 5000 });
    await alice.getByLabel('Price (credits)').fill('60');
    await expect(alice.getByTestId('order-available')).toHaveText('1');
    await alice.getByLabel('Quantity', { exact: true }).fill('2');
    await expect(alice.getByText('Insufficient available YES shares.')).toBeVisible();
    await expect(alice.getByRole('button', { name: 'Review order' })).toBeDisabled();
    await alice.getByLabel('Quantity', { exact: true }).fill('1');
    await expect(alice.getByText('Minimum proceeds if fully filled')).toBeVisible();
    await alice.getByRole('button', { name: 'Review order' }).click();
    const sellRisk = alice.getByRole('region', { name: 'Pre-trade risk preview' });
    await expect(sellRisk).toContainText('0 → 1 NO');
    await expect(sellRisk).toContainText('Personal exposure limits are off.');
    await alice.getByRole('button', { name: 'Place limit order' }).click();
    await expect(alice.getByRole('status')).toContainText('Resting · 0 of 1 filled.');
    await expect(alice.getByTestId('order-available')).toHaveText('0');
    await expect(alice.getByRole('button', { name: 'Review order' })).toBeDisabled();
    await alice.getByRole('combobox', { name: 'Outcome', exact: true }).selectOption('NO');
    await expect(alice.getByTestId('order-available')).toHaveText('1');
    await alice.getByRole('button', { name: 'Portfolio' }).click();
    const sell = alice.getByRole('region', { name: 'Open orders', exact: true });
    await expect(sell.getByRole('cell', { name: '1 YES share', exact: true })).toBeVisible();
    await expect(alice.getByText(/Order #\d+ accepted/)).toHaveCount(0);
    await expect(sell.getByRole('button', { name: /Cancel order/ })).toHaveAccessibleName(/release up to 1 YES share$/);
    await expect(bob.getByRole('row').filter({ hasText: 'SELL' })).toContainText('60');
    await expect.poll(() => frames).toContain('market');
    await clickAboveDock(bob.getByRole('button', { name: 'Use YES SELL quote at 60' }));
    await expect(bob.getByRole('dialog', { name: 'Limit order' })).toBeVisible();
    await expect(bob.getByLabel('Price (credits)')).toBeFocused();
    await expect(bob.getByLabel('Price (credits)')).toHaveValue('60');
    await bob.getByLabel('Price (credits)').fill('70');
    await bob.getByLabel('Quantity', { exact: true }).fill('2');
    await expect(bob.getByText('140 credits', { exact: true })).toBeVisible();
    await clickAboveDock(bob.getByRole('button', { name: 'Review order' }));
    const buyRisk = bob.getByRole('region', { name: 'Pre-trade risk preview' });
    await expect(buyRisk).toContainText('Full fill · 2 shares');
    await expect(buyRisk).toContainText('New warning · 2 directional shares · limit 2');
    await expect(buyRisk).toContainText('Estimated immediate fill · 1 share');
    await expect(buyRisk).toContainText('No personal limit reached in this projection.');
    await expect(buyRisk).toContainText('Effective markets— → 1.00');
    await expect(bob.getByTestId('reserved')).toHaveText('0');
    await assertAccessible(bob, 'partial and full order impact');
    await assertReflow(bob);
    await bob.unroute('**/api/portfolio/risk');
    await clickAboveDock(bob.getByRole('button', { name: 'Place limit order' }));
    await expect(bob.getByRole('status')).toContainText('Partially filled · 1 of 2 filled.');
    await expect(bob.getByRole('status')).toBeFocused();
    await expect(bob.getByRole('status')).toBeInViewport();
    await expect(bob.getByTestId('reserved')).toHaveText('70');
    await expect(bob.getByText('1 share traded · Synthetic activity')).toBeVisible();
    await expect(bob.getByText(/Last 60 credits/)).toBeVisible();
    const analytics = bob.getByRole('region', { name: 'Market analytics' });
    await clickAboveDock(analytics.getByRole('button'));
    await expect(analytics.locator('dd')).toHaveText(['1', '1', '60–60', '60.00 cr']);
    await expect(analytics).toContainText('Bid depth 1 · Ask depth 0');
    await expect(analytics).toContainText('Buyer-initiated 1 · Seller-initiated 0');
    await expect(analytics).toContainText('Too few fills for a direction');
    expect((await bob.request.get('/api/markets/pilot-rehearsal-award/trends')).status()).toBe(404);
    const tape = await bob.request.get('/api/live/prints');
    expect((await tape.json())[0]).toEqual({ marketId: expect.any(String), acceptedAt: expect.any(String),
      outcome: 'YES', quantity: 1, price: 60 });
    await bob.getByRole('button', { name: 'Portfolio' }).click();
    const shortcuts = bob.getByRole('navigation', { name: 'Portfolio shortcuts' });
    const open = bob.getByRole('region', { name: 'Open orders', exact: true });
    const cancel = open.getByRole('button', { name: 'Cancel order' });
    await expect(open.getByRole('row').filter({ hasText: '1 of 2 filled' })).toContainText('1 remaining');
    await expect(open.getByRole('cell').filter({ hasText: '70 credits' })).toBeVisible();
    await expect(cancel).toHaveAccessibleName(/release up to 70 credits$/);
    const total = bob.getByText('Total credits', { exact: true }).locator('..').locator('dd');
    await expect(total).toHaveText('940');
    await measureJourney(bob, 'cancel', cancel);
    await bob.setViewportSize({ width: 320, height: 780 });
    await assertAccessible(bob, 'mobile partial fill and reserve release');
    await shortcuts.getByRole('button', { name: 'Open orders (1)' }).press('Enter');
    await expect(open.getByRole('heading')).toBeFocused();
    await cancel.press('Enter');
    await expect(shortcuts.getByRole('button', { name: 'Open orders (0)' })).toBeVisible();
    await expect(bob.getByRole('status')).toHaveText('1 unfilled share cancelled.');
    await expect(bob.getByTestId('reserved')).toHaveText('0');
    await expect(bob.getByTestId('available')).toHaveText('940');
    await expect(total).toHaveText('940');
    await expect(bob.getByText('No open orders.')).toBeVisible();
    const notices = await (await bob.request.get('/api/portfolio/updates')).json();
    expect(notices).toEqual(expect.arrayContaining([
      expect.objectContaining({ message: 'Fill · BUY 1 YES at 60 credits each' }),
      expect.objectContaining({ message: expect.stringContaining('Cancelled · Order #') }),
    ]));
    await expect(sell.getByText('No open orders.')).toBeVisible();
    await expect(alice.getByTestId('available')).toHaveText('960');
    const positions = 'Market, Outcome, Available shares, Reserved shares';
    await expect(alice.getByRole('region', { name: positions }).getByRole('row').filter({ hasText: /fictional cup final.*NO/ })).toBeVisible();
    await expect(bob.getByRole('region', { name: positions }).getByRole('row').filter({ hasText: /fictional cup final.*YES/ })).toBeVisible();
    await expect(bob.getByRole('region', { name: 'Recent fills', exact: true })
      .getByRole('row').filter({ hasText: /fictional cup final.*BUY.*YES.*60.*1/ })).toBeVisible();
    await expect(bob.getByRole('row').filter({ hasText: 'Reserve released' })).toContainText('+70');
    await assertAccessible(bob, 'populated portfolio and history');
    await bob.setViewportSize({ width: 320, height: 780 });
    await expect(bob.getByRole('region', { name: positions }).getByText('60.00')).toBeVisible();
    await expect(bob.getByRole('region', { name: 'Performance by market' })).toContainText('-60');
    await shortcuts.getByRole('button', { name: 'Exposure', exact: true }).press('Enter');
    const exposure = bob.getByRole('region', { name: 'Exposure and scenarios' });
    await expect(exposure.getByRole('heading', { name: 'Exposure and scenarios' })).toBeFocused();
    await expect(exposure).toContainText('1 unpaired YES');
    await expect(exposure).toContainText('No published payout terms');
    await expect(exposure).toContainText('100% · Concentrated');
    await exposure.getByText('Try a fictional example').press('Enter');
    await exposure.getByRole('slider', { name: /Practice YES shares/ }).press('ArrowRight');
    await expect(exposure.locator('.practice-exposure [aria-live]')).toContainText('YES 300 · NO 100 · VOID 200');
    await assertReflow(bob);
    await exposure.getByText('Try a fictional example').press('Enter');
    const status = bob.getByRole('combobox', { name: 'Result type' });
    await status.selectOption('realised');
    await expect(bob.getByText('No markets match this result type.')).toBeVisible();
    await status.selectOption('open');
    await expect(bob.getByText('Open exposure · credit flow only')).toBeVisible();
    const outcome = bob.getByRole('combobox', { name: 'Outcome', exact: true });
    await outcome.selectOption('NO');
    await expect(bob.getByText('No positions match this outcome.')).toBeVisible();
    await outcome.selectOption('YES');
    await bob.getByLabel('Sort positions').selectOption('shares');
    await expect(bob.getByRole('region', { name: positions }).getByText('60.00')).toBeVisible();
    for (const [shortcut, heading] of [
      ['Results', 'Performance by market'], ['Positions', 'Positions'], ['Credit history', 'Credit history'],
    ] as const) {
      await shortcuts.getByRole('button', { name: shortcut }).press('Enter');
      const target = bob.getByRole('heading', { name: heading, exact: true });
      await expect(target).toBeFocused();
      await expect(target).toBeInViewport();
    }
    await shortcuts.getByRole('button', { name: 'Trade history' }).press('Enter');
    await expect(bob.getByText('All orders and executions')).toBeFocused();
    await expect(bob.getByRole('row').filter({ hasText: 'EXECUTION' })).toContainText('BUY YES');
    await assertReflow(bob);
    const bobHistory = bob.getByRole('region', { name: 'Recent closed orders', exact: true });
    await expect(bobHistory.getByRole('region').first()).toHaveAttribute('tabindex', '0');
    const aliceHistory = alice.getByRole('region', { name: 'Recent closed orders', exact: true });
    await expect(bobHistory.getByRole('row').filter({ hasText: market }).getByRole('cell')).toHaveText([
      /UTC$/, market, 'BUY YES', '70', 'Cancelled', '2', '1', '1',
    ]);
    await expect(aliceHistory.getByRole('row').filter({ hasText: market }).getByRole('cell')).toHaveText([
      /UTC$/, market, 'SELL YES', '60', 'Filled', '1', '1', '0',
    ]);
    const { closedOrders } = await (await bob.request.get('/api/portfolio')).json();
    expect(closedOrders).toEqual([expect.objectContaining({ marketId: 'fictional-final', side: 'BUY' })]);

    const db = testDatabase();
    await db.connect();
    try {
      const { rows } = await db.query(`
        with postings as (
          select debit_account as account, -amount as delta from credit_journal
          where reason = 'FIXTURE_GRANT' or market_id = 'fictional-final'
          union all select credit_account, amount from credit_journal
          where reason = 'FIXTURE_GRANT' or market_id = 'fictional-final'
        )
        select account, sum(delta)::int as balance from postings group by account order by account
      `);
      expect(rows).toEqual([
        { account: 'available/alice', balance: 960 }, { account: 'available/bob', balance: 940 },
        { account: 'collateral/fictional-final', balance: 100 }, { account: 'issuance', balance: -2000 },
        { account: 'reserved/bob', balance: 0 },
      ]);
    } finally { await db.end(); }
  } finally {
    await aliceSession.close();
    await bobSession.close();
  }
});

test('API enforces ownership, CSRF, integer input, idempotency and cutoff', async ({ browser, request }) => {
  expect((await request.get('/api/portfolio')).status()).toBe(401);
  const aliceSession = await browser.newContext();
  const bobSession = await browser.newContext();
  const alice = await aliceSession.newPage();
  const bob = await bobSession.newPage();
  try {
    await login(alice, 'alice');
    await login(bob, 'bob');
    const path = '/api/markets/cutoff-check/orders';
    const data = { side: 'BUY', outcome: 'NO', price: 45, quantity: 1 };
    const key = { 'Idempotency-Key': 'browser-retry' };
    expect((await alice.request.post(path, { data, headers: key })).status()).toBe(403);
    const headers = { ...await csrf(alice.request), ...key };
    expect((await alice.request.post(path, { data: { ...data, quantity: 1.5 }, headers })).status()).toBe(400);
    expect((await alice.request.post(path, { data: { ...data, actor: 'bob' }, headers })).status()).toBe(400);
    const db = testDatabase();
    await db.connect();
    try {
      await db.query(`
        insert into market (id, category, question, closes_at, publication_state)
          values ('cutoff-check', 'ECONOMICS', 'Short cutoff check?', now() + interval '4 seconds', 'OPEN');
        insert into market_rule(market_id, evidence_source, rule_text)
          values ('cutoff-check', 'Fixture data', 'YES if the cutoff is enforced.');
        insert into credit_account(id) values ('collateral/cutoff-check');
      `);
      const first = await alice.request.post(path, { data, headers });
      expect(first.status()).toBe(200);
      const result = await first.json();
      expect(await (await alice.request.post(path, { data, headers })).json()).toEqual(result);
      expect((await alice.request.post(path, { data: { ...data, quantity: 2 }, headers })).status()).toBe(409);
      const bobPortfolio = await (await bob.request.get('/api/portfolio')).json();
      expect(bobPortfolio.orders.some((order: { marketId: string }) => order.marketId === 'cutoff-check')).toBe(false);
      expect((await bob.request.post(`${path}/${result.result}/cancel`, {
        headers: { ...await csrf(bob.request), ...key },
      })).status()).toBe(409);

      await expect.poll(async () =>
        (await (await alice.request.get('/api/markets/cutoff-check')).json()).market.status, { timeout: 10_000 })
        .toBe('CLOSED');
      expect((await alice.request.post(path, { data, headers: { ...headers, 'Idempotency-Key': 'too-late' } })).status()).toBe(409);
      await expect.poll(async () => {
        const response = await alice.request.get('/api/portfolio');
        return (await response.json()).reserved;
      }).toBe(0);
      const { rows } = await db.query("select status from trade_order where market_id = 'cutoff-check'");
      expect(rows).toEqual([{ status: 'CANCELLED' }]);
      const history = (await (await alice.request.get('/api/portfolio')).json()).closedOrders;
      expect(history[0]).toMatchObject({
        marketId: 'cutoff-check', sequence: result.result, status: 'CANCELLED', quantity: 1, filled: 0, cancelled: 1,
      });
      expect((await (await bob.request.get('/api/portfolio')).json()).closedOrders)
        .not.toContainEqual(expect.objectContaining({ marketId: 'cutoff-check' }));
    } finally { await db.end(); }
  } finally {
    await aliceSession.close();
    await bobSession.close();
  }
});

test('filters the four categories, displays rules, and pages private credit history', async ({ page }) => {
  const staffScripts: string[] = [];
  page.on('request', request => {
    if (request.resourceType() === 'script' && request.url().includes('/StaffRoutes-')) staffScripts.push(request.url());
  });
  await login(page, 'alice');
  await expect(page).toHaveTitle('Explore · Project Forecast');
  const catalogue = page.getByRole('region', { name: 'Market catalogue' });
  await expect(catalogue.getByRole('button').filter({ hasText: /fictional/i })).toHaveCount(4);
  await expect(catalogue.locator('.lead')).toHaveCount(1);
  const viewport = page.viewportSize()!;
  await page.evaluate(() => document.fonts.ready.then(() => undefined));
  for (const width of [320, 375, 390, 768, 1024, 1440, 1920]) {
    await page.setViewportSize({ width, height: width < 768 ? 780 : 900 });
    await assertReflow(page);
    await expect(catalogue.locator('.lead strong')).toBeInViewport({ ratio: 1 });
  }
  await page.setViewportSize(viewport);
  const theme = page.getByRole('button', { name: 'Dark theme' });
  await expect(theme).toHaveAttribute('aria-pressed', 'true');
  await catalogue.getByLabel('Sort open markets').selectOption('volume');
  const volumes = await catalogue.locator('.market-foot > span').allTextContents();
  const shares = volumes.map(text => Number(text.split(' ')[0]!.replaceAll(',', '')));
  expect(shares[0]).toBe(Math.max(...shares));
  await assertAccessible(page, 'dark market brief');
  await theme.click();
  await catalogue.getByRole('combobox', { name: 'Category' }).selectOption('ENTERTAINMENT');
  await expect(catalogue.locator('.event')).toHaveCount(1);
  await catalogue.getByRole('searchbox').fill('horizon');
  const award = catalogue.getByRole('button', { name: /Blue Horizon/i });
  await award.press('Enter');
  await expect(page).toHaveURL(/#market\/fictional-award$/);
  await expect(page).toHaveTitle('Market · Project Forecast');
  await page.goBack();
  await expect(catalogue.getByRole('searchbox')).toHaveValue('horizon');
  await expect(award).toBeFocused();
  await catalogue.getByRole('searchbox').fill('no matching fictional event');
  await expect(catalogue.locator('.event')).toHaveCount(0);
  await catalogue.getByRole('button', { name: 'Clear filters' }).press('Enter');
  await expect(catalogue.getByRole('searchbox')).toBeFocused();
  await expect(catalogue.getByRole('searchbox')).toHaveValue('');
  await expect(catalogue.getByLabel('Category')).toHaveValue('');
  await expect(catalogue.getByLabel('Sort open markets')).toHaveValue('close');
  expect(staffScripts).toEqual([]);
  await page.goForward();
  await page.getByRole('button', { name: '← All markets' }).press('Enter');
  await expect(award).toBeFocused();
  await award.press('Enter');
  await page.getByText('Market rules · Version 1', { exact: true }).click();
  await expect(page.getByText('Evidence source: Fictional Awards organiser results bulletin')).toBeVisible();
  await expect(page.getByText('No trades yet.')).toBeVisible();
  const tokens = await csrf(page.request);
  for (let i = 0; i < 26; i++) {
    const response = await page.request.post('/api/markets/fictional-award/pairs', {
      data: { operation: i % 2 === 0 ? 'MINT' : 'MERGE', quantity: 1 },
      headers: { ...tokens, 'Idempotency-Key': `page-history-${i}` },
    });
    expect(response.status()).toBe(200);
  }
  await page.getByRole('button', { name: 'Portfolio' }).click();
  await expect(page.getByRole('row').filter({ hasText: 'Starting credits' })).toHaveCount(0);
  await page.getByRole('button', { name: 'Older entries' }).click();
  await expect(page.getByRole('row').filter({ hasText: 'Starting credits' })).toContainText('+1,000');
  await page.getByRole('button', { name: 'Newer entries' }).click();
  await expect(page.getByRole('row').filter({ hasText: 'Starting credits' })).toHaveCount(0);
});

test('pages private activity across a multi-maker execution without repeating the boundary', async ({ browser }) => {
  test.setTimeout(90_000);
  const contexts = await Promise.all([browser.newContext(), browser.newContext()]);
  try {
    const [a, b] = await Promise.all(contexts.map(c => c.newPage()));
    await login(a!, 'alice');
    await login(b!, 'bob');
    const alice = a!.request;
    const bob = b!.request;
    const api = '/api/portfolio/activity';
    expect((await bob.get(api + '?before=1')).status()).toBe(400);
    const path = '/api/markets/fictional-index/';
    const headers = await csrf(alice);
    // Offer two separately backed shares. The taker has one command and two fills.
    expect((await alice.post(path + 'pairs', { headers: { ...headers, 'Idempotency-Key': 'history-pairs' },
      data: { operation: 'MINT', quantity: 2 } })).ok()).toBe(true);
    for (let i = 0; i < 2; i++) {
      expect((await alice.post(path + 'orders', { headers: { ...headers, 'Idempotency-Key': 'history-sell-' + i },
        data: { outcome: 'YES', side: 'SELL', price: 40, quantity: 1 } })).ok()).toBe(true);
    }
    const token = await csrf(bob);
    for (let i = 0; i < 25; i++) {
      expect((await bob.post(path + 'orders', { headers: { ...token, 'Idempotency-Key': 'history-buy-' + i },
        data: { outcome: 'YES', side: 'BUY', price: i ? 1 : 40, quantity: i ? 1 : 2 } })).ok()).toBe(true);
    }
    const first = await (await bob.get(api)).json();
    expect(first.entries).toHaveLength(25);
    expect(first.more).toBe(true);
    const boundary = first.entries[24];
    expect(boundary.kind).toBe('EXECUTION');
    const second = await (await bob.get(api + '?before=' + boundary.cursorId + '&maker=' + boundary.cursorMaker)).json();
    expect(second.entries[0]).toMatchObject({ cursorId: boundary.cursorId, kind: 'EXECUTION' });
    expect(second.entries[0].cursorMaker).not.toBe(boundary.cursorMaker);
    expect(second.entries[1]).toMatchObject({ cursorId: boundary.cursorId, kind: 'FILLED' });
    const own = await (await alice.get(api)).json();
    expect(own.entries.filter((row: {marketId: string}) => row.marketId === 'fictional-index'))
      .toEqual(Array(4).fill(expect.objectContaining({ side: 'SELL' })));
    for (const order of first.entries.slice(0, 24)) {
      expect((await bob.post(path + 'orders/' + order.sequence + '/cancel', {
        headers: { ...token, 'Idempotency-Key': 'history-cancel-' + order.sequence },
      })).ok()).toBe(true);
    }
  } finally { await Promise.all(contexts.map(c => c.close())); }
});

test('keeps watchlists, onboarding and update preferences personal across sign-ins', async ({ browser, request }) => {
  test.setTimeout(75_000);
  const owner = await browser.newContext({ viewport: { width: 320, height: 780 } });
  const other = await browser.newContext();
  const bob = await owner.newPage();
  const alice = await other.newPage();
  const preferences = '/api/portfolio/preferences';
  const watch = '/api/markets/fictional-final/watch';
  try {
    expect((await request.get(preferences)).status()).toBe(401);
    expect((await request.get('/api/portfolio/updates')).status()).toBe(401);
    await login(bob, 'bob');
    await login(alice, 'alice');
    const headers = await csrf(bob.request);
    expect((await bob.request.post(watch, { data: { saved: true } })).status()).toBe(403);
    expect((await bob.request.post(preferences, { headers, data: { showGuide: false } })).status()).toBe(400);
    expect((await bob.request.post('/api/markets/pilot-rehearsal-award/watch', {
      headers, data: { saved: true },
    })).status()).toBe(404);
    await bob.getByText('New here? Learn the basics').click();
    await expect(bob.getByText('Review first.')).toBeVisible();
    const example = bob.getByRole('group', { name: 'Try a result' });
    await expect(bob.getByText('+120', { exact: true })).toBeVisible();
    await example.getByRole('radio', { name: 'YES' }).press('ArrowRight');
    await expect(bob.getByText('-80', { exact: true })).toBeVisible();
    await example.getByRole('radio', { name: 'VOID' }).check();
    await expect(bob.getByText('+20', { exact: true })).toBeVisible();
    await assertAccessible(bob, 'practice example');
    await assertReflow(bob);
    await bob.getByRole('button', { name: market }).click();
    await bob.getByRole('button', { name: 'Add to watchlist' }).click();
    await expect(bob.getByRole('button', { name: 'Remove from watchlist' })).toBeVisible();
    await bob.getByText('Lists and alerts for this market').click();
    await bob.getByLabel('Custom watchlists').fill('Finals, Weekend');
    await bob.getByLabel('Ask movement').selectOption('1');
    await bob.getByLabel('Minimum credits').selectOption('4');
    await bob.getByLabel('Ask outcome').selectOption('YES');
    await bob.getByRole('combobox', { name: 'Direction', exact: true }).selectOption('Rise');
    await bob.getByLabel('Price target').selectOption('NO');
    await bob.getByRole('combobox', { name: 'Trigger', exact: true }).selectOption('Fall');
    await bob.getByLabel('Target credits').selectOption('42');
    await expect(bob.getByText('NO ask falls to or below 42 credits.')).toBeVisible();
    await bob.getByRole('button', { name: 'Save lists and alerts' }).click();
    await expect(bob.getByText('Lists and alerts saved.')).toBeVisible();
    await assertAccessible(bob, 'custom market rules');
    await assertReflow(bob);
    const path = '/api/markets/fictional-final/alerts';
    const target = { outcome: 'NO', direction: 'Fall', price: 42 };
    const rule = { listNames: 'Finals,Weekend', movement: 4, outcome: 'YES', direction: 'Rise', reminder: -1, muted: false, target };
    for (const invalid of [{ price: 0 }, { price: 100 }, { price: 1.5 }, { direction: 'Either' }, { outcome: 'Both' }]) {
      expect((await bob.request.post(path, { headers, data: { ...rule, target: { ...target, ...invalid } } })).status()).toBe(400);
    }
    expect((await bob.request.post(path, { data: rule })).status()).toBe(403);
    expect((await bob.request.post(path, { headers, data: { ...rule, movement: 100 } })).status()).toBe(400);
    expect((await bob.request.post(path, { headers, data: { ...rule, listNames: 'One,One' } })).status()).toBe(400);
    expect((await alice.request.post(path, { headers: await csrf(alice.request), data: rule })).status()).toBe(404);
    expect((await bob.request.post(watch, { headers, data: { saved: true } })).ok()).toBe(true);
    await bob.getByRole('button', { name: 'Updates' }).click();
    await expect(bob.getByRole('heading', { name: 'Recent updates' })).toBeVisible();
    await assertAccessible(bob, 'recent updates');
    await assertReflow(bob);
    await bob.getByRole('button', { name: 'Account', exact: true }).click();
    const balances = bob.getByRole('checkbox', { name: /Show the balance summary/ });
    await balances.uncheck();
    await expect(bob.getByText('Unsaved changes')).toBeVisible();
    await bob.getByRole('button', { name: 'Discard changes' }).click();
    await expect(balances).toBeChecked();
    await expect(bob.getByRole('button', { name: 'Save preferences' })).toBeDisabled();
    for (const label of ['Show the balance summary', 'Show the guide', 'Trade updates']) {
      await bob.getByRole('checkbox', { name: new RegExp(label) }).uncheck();
    }
    await bob.getByRole('button', { name: 'Save preferences' }).click();
    await expect(bob.getByText('Preferences saved.')).toBeVisible();
    await bob.getByText('New here? Learn the basics').click();
    await expect(example).toBeVisible();
    await assertAccessible(bob, 'account preferences');
    await assertReflow(bob);
    await bob.getByRole('button', { name: 'Sign out' }).click();
    await expect(bob.getByRole('heading', { name: 'Sign in' })).toBeVisible();
    await login(bob, 'bob');
    await bob.getByRole('button', { name: 'Filters', exact: true }).click();
    const filter = bob.getByRole('checkbox', { name: /Watchlist only/ });
    await expect(filter).toHaveAccessibleName(/Watchlist only \(1\)/);
    await expect(bob.getByTestId('available')).toHaveCount(0);
    await expect(bob.getByText('New here? Learn the basics')).toHaveCount(0);
    await filter.check();
    await bob.getByRole('button', { name: 'Weekend', exact: true }).click();
    await expect(bob.getByRole('button', { name: 'Weekend', exact: true })).toHaveAttribute('aria-pressed', 'true');
    expect((await (await bob.request.get(preferences)).json()).rules['fictional-final']).toEqual(rule);
    expect((await (await alice.request.get(preferences)).json()).rules).toEqual({});
    await expect(bob.locator('.event')).toHaveCount(1);
    await expect(alice.getByRole('checkbox', { name: /Watchlist only/ })).toHaveAccessibleName(/Watchlist only \(0\)/);
    await expect(alice.getByTestId('available')).toBeVisible();
    expect((await (await alice.request.get(preferences)).json()).watched).toEqual([]);
    await bob.getByRole('button', { name: market }).click();
    await bob.getByRole('button', { name: 'Remove from watchlist' }).click();
    await expect(bob.getByRole('button', { name: 'Add to watchlist' })).toBeVisible();
    const currentHeaders = await csrf(bob.request);
    expect((await bob.request.post(watch, { headers: currentHeaders, data: { saved: true } })).ok()).toBe(true);
    expect((await (await bob.request.get(preferences)).json()).rules['fictional-final']).toMatchObject({
      listNames: '', movement: -1, outcome: 'Both', direction: 'Either', target: null,
    });
    expect((await bob.request.post(watch, { headers: currentHeaders, data: { saved: false } })).ok()).toBe(true);
    await bob.getByRole('button', { name: '← All markets' }).press('Enter');
    await expect(bob.getByRole('heading', { name: 'Explore', exact: true })).toBeFocused();
    await expect(bob.getByText(/Your watchlist is empty/)).toBeVisible();
    await bob.getByRole('button', { name: 'Clear filters' }).press('Enter');
    await bob.getByRole('button', { name: 'Filters', exact: true }).click();
    await expect(filter).not.toBeChecked();
    await expect(filter).toHaveAccessibleName(/Watchlist only \(0\)/);
    await bob.getByRole('button', { name: 'Updates' }).click();
    await expect(bob.getByText('No updates to show.')).toBeVisible();
    await bob.getByRole('button', { name: 'Portfolio' }).click();
    await expect(bob.getByRole('heading', { name: 'Open orders' })).toBeVisible();
    await expect(bob.getByText('Total credits', { exact: true })).toHaveCount(0);
  } finally {
    await bob.request.post(preferences, { headers: await csrf(bob.request),
      data: { showBalances: true, showGuide: true, tradeUpdates: true, resolutionUpdates: true } });
    await Promise.all([owner.close(), other.close()]);
  }
});
