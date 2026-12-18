import { expect, test } from '@playwright/test';
import type { Page } from '@playwright/test';
import type { MarketDetail, Portfolio } from '../src/api';
import { assertAccessible, assertReflow } from './accessibility';
import { csrf, login, testDatabase } from './fixtures';

const market = 'resolution-harbour';
const path = '/api/markets/' + market;

async function command(page: Page, endpoint: string, key: string, data?: unknown): Promise<number> {
  const response = await page.request.post(path + endpoint, {
    headers: { ...await csrf(page.request), 'Idempotency-Key': key }, data,
  });
  expect(response.status()).toBe(200);
  return (await response.json()).result;
}

async function portfolio(page: Page): Promise<Portfolio> {
  const response = await page.request.get('/api/portfolio');
  expect(response.ok()).toBe(true);
  return response.json();
}

test('synthetic liquidity: sweep two prices, release the remainder and unwind both outcomes', async ({ browser }) => {
  test.setTimeout(120_000);
  const maker = await browser.newContext();
  const taker = await browser.newContext({ hasTouch: true, isMobile: true, viewport: { width: 320, height: 780 } });
  const alice = await maker.newPage();
  const bob = await taker.newPage();
  const db = testDatabase();
  await db.connect();
  try {
    await Promise.all([login(alice, 'alice'), login(bob, 'bob')]);
    const startA = await portfolio(alice);
    const startB = await portfolio(bob);
    const book = async (): Promise<MarketDetail> => (await bob.request.get(path)).json();
    const order = (page: Page, key: string, side: 'BUY' | 'SELL', outcome: 'YES' | 'NO', price: number, quantity: number) =>
      command(page, '/orders', key, { side, outcome, price, quantity });
    const reconcile = async (collateral: number) => {
      const a = await portfolio(alice);
      const b = await portfolio(bob);
      const { rows } = await db.query(`
        with movements as (
          select debit_account as account, -amount as delta from credit_journal where market_id = $1
          union all select credit_account, amount from credit_journal where market_id = $1
        )
        select account, sum(delta)::int as delta from movements group by account
      `, [market]);
      const changes = Object.fromEntries(rows.map(row => [row.account, row.delta]));
      expect(changes['collateral/' + market]).toBe(collateral);
      expect(changes['available/alice']).toBe(a.available - startA.available);
      expect(changes['available/bob'] ?? 0).toBe(b.available - startB.available);
      expect(changes['reserved/bob'] ?? 0).toBe(b.reserved - startB.reserved);
      expect(changes['reserved/alice'] ?? 0).toBe(a.reserved - startA.reserved);
      expect(a.available + a.reserved + b.available + b.reserved + collateral)
        .toBe(startA.available + startA.reserved + startB.available + startB.reserved);
      for (const outcome of ['YES', 'NO']) {
        const total = [...a.positions, ...b.positions].filter(p => p.marketId === market && p.outcome === outcome)
          .reduce((sum, p) => sum + p.available + p.reserved, 0);
        expect(total * 100).toBe(collateral);
      }
    };

    // Touch emulation is a regression check. Physical device observations are recorded separately.
    const connection = await taker.newCDPSession(bob);
    await connection.send('Network.enable');
    await connection.send('Network.emulateNetworkConditions', {
      offline: false, latency: 150, downloadThroughput: 48_000, uploadThroughput: 16_000, connectionType: 'cellular3g',
    });
    const writes: string[] = [];
    bob.on('request', request => {
      const endpoint = new URL(request.url()).pathname;
      if (request.method() === 'POST' && endpoint.startsWith(path + '/orders')) writes.push(endpoint);
    });
    await bob.getByRole('button', { name: /Will the Harbour Gauge reach 120/ }).tap();
    await expect(bob.getByText('No resting orders.')).toBeVisible();
    const launch = bob.getByRole('button', { name: 'Go to order ticket' });
    await launch.tap();
    const bobSide = bob.getByRole('combobox', { name: 'Side', exact: true });
    await bobSide.selectOption('SELL');
    await expect(bob.getByRole('button', { name: /YES bid.*No bid/ })).toBeDisabled();
    await bobSide.selectOption('BUY');
    const price = bob.getByLabel('Price (credits)');
    await price.fill('60');
    await expect(bob.getByText(/No match at this limit/)).toBeVisible();
    await command(alice, '/pairs', 'inventory', { operation: 'MINT', quantity: 3 });
    // Add the more expensive offer first to distinguish price priority from arrival order.
    await order(alice, 'yes-high', 'SELL', 'YES', 59, 1);
    await order(alice, 'yes-low', 'SELL', 'YES', 54, 2);
    await order(alice, 'no-offer', 'SELL', 'NO', 47, 1);
    const bidYes = await order(bob, 'yes-bid', 'BUY', 'YES', 49, 1);
    const bidNo = await order(bob, 'no-bid', 'BUY', 'NO', 39, 1);
    await reconcile(300);
    expect((await book()).market).toMatchObject({ volume: 0, yesAsk: 54, noAsk: 47 });
    await alice.getByRole('button', { name: /Will the Harbour Gauge reach 120/ }).click();
    const side = alice.getByRole('combobox', { name: 'Side', exact: true });
    await side.selectOption('SELL');
    const quantity = alice.getByLabel('Quantity', { exact: true });
    await quantity.fill('2');
    await alice.getByRole('button', { name: /NO bid.*39/ }).press('Enter');
    await expect(side).toHaveValue('SELL');
    await expect(quantity).toHaveValue('2');
    await expect(alice.getByLabel('Price (credits)')).toBeFocused();
    await expect(alice.getByText(/1 of 2 could fill for 39 credits received/)).toBeVisible();
    await alice.getByRole('button', { name: 'Review order' }).click();
    await expect(alice.getByRole('button', { name: 'Place limit order' })).toBeEnabled();
    await alice.getByRole('button', { name: /YES bid.*49/ }).click();
    await expect(alice.getByRole('button', { name: 'Place limit order' })).toHaveCount(0);
    await expect(alice.getByText(/1 of 2 could fill for 49 credits received/)).toBeVisible();

    const best = bob.getByRole('button', { name: /YES ask.*54/ });
    await expect(best).toBeEnabled({ timeout: 10_000 });
    await best.tap();
    await expect(price).toHaveValue('54');
    await expect(price).toBeFocused();
    await price.fill('60');
    await bob.getByLabel('Quantity', { exact: true }).fill('4');
    await expect(bob.getByText(/3 of 4 could fill for 167 credits spent. 1 would wait/)).toBeVisible();
    await bob.getByRole('button', { name: 'Review order' }).tap();
    await expect(bob.getByRole('button', { name: 'Place limit order' })).toBeInViewport({ ratio: 1 });
    await bob.getByRole('button', { name: 'Close ticket' }).tap();
    await launch.tap();
    await expect(price).toHaveValue('60');
    await expect(bob.getByLabel('Quantity', { exact: true })).toHaveValue('4');
    await expect(bob.getByRole('button', { name: 'Place limit order' })).toHaveCount(0);
    await bob.getByRole('button', { name: 'Review order' }).tap();
    const phone = bob.viewportSize()!;
    await bob.setViewportSize({ width: 1280, height: 900 });
    await expect(launch).not.toHaveAttribute('aria-haspopup', 'dialog');
    await expect(bob.getByRole('button', { name: 'Review order' })).toBeEnabled();
    await expect(price).toHaveValue('60');
    await bob.setViewportSize(phone);
    await expect(launch).toHaveAttribute('aria-haspopup', 'dialog');
    await launch.tap();
    await expect(bob.getByLabel('Quantity', { exact: true })).toHaveValue('4');
    await bob.getByRole('button', { name: 'Review order' }).tap();
    expect(writes).toEqual([]);
    await expect(bob.getByText(/Reserve up to 240 credits/)).toBeVisible();
    // Simulate a disappearing book without mutating either trader's resting orders.
    const displayed = await book();
    await bob.route('**' + path, route => route.fulfill({ json: { ...displayed, levels: [] } }));
    const warning = bob.getByText('No immediate matches remain at your limit.');
    await expect(warning).toBeVisible({ timeout: 12_000 });
    await expect(price).toHaveValue('60');
    await expect(bob.getByLabel('Quantity', { exact: true })).toHaveValue('4');
    await expect(bob.getByText(/Reserve up to 240 credits/)).toBeVisible();
    await expect(bob.getByRole('button', { name: 'Place limit order' })).toBeEnabled();
    await assertReflow(bob);
    await bob.unroute('**' + path);
    await expect(warning).toHaveCount(0, { timeout: 12_000 });
    await expect(bob.getByText(/3 of 4 could fill for 167 credits spent/)).toBeVisible();
    await assertAccessible(bob, 'multi-level order review');
    await assertReflow(bob);
    const incoming = bob.waitForRequest(r => r.method() === 'POST' && r.url().endsWith(path + '/orders'));
    await bob.getByRole('button', { name: 'Place limit order' }).tap();
    await expect(bob.getByRole('status')).toContainText('Partially filled · 3 of 4 filled.');
    const sent = await incoming;
    const key = await sent.headerValue('Idempotency-Key');
    expect(key).toBeTruthy();
    const sequence = await command(bob, '/orders', key!, sent.postDataJSON());
    const filled = await portfolio(bob);
    expect(filled.orders.find(o => o.marketId === market && o.sequence === sequence)?.remaining).toBe(1);
    expect(filled.reserved - startB.reserved).toBe(148);
    expect(filled.available - startB.available).toBe(-315);
    const snapshot = await book();
    expect(snapshot.market.volume).toBe(3);
    const cursor = bob.getByRole('slider', { name: /Inspect YES fill/ });
    await expect(cursor).toHaveAttribute('aria-valuetext', /at 59 credits/);
    await cursor.press('ArrowLeft');
    await expect(cursor).toHaveAttribute('aria-valuetext', /at 54 credits/);
    expect(snapshot.prints.map(p => [p.price, p.quantity])).toEqual([[59, 1], [54, 2]]);
    await reconcile(300);

    await launch.tap();
    await bobSide.selectOption('SELL');
    await bob.getByRole('button', { name: /YES bid.*60/ }).click();
    await expect(price).toHaveValue('60');
    await expect(bob.getByText(/Self-trades are rejected/)).toBeVisible();
    await bob.getByRole('button', { name: 'Close ticket' }).tap();
    await bob.getByRole('button', { name: 'Portfolio', exact: true }).tap();
    await bob.getByRole('button', { name: /^Open orders/ }).tap();
    const cancel = bob.getByRole('button', { name: new RegExp('Cancel order: .*BUY YES, limit 60, order ' + sequence + ',') });
    await expect(cancel).toHaveAccessibleName(/release up to 60 credits$/);
    const release = '/orders/' + sequence + '/cancel';
    const cancellation = bob.waitForRequest(r => r.method() === 'POST' && r.url().endsWith(path + release));
    await cancel.tap();
    await expect(bob.getByRole('status')).toHaveText('1 unfilled share cancelled.');
    await expect(cancel).toHaveCount(0);
    expect(writes).toEqual([path + '/orders', path + release]);
    const releaseKey = await (await cancellation).headerValue('Idempotency-Key');
    expect(releaseKey).toBeTruthy();
    expect(await command(bob, release, releaseKey!)).toBe(1);
    const afterCancel = await portfolio(bob);
    expect(afterCancel.reserved - startB.reserved).toBe(88);
    expect(afterCancel.available - filled.available).toBe(60);
    await reconcile(300);
    await connection.detach();
    for (const id of [bidYes, bidNo]) {
      const endpoint = '/orders/' + id + '/cancel';
      expect(await command(bob, endpoint, 'release-' + id)).toBe(1);
      expect(await command(bob, endpoint, 'release-' + id)).toBe(1);
    }
    expect((await portfolio(bob)).reserved).toBe(startB.reserved);
    expect((await portfolio(bob)).available).toBe(startB.available - 167);
    await order(bob, 'take-no', 'BUY', 'NO', 47, 1);
    await order(bob, 'resell-yes', 'SELL', 'YES', 55, 3);
    await order(bob, 'resell-no', 'SELL', 'NO', 49, 1);
    await order(alice, 'recover-yes', 'BUY', 'YES', 55, 3);
    await order(alice, 'recover-no', 'BUY', 'NO', 49, 1);
    await command(alice, '/pairs', 'release-inventory', { operation: 'MERGE', quantity: 3 });
    await reconcile(0);
    expect((await book()).levels).toEqual([]);
    expect((await book()).market.volume).toBe(8);
    expect((await portfolio(alice)).available).toBe(startA.available);
    expect((await portfolio(bob)).available).toBe(startB.available);
    const result = await db.query("select balance::int as balance from credit_account where id = 'collateral/' || $1", [market]);
    expect(result.rows).toEqual([{ balance: 0 }]);
  } finally {
    await Promise.all([maker.close(), taker.close(), db.end()]);
  }
});
