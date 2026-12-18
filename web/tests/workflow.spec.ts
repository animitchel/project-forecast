import { expect, test } from '@playwright/test';
import { assertAccessible, assertReflow } from './accessibility';
import type { APIRequestContext } from '@playwright/test';
import { authCode, credentials, csrf, login, testDatabase } from './fixtures';

const question = 'Will the fictional harbour open by noon?';
const rules = 'YES if the fictional harbour notice records an opening at or before noon UTC. Otherwise NO.';
const source = 'Fictional Harbour Authority bulletin';

async function directLogin(request: APIRequestContext, username: string, code?: string) {
  return request.post('/api/session/login', {
    headers: await csrf(request),
    form: { username, password: await credentials(username), ...(code ? { code } : {}) },
  });
}

test('staff MFA and independent review govern publication and preserve the audit trail', async ({ browser }) => {
  test.setTimeout(75_000);
  const authorContext = await browser.newContext({ timezoneId: 'UTC' });
  const reviewerContext = await browser.newContext();
  const traderContext = await browser.newContext();
  const deniedContext = await browser.newContext();
  const author = await authorContext.newPage();
  const reviewer = await reviewerContext.newPage();
  const trader = await traderContext.newPage();
  try {
    expect((await directLogin(deniedContext.request, 'market-author')).status()).toBe(401);
    expect((await deniedContext.request.get('/api/staff/markets')).status()).toBe(401);

    const authorCode = await authCode('market-author');
    await login(author, 'market-author', authorCode);
    expect((await directLogin(deniedContext.request, 'market-author', authorCode)).status()).toBe(401);
    const staffModule = '**/assets/StaffRoutes-*.js';
    await reviewer.route(staffModule, route => route.abort());
    await login(reviewer, 'market-reviewer', await authCode('market-reviewer'));
    await expect(reviewer.getByRole('alert')).toContainText('Could not load the staff workspace');
    await expect(reviewer.getByRole('button', { name: 'Sign out' })).toBeVisible();
    await reviewer.unroute(staffModule);
    await reviewer.getByRole('button', { name: 'Reload workspace' }).click();
    await expect(reviewer.getByRole('heading', { name: 'Staff markets' })).toBeVisible();
    await expect(reviewer).toHaveTitle('Staff markets · Project Forecast');
    await login(trader, 'bob');
    expect((await author.request.get('/api/staff/pilot/reconciliation')).status()).toBe(403);
    expect((await trader.request.get('/api/staff/pilot/reconciliation')).status()).toBe(403);
    expect((await author.request.get('/api/staff/pilot/metrics')).status()).toBe(403);
    expect((await trader.request.get('/api/staff/pilot/metrics')).status()).toBe(403);
    expect((await author.request.get('/api/staff/pilot/incidents')).status()).toBe(403);
    expect((await trader.request.get('/api/staff/pilot/incidents')).status()).toBe(403);
    expect((await trader.request.get('/api/staff/markets')).status()).toBe(403);
    expect((await author.request.get('/api/portfolio')).status()).toBe(403);
    expect((await reviewer.request.post('/api/staff/markets', {
      data: {}, headers: await csrf(reviewer.request),
    })).status()).toBe(403);

    await author.getByText('Start from a synthetic scenario').click();
    for (const name of ['SPORTS', 'POLITICS', 'ENTERTAINMENT', 'ECONOMICS']) {
      await author.getByRole('button', { name: new RegExp(name + ' ·') }).click();
      await expect(author.getByLabel('Binary question')).toHaveValue(/^\[Synthetic\]/);
      await expect(author.getByLabel('Category')).toHaveValue(name);
      await expect(author.getByLabel('Market rules')).toHaveValue(/VOID/);
    }
    await author.getByText('Start from a synthetic scenario').click();
    await author.getByLabel('Binary question').fill(question);
    await author.getByRole('combobox', { name: 'Category' }).selectOption('ECONOMICS');
    await author.getByLabel('Cutoff (your local time)').fill(new Date(Date.now() + 3_600_000).toISOString().slice(0, 16));
    await author.getByLabel('Evidence source', { exact: true }).fill(source);
    await author.getByLabel('Fallback evidence source').fill('Fictional Mirror Bulletin');
    await author.getByLabel('Evidence deadline (your local time)').fill(new Date(Date.now() + 7_200_000).toISOString().slice(0, 16));
    await author.getByLabel('Market rules').fill(rules);
    await assertAccessible(author, 'market author form');
    await author.getByRole('button', { name: 'Create draft' }).click();
    await expect(author.getByRole('status')).toHaveText('Market draft created.');
    const board = await (await author.request.get('/api/staff/markets')).json();
    const id = board.markets.find((market: { question: string }) => market.question === question).id as string;
    const endpoint = `/api/staff/markets/${id}`;
    const traderEndpoint = `/api/markets/${id}`;
    const reviewToken = await csrf(reviewer.request);
    expect((await author.request.post(endpoint + '/review', { headers: await csrf(author.request) })).status()).toBe(403);
    expect((await reviewer.request.post(endpoint + '/open', { headers: reviewToken })).status()).toBe(409);
    expect((await trader.request.get(traderEndpoint)).status()).toBe(404);
    expect((await trader.request.post(traderEndpoint + '/pairs', {
      data: { operation: 'MINT', quantity: 1 },
      headers: { ...await csrf(trader.request), 'Idempotency-Key': 'unpublished-check' },
    })).status()).toBe(409);

    await reviewer.setViewportSize({ width: 320, height: 780 });
    const search = reviewer.getByRole('searchbox', { name: 'Find a market' });
    await search.fill(id);
    await expect(reviewer.getByRole('button', { name: 'Mark reviewed' })).toBeVisible({ timeout: 12_000 });
    await reviewer.getByLabel('Queue stage').selectOption('Draft');
    await assertReflow(reviewer);
    await reviewer.getByRole('button', { name: 'Mark reviewed' }).click();
    await expect(reviewer.getByRole('status')).toHaveText('Market reviewed.');
    await expect(reviewer.getByText('No markets match these filters.')).toBeVisible();
    await reviewer.getByRole('button', { name: 'Clear filters' }).press('Enter');
    await expect(search).toHaveValue('');
    await expect(search).toBeFocused();
    expect((await trader.request.get(traderEndpoint)).status()).toBe(404);
    expect((await author.request.post(endpoint + '/open', { headers: await csrf(author.request) })).status()).toBe(403);
    await reviewer.getByRole('button', { name: 'Open market' }).click();
    await expect(reviewer.getByRole('status')).toHaveText('Market opened.');
    await expect(reviewer.getByRole('list', { name: 'Publication history' }).getByRole('listitem')).toHaveCount(3);
    await assertAccessible(reviewer, 'market review history');
    await trader.getByRole('button', { name: question }).click();
    await trader.getByText('Market rules · Version 1').click();
    await expect(trader.getByText(rules, { exact: true })).toBeVisible();
    await trader.getByRole('button', { name: 'Submit pair action' }).click();
    await expect(trader.getByRole('status')).toHaveText('1 pair minted.');

    const db = testDatabase();
    await db.connect();
    try {
      const audit = await db.query(`
        select state, actor from staff_market_audit where market_id = $1
        order by case state when 'DRAFT' then 1 when 'REVIEWED' then 2 else 3 end
      `, [id]);
      expect(audit.rows).toEqual([
        { state: 'DRAFT', actor: 'market-author' }, { state: 'REVIEWED', actor: 'market-reviewer' },
        { state: 'OPEN', actor: 'market-reviewer' },
      ]);
      await expect(db.query("update market set question = 'Changed terms' where id = $1", [id])).rejects.toMatchObject({ code: '42501' });
      await expect(db.query("update market_rule set rule_text = 'Changed rule' where market_id = $1", [id])).rejects.toMatchObject({ code: '42501' });
      await expect(db.query('delete from staff_market_audit where market_id = $1', [id])).rejects.toMatchObject({ code: '42501' });
    } finally { await db.end(); }
    // The owner-level immutable triggers are still independently exercised.
    const owner = testDatabase(true);
    await owner.connect();
    try {
      await expect(owner.query("update market set question = 'Changed terms' where id = $1", [id])).rejects.toThrow('immutable');
      await expect(owner.query("update market_rule set rule_text = 'Changed rule' where market_id = $1", [id])).rejects.toThrow('append-only');
      await expect(owner.query('delete from staff_market_audit where market_id = $1', [id])).rejects.toThrow('append-only');
    } finally { await owner.end(); }
  } finally {
    await Promise.all([authorContext.close(), reviewerContext.close(), traderContext.close(), deniedContext.close()]);
  }
});
