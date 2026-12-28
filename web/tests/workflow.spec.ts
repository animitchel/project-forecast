import { writeFile, unlink } from 'node:fs/promises';
import { join } from 'node:path';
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
  test.setTimeout(105_000);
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

    const queue = '/api/staff/discussions';
    const thread = '/api/discovery/discussion/falcons-27';
    expect((await trader.request.get(queue)).status()).toBe(403);
    expect((await author.request.get(queue)).status()).toBe(403);
    expect((await reviewer.request.get(thread)).status()).toBe(403);
    const commentHeaders = await csrf(trader.request);
    const comment = (body: string) => trader.request.post(thread, { headers: commentHeaders, data: { body } });
    expect((await comment('   ')).status()).toBe(400);
    expect((await comment('x'.repeat(401))).status()).toBe(400);
    const body = 'Their midfield looks strong.';
    expect((await comment(body)).status()).toBe(204);
    expect((await comment(body)).status()).toBe(204);
    const responses = await Promise.all(['Question A', 'Question B', 'Question C'].map(comment));
    expect(responses.map(r => r.status()).sort()).toEqual([204, 204, 409]);
    const posts = await (await trader.request.get(thread)).json();
    expect(posts).toHaveLength(3);
    const post = posts.find((p: { body: string }) => p.body === body);
    const decide = async (action: string) => reviewer.request.post(queue + '/' + post.id,
      { headers: await csrf(reviewer.request), data: { action } });
    expect((await decide('REMOVED')).status()).toBe(409);
    expect((await trader.request.post(queue + '/' + post.id,
      { headers: commentHeaders, data: { action: 'APPROVED' } })).status()).toBe(403);
    expect((await directLogin(deniedContext.request, 'alice')).ok()).toBeTruthy();
    const peerThread = async () => (await deniedContext.request.get(thread)).json();
    expect(await peerThread()).toEqual([]);
    const reviews = reviewer.getByRole('region', { name: 'Discussion review' });
    const item = reviews.getByRole('article').filter({ hasText: body });
    await item.getByRole('button', { name: 'Approve comment' }).click();
    await expect(item.getByRole('button', { name: 'Remove comment' })).toBeVisible();
    expect((await decide('DECLINED')).status()).toBe(409);
    const status = async () => (await (await trader.request.get(thread)).json())
      .find((p: { id: string }) => p.id === post.id).state;
    expect(await status()).toBe('APPROVED');
    expect(await peerThread()).toEqual([{ id: post.id, body, mine: false, state: 'APPROVED' }]);
    await item.getByRole('button', { name: 'Remove comment' }).click();
    await expect(item).toHaveCount(0);
    expect(await status()).toBe('REMOVED');
    expect(await peerThread()).toEqual([]);
    await reviews.getByRole('article').filter({ hasText: 'Question ' }).first()
      .getByRole('button', { name: 'Decline comment' }).click();
    await expect.poll(async () => (await (await trader.request.get(thread)).json())
      .some((c: { state: string }) => c.state === 'DECLINED')).toBeTruthy();
    const editorial = reviewer.getByRole('region', { name: 'News review' });
    const feedPath = '/api/discovery/news';
    const news = async () => (await trader.request.get(feedPath)).json();
    const newsEndpoint = '/api/staff/news';
    expect((await author.request.get(newsEndpoint)).status()).toBe(403);
    expect((await trader.request.get(newsEndpoint)).status()).toBe(403);
    const scan = async () => reviewer.request.post(newsEndpoint + '/scan', { headers: await csrf(reviewer.request) });
    const inspect = async () => (await reviewer.request.get(newsEndpoint)).json();
    const initial = await inspect();
    expect(initial.provider.status).toBe('Disabled');
    await expect(editorial.getByRole('region', { name: 'Editorial analytics' })).toBeVisible();
    expect(initial.health.status).toBe('Bundled example');
    expect(initial.stories).toHaveLength(1);
    const candidate = initial.stories[0];
    expect(candidate.state).toBe('PENDING');
    expect((await news()).updates).toEqual([]);
    await scan();
    expect((await inspect()).health.imported).toBe(0);
    const inbox = join(process.env.FORECAST_E2E_DIR!, 'incoming-news.json');
    const example = { publisher: 'CBN', date: '2026-12-01',
      headline: 'Synthetic NGX test item', summary: 'For rejection only.', url: 'https://www.cbn.gov.ng/test-only' };
    try {
      await writeFile(inbox, JSON.stringify([example, { ...example, url: 'https://example.org/test' }]));
      await scan();
      expect((await inspect()).health.status).toContain('Scan failed');
      expect((await inspect()).stories).toHaveLength(1);
      await writeFile(inbox, JSON.stringify([example, example]));
      await scan();
      expect((await inspect()).stories).toHaveLength(2);
      const testStory = editorial.getByRole('article').filter({ hasText: example.headline });
      await expect(testStory.getByLabel('Practice question')).toHaveValue('ngx-26', { timeout: 10000 });
      await expect(testStory.getByRole('checkbox')).toBeDisabled();
      await testStory.getByRole('button', { name: 'Decline report' }).click();
      await expect(testStory).toContainText('DECLINED');
    } finally { await unlink(inbox); }
    await trader.getByRole('button', { name: 'Markets', exact: true }).click();
    await trader.getByRole('link', { name: 'Nigeria', exact: true }).click();
    await trader.getByRole('button', { name: 'News', exact: true }).click();
    await trader.getByText(/Manage followed questions/).click();
    const followNews = trader.getByRole('checkbox', { name: /CBN cut/ });
    await followNews.click();
    await expect(followNews).toBeChecked();
    const story = editorial.getByRole('article').filter({ hasText: candidate.headline });
    await story.getByLabel('Why it matters').fill('Compare the decision with the previous rate.');
    await assertAccessible(trader, 'News alert preferences');
    const when = new Date(Date.now() + 8000);
    const local = new Date(when.getTime() - when.getTimezoneOffset() * 60000).toISOString().slice(0, 19);
    await story.getByLabel(/Publish at/).fill(local);
    await story.getByRole('button', { name: 'Approve publication' }).click();
    await expect(story).toContainText('SCHEDULED');
    expect((await news()).updates).toHaveLength(0);
    expect((await reviewer.request.post(newsEndpoint + '/' + candidate.id, {
      headers: await csrf(reviewer.request), data: { action: 'DECLINE' },
    })).status()).toBe(409);
    const report = trader.locator('.ng-report').filter({ hasText: candidate.headline });
    await expect(report.getByRole('button', { name: 'Mark as read' })).toBeVisible({ timeout: 16000 });
    expect((await news()).updates[0].unread).toBe(true);
    expect((await (await deniedContext.request.get(feedPath)).json()).updates[0].unread).toBe(false);
    await report.getByRole('button', { name: 'Mark as read' }).click();
    await expect.poll(async () => (await news()).updates[0].unread).toBe(false);
    await trader.reload();
    await trader.getByRole('button', { name: 'News', exact: true }).click();
    await expect(report).toBeVisible();
    await trader.getByRole('button', { name: 'Daily brief', exact: true }).click();
    const daily = trader.getByRole('region', { name: 'Daily brief' });
    await expect(daily.getByRole('article').first()).toContainText('Following');
    await expect(daily.getByRole('article').first()).toContainText('Interest rates');
    await trader.getByRole('button', { name: 'News', exact: true }).click();
    await expect(report).toBeVisible();
    await expect(report.getByRole('button', { name: 'Mark as read' })).toHaveCount(0);
    await trader.getByText(/Manage followed questions/).click();
    await followNews.click();
    await expect(followNews).not.toBeChecked();
    await followNews.click();
    await expect(followNews).toBeChecked();
    expect((await news()).updates[0].unread).toBe(false);
    await story.getByRole('button', { name: 'Withdraw report' }).click();
    await expect(story).toContainText('WITHDRAWN');
    await expect(report).toHaveCount(0, { timeout: 9000 });
    expect((await news()).updates).toEqual([]);
    const ownerNews = testDatabase(true);
    await ownerNews.connect();
    try {
      // Use exact database timestamps so the expiry check works even near UTC midnight.
      await ownerNews.query(`insert into news_candidate
        (origin,match_reason,event_id,publisher,url,source_date,source_time,headline,summary)
        values ('NewsAPI','Keywords · ngx','ngx-26','Punch','https://punchng.com/test-note',
        (now() at time zone 'UTC')::date,now()-interval '2 minutes','Synthetic urgent note','Test only')`);
      const urgent = editorial.getByRole('article').filter({ hasText: 'Synthetic urgent note' });
      await expect(urgent.getByLabel('Practice question')).toHaveValue('ngx-26', { timeout: 10000 });
      await urgent.getByLabel('Practice question').selectOption('mpc-309');
      await urgent.getByLabel('Why it matters').fill('Synthetic context.');
      await urgent.getByRole('checkbox').check();
      await urgent.getByRole('button', { name: 'Approve publication' }).click();
      await expect(urgent).toContainText('Breaking · LIVE');
      expect((await news()).updates[0]).toMatchObject({ eventId: 'mpc-309', unread: true, breaking: true });
      const urgentReport = trader.locator('.ng-report').filter({ hasText: 'Synthetic urgent note' });
      await expect(urgentReport.getByText('Breaking', { exact: true })).toBeVisible({ timeout: 10000 });
      await expect(editorial.locator('.editorial-metrics dd')).toHaveText(['3 / 3', '67%', /.+/, '—', '2 / 2', '1']);
      await ownerNews.query(`update news_decision set decided_at=now()-interval '62 minutes',
        publish_at=now()-interval '61 minutes' where report_id in
        (select id from news_candidate where headline='Synthetic urgent note') and step=1`);
      expect((await news()).updates[0].breaking).toBe(false);
      await ownerNews.query(`update news_decision set publish_at=now()-interval '1 minute' where report_id in
        (select id from news_candidate where headline='Synthetic urgent note') and step=1`);
      expect((await news()).updates[0].breaking).toBe(true);
      await ownerNews.query(`update news_candidate set source_time=now()-interval '25 hours'
        where headline='Synthetic urgent note'`);
      expect((await news()).updates[0].breaking).toBe(false);
      await expect(urgentReport.getByText('Breaking', { exact: true })).toHaveCount(0, { timeout: 10000 });
      await expect(urgentReport).toBeVisible();
      await urgent.getByRole('button', { name: 'Withdraw report' }).click();
      await expect(urgent).toContainText('WITHDRAWN');
      const unassigned = await ownerNews.query(`insert into news_candidate
        (origin,match_reason,publisher,url,source_date,headline,summary)
        values ('NewsAPI','No keywords','Punch','https://punchng.com/test-unmatched',
        current_date,'Unmatched fixture','Test only') returning id`);
      const decideNews = async (data: object) => reviewer.request.post(newsEndpoint + '/' + unassigned.rows[0].id,
        { headers: await csrf(reviewer.request), data });
      expect((await decideNews({ action: 'APPROVE', insight: 'No assignment' })).status()).toBe(409);
      expect((await decideNews({ action: 'APPROVE', insight: 'Too late', eventId: 'mpc-309', breaking: true,
        publishAt: new Date(Date.now() + 48 * 3600000).toISOString() })).status()).toBe(409);
      expect((await decideNews({ action: 'DECLINE' })).status()).toBe(204);
    } finally { await ownerNews.end(); }
    const db = testDatabase();
    await db.connect();
    try {
      expect((await db.query('select action,reviewer from news_decision where report_id=$1 order by step',
        [candidate.id])).rows).toEqual(['APPROVE', 'WITHDRAW'].map(action => ({ action, reviewer: 'market-reviewer' })));
      await expect(db.query('delete from news_decision')).rejects.toMatchObject({ code: '42501' });
      expect((await db.query('select action,reviewer from discovery_moderation where comment_id=$1 order by step',
        [post.id])).rows).toEqual(['APPROVED', 'REMOVED'].map(action => ({ action, reviewer: 'market-reviewer' })));
      await expect(db.query('delete from discovery_moderation')).rejects.toMatchObject({ code: '42501' });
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
