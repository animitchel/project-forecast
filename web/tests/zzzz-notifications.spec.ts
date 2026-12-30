import { test, expect } from '@playwright/test';
import { csrf, login, testDatabase } from './fixtures';
import { assertAccessible, assertReflow } from './accessibility';

test('notifications survive sign-out, respect ownership and support persistent settings and dismissal', async ({ browser, request }) => {
  test.setTimeout(60_000);
  const owner = await browser.newContext({ viewport: { width: 320, height: 780 } });
  const other = await browser.newContext();
  const alice = await owner.newPage();
  const bob = await other.newPage();
  const db = testDatabase();
  await db.connect();
  const root = '/api/notifications';
  const watch = '/api/markets/notice-test/watch';
  try {
    expect((await request.get(root)).status()).toBe(401);
    await db.query(`
      insert into market (id, category, question, closes_at, publication_state)
        values ('notice-test','SPORTS','Notification fixture?',now()+interval '10 minutes','OPEN');
      insert into market_rule(market_id,evidence_source,rule_text) values ('notice-test','Fixture','Simulation');
      insert into credit_account(id) values ('collateral/notice-test');
    `);
    await login(alice, 'alice');
    await login(bob, 'bob');
    const headers = await csrf(alice.request);
    const settings = { movement: 3, reminder: 15, email: false, smart: true,
      quietStart: '21:30', quietEnd: '07:00', digestAt: '06:45' };
    expect((await alice.request.post(root + '/settings', { data: settings })).status()).toBe(403);
    expect((await alice.request.post(root + '/settings', { headers, data: { ...settings, email: true } })).status()).toBe(400);
    for (const invalid of [{ quietEnd: settings.quietStart }, { digestAt: '25:60' }, { quietStart: '' }]) {
      expect((await alice.request.post(root + '/settings', { headers, data: { ...settings, ...invalid } })).status()).toBe(400);
    }
    expect((await alice.request.post(root + '/device', { headers, data: { endpoint: 'http://localhost/' } })).status()).toBe(400);
    expect((await alice.request.post(watch, { headers, data: { saved: true } })).ok()).toBe(true);
    const layout = root + '/layout';
    const history = root + '/history?market=notice-test';
    expect((await request.get(root + '/report')).status()).toBe(401);
    expect((await request.get(history)).status()).toBe(401);
    expect((await alice.request.post(layout, { data: { panels: ['history'] } })).status()).toBe(403);
    for (const panels of [[], ['invalid'], ['cutoffs', 'cutoffs']]) {
      expect((await alice.request.post(layout, { headers, data: { panels } })).status()).toBe(400);
    }
    await alice.reload();
    await alice.getByRole('button', { name: 'Watchlist', exact: true }).click();
    const dashboard = alice.locator('.watch-dashboard');
    await dashboard.getByText('Customise dashboard').click();
    await dashboard.getByRole('checkbox', { name: 'Largest ask changes' }).uncheck();
    await dashboard.getByRole('button', { name: 'Move up Saved price history' }).click();
    await expect(dashboard.locator('.watch-columns h3')).toHaveText(['Saved price history', 'Upcoming cutoffs']);
    await dashboard.getByRole('button', { name: 'Save layout' }).click();
    await expect(dashboard.getByText('Dashboard layout saved.')).toBeVisible();
    await assertReflow(alice);
    await alice.getByRole('button', { name: 'Sign out' }).click();
    await expect(alice.getByRole('heading', { name: 'Sign in' })).toBeVisible();
    await expect.poll(async () => (await db.query("select count(*)::int as n from market_notification where market_id='notice-test'")).rows[0].n,
      { timeout: 12_000 }).toBe(1);
    await login(alice, 'alice');
    expect((await (await alice.request.get(history)).json()).length).toBeGreaterThan(0);
    expect((await (await alice.request.get(root + '/report')).json())['notice-test'].length).toBeGreaterThan(0);
    expect(await (await bob.request.get(root + '/report')).json()).not.toHaveProperty('notice-test');
    expect(await (await bob.request.get(history)).json()).toEqual([]);
    expect(await (await bob.request.get(layout)).json()).toEqual({ panels: ['movers', 'cutoffs', 'history'] });
    await alice.getByRole('button', { name: 'Watchlist', exact: true }).click();
    await expect(dashboard.locator('.watch-columns h3')).toHaveText(['Saved price history', 'Upcoming cutoffs']);
    await dashboard.getByText('Customise dashboard').click();
    await dashboard.getByRole('button', { name: 'Restore defaults' }).click();
    await dashboard.getByRole('button', { name: 'Save layout' }).click();
    await expect(dashboard.getByText('Dashboard layout saved.')).toBeVisible();
    await alice.getByRole('button', { name: 'Updates' }).click();
    const row = alice.locator('.alert-centre li').filter({ hasText: 'Notification fixture?' });
    await expect(row).toContainText('Closes soon');
    const inbox = async () => (await alice.request.get(root)).json();
    const id = (await inbox()).entries[0].id;
    expect((await (await bob.request.get(root)).json()).entries).toEqual([]);
    expect((await bob.request.post(root + '/actions', { headers: await csrf(bob.request),
      data: { action: 'dismiss', ids: [id] } })).status()).toBe(204);
    expect((await inbox()).entries[0].id).toBe(id);
    await alice.getByText('Notification preferences', { exact: true }).click();
    await alice.getByLabel('Ask change per update').selectOption('3');
    await alice.getByLabel('Closing reminder').selectOption('15');
    await alice.getByLabel('Smart scheduling').check();
    await alice.getByLabel('Quiet hours', { exact: true }).check();
    await alice.getByLabel('Quiet from').fill('07:00');
    await expect(alice.getByRole('button', { name: 'Save notification preferences' })).toBeDisabled();
    await alice.getByLabel('Quiet from').fill(settings.quietStart);
    await alice.getByLabel('Email frequency').selectOption('daily');
    await alice.getByLabel('Digest time').fill(settings.digestAt);
    await expect(alice.getByLabel('Email watchlist alerts')).toBeDisabled();
    await expect(alice.getByRole('button', { name: 'Enable push on this browser' })).toBeDisabled();
    await alice.getByRole('button', { name: 'Save notification preferences' }).click();
    await expect.poll(async () => (await inbox()).settings).toEqual(settings);
    await alice.getByText('Notification analytics', { exact: true }).click();
    await expect(alice.locator('.notification-stats')).toContainText('0 of 1 read');
    await assertAccessible(alice, 'persistent notification preferences');
    await assertReflow(alice);
    await row.getByRole('button', { name: 'Mark read' }).click();
    await expect(row.getByText('Mark unread')).toBeVisible();
    await expect(alice.locator('.notification-stats')).toContainText('1 of 1 read');
    await alice.reload();
    await expect(row.getByText('Mark unread')).toBeVisible();
    await alice.getByText('Notification preferences', { exact: true }).click();
    await expect(alice.getByLabel('Closing reminder')).toHaveValue('15');
    await expect(alice.getByLabel('Digest time')).toHaveValue(settings.digestAt);
    await expect(alice.getByLabel('Quiet from')).toHaveValue(settings.quietStart);
    await expect(alice.getByLabel('Smart scheduling')).toBeChecked();
    await row.getByRole('button', { name: 'Dismiss' }).click();
    await expect.poll(async () => (await inbox()).entries).toEqual([]);
    await alice.reload();
    await expect(alice.getByText('No alerts yet.', { exact: false })).toBeVisible();
    const pause = { marketId: 'notice-test', minutes: 15 };
    expect((await bob.request.post(root + '/snooze', { headers: await csrf(bob.request), data: pause })).status()).toBe(404);
    expect((await alice.request.post(root + '/snooze', { data: pause })).status()).toBe(403);
    expect((await alice.request.post(root + '/snooze', { headers: await csrf(alice.request),
      data: { ...pause, minutes: 16 } })).status()).toBe(400);
    await db.query(`
      insert into market_notification(trader_id,market_id,kinds,message,email_left,push_left,priority,email_state,email_attempts)
      values ('alice','notice-test','Prices,Targets','Significant movement',0,0,2,'Failed',3),
             ('alice','notice-test','Trades','More recent fill',0,0,0,'Off',0)
    `);
    await alice.reload();
    await expect(row).toHaveCount(1);
    await expect(row.getByText('Significant movement')).toBeVisible();
    await expect(row.getByText('More recent fill')).not.toBeVisible();
    const summary = alice.locator('.catch-up');
    await summary.locator('summary').press('Enter');
    await expect(summary).toContainText('2 unread');
    await expect(summary).toContainText('1 high priority');
    await expect(summary).toContainText('Significant movement');
    await summary.getByRole('button', { name: 'View 2 unread for Notification fixture?' }).click();
    await expect(alice.getByLabel('Show notifications')).toHaveValue('Unread');
    await alice.getByText(/Advanced filters/).click();
    await expect(alice.getByLabel('Alert market')).toHaveValue('notice-test');
    const search = alice.getByRole('searchbox', { name: 'Search notifications' });
    await search.fill('  fixture  MOVEMENT ');
    await alice.getByLabel('Show notifications').selectOption('Targets');
    await alice.getByLabel('Alert priority').selectOption('High');
    await alice.getByRole('combobox', { name: 'Time range', exact: true }).selectOption('Last 24 hours');
    await alice.getByLabel('Delivery status').selectOption('Needs attention');
    await expect(alice.getByText('1 of 2 alerts match')).toBeVisible();
    await expect(alice.getByRole('button', { name: 'Clear alerts' })).toHaveCount(0);
    await expect(summary).toContainText('2 unread');
    await assertAccessible(alice, 'catch-up and advanced filters');
    await assertReflow(alice);
    await alice.getByRole('button', { name: 'Mark matches as read' }).click();
    await expect(summary.locator('summary')).toContainText('1 unread');
    await row.getByRole('button', { name: 'Mark unread' }).click();
    await expect(summary.locator('summary')).toContainText('2 unread');
    await search.fill('absent');
    await expect(alice.getByText('No matching notifications.')).toBeVisible();
    await alice.getByRole('button', { name: 'Reset filters' }).click();
    await expect(search).toHaveValue('');
    await summary.locator('summary').click();
    await alice.getByLabel('Show notifications').selectOption('Targets');
    await expect(row.getByText(/Price target reached/)).toBeVisible();
    await expect(row.getByText('More alerts (1)')).toHaveCount(0);
    await alice.getByLabel('Show notifications').selectOption('All');
    await row.getByText('More alerts (1)').click();
    await expect(row.getByText('More recent fill')).toBeVisible();
    await alice.getByLabel('Inbox view').selectOption('time');
    await expect(row).toHaveCount(2);
    await expect(row.first()).toContainText('More recent fill');
    await alice.getByLabel('Inbox view').selectOption('priority');
    await row.getByText('Snooze market').click();
    await row.getByRole('button', { name: '15 minutes' }).click();
    await expect(alice.locator('.pause-info')).toContainText('Snoozed until');
    await alice.reload();
    await expect(alice.locator('.pause-info')).toContainText('Snoozed until');
    await expect(summary.locator('summary')).toContainText('All caught up');
    await alice.getByLabel('Show notifications').selectOption('Unread');
    await expect(row).toHaveCount(0);
    await alice.getByLabel('Show notifications').selectOption('Snoozed');
    await expect(row).toHaveCount(1);
    await alice.getByRole('button', { name: 'Resume now' }).click();
    await expect(row).toHaveCount(0);
    await alice.getByLabel('Show notifications').selectOption('All');
    await row.getByRole('button', { name: 'Mark group read' }).click();
    await expect(row).toContainText('2 alerts · 0 unread');
    const monitor = alice.locator('.delivery-log');
    await monitor.getByText(/Delivery monitor/).click();
    await monitor.locator('details summary').first().click();
    await expect(monitor.getByText(/Failed · 3 of 3 attempts/)).toBeVisible();
    await assertAccessible(alice, 'market groups and delivery monitoring');
    await assertReflow(alice);
    expect((await alice.request.post(watch, { headers: await csrf(alice.request), data: { saved: false } })).ok()).toBe(true);
    expect(await (await alice.request.get(history)).json()).toEqual([]);
    expect(await (await alice.request.get(root + '/report')).json()).not.toHaveProperty('notice-test');
    expect((await db.query("select count(*)::int as n from watch_observation where market_id='notice-test'")).rows[0].n).toBe(0);
  } finally {
    await Promise.all([owner.close(), other.close(), db.end()]);
  }
});
