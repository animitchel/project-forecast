import { exposure } from '../src/exposure';
import type { Portfolio } from '../src/api';
import { expect, test } from '@playwright/test';
import type { Locator } from '@playwright/test';
import { assertAccessible, assertReflow, measureJourney } from './accessibility';
import { readFile, writeFile, rename, unlink } from 'node:fs/promises';
import { join } from 'node:path';
import { authCode, csrf, login, testDatabase } from './fixtures';

const market = 'browser-resolution-demo';
const question = 'Will the port gauge record 120 or more?';

test('resolves a challenged market and reconciles both browser portfolios', async ({ browser }) => {
  test.setTimeout(180_000);
  const db = testDatabase();
  await db.connect();
  const directory = process.env.FORECAST_E2E_DIR!;
  const clock = join(directory, 'clock');
  const contexts = await Promise.all(Array.from({ length: 4 }, () => browser.newContext()));
  const [alice, bob, resolver, reviewer] = await Promise.all(contexts.map(context => context.newPage()));
  async function advance(seconds: number) {
    await writeFile(clock + '.pending', String(seconds), { mode: 0o600 });
    await rename(clock + '.pending', clock);
  }
  try {
    expect((await alice!.request.get('/api/portfolio/settlements')).status()).toBe(401);
    await db.query(`
      insert into market (id, category, question, closes_at, publication_state)
        values ($1, 'ECONOMICS', $2, now() + interval '90 seconds', 'OPEN');
    `, [market, question]);
    await db.query("insert into market_rule(market_id, evidence_source, rule_text) values ($1, 'Port Gauge bulletin', 'YES at 120 or more.')", [market]);
    await db.query("insert into resolution_terms(market_id, fallback_source, evidence_deadline) values ($1, 'Mirror bulletin', now() + interval '1 hour')", [market]);
    await db.query("insert into credit_account(id) values ('collateral/' || $1)", [market]);

    await Promise.all([login(alice!, 'alice'), login(bob!, 'bob'), login(resolver!, 'resolver', await authCode('resolver')),
      login(reviewer!, 'resolution-reviewer', await authCode('resolution-reviewer'))]);
    expect((await resolver!.request.get('/api/portfolio/settlements')).status()).toBe(403);
    expect((await bob!.request.get('/api/portfolio/settlements?before=0')).status()).toBe(400);
    expect((await bob!.request.get('/api/portfolio/settlements?before=not-a-cursor')).status()).toBe(400);
    const initial = await Promise.all([alice!, bob!].map(async page =>
      (await (await page.request.get('/api/portfolio')).json()).available as number));
    for (const page of [alice!, bob!]) await page.getByRole('button', { name: question }).click();
    await expect(alice!.getByText('Evidence deadline', { exact: true })).toBeVisible();
    await alice!.getByRole('button', { name: 'Submit pair action' }).click();
    await expect(alice!.getByText('1 pair minted.')).toBeVisible();
    await alice!.getByRole('combobox', { name: 'Side', exact: true }).selectOption('SELL');
    await alice!.getByLabel('Price (credits)').fill('60');
    await alice!.getByRole('button', { name: 'Review order' }).click();
    await alice!.getByRole('button', { name: 'Place limit order' }).click();
    await expect(alice!.getByText(/Resting · 0 of 1 filled/)).toBeVisible();
    await bob!.getByRole('button', { name: 'Go to order ticket' }).press('Enter');
    await expect(bob!.getByRole('combobox', { name: 'Side', exact: true })).toBeFocused();
    await measureJourney(bob!, 'ticket', bob!.getByLabel('Price (credits)'));
    await bob!.getByLabel('Price (credits)').fill('70');
    await bob!.getByLabel('Quantity', { exact: true }).fill('2');
    const preview = bob!.getByRole('region', { name: 'Potential settlement' });
    await expect(preview.getByRole('row').filter({ hasText: 'YES wins' }).getByRole('cell')).toHaveText(['200', '+60']);
    await expect(preview.getByRole('row').filter({ hasText: 'YES loses' }).getByRole('cell')).toHaveText(['0', '-140']);
    await expect(preview.getByRole('row').filter({ hasText: 'VOID' }).getByRole('cell')).toHaveText(['100', '-40']);
    await expect(preview.getByText(/Partial fills reduce the quantity/)).toBeVisible();
    await assertAccessible(bob!, 'published settlement preview');
    await bob!.getByRole('combobox', { name: 'Outcome', exact: true }).selectOption('NO');
    await bob!.getByLabel('Price (credits)').fill('20');
    await expect(preview.getByRole('row').filter({ hasText: 'NO wins' }).getByRole('cell')).toHaveText(['200', '+160']);
    await expect(preview.getByRole('row').filter({ hasText: 'VOID' }).getByRole('cell')).toHaveText(['100', '+60']);
    await bob!.getByRole('combobox', { name: 'Outcome', exact: true }).selectOption('YES');
    await bob!.getByLabel('Price (credits)').fill('70');
    await bob!.getByRole('button', { name: 'Review order' }).click();
    await bob!.getByRole('button', { name: 'Place limit order' }).click();
    await expect(bob!.getByTestId('reserved')).toHaveText('70');
    const simulation = await bob!.context().newPage();
    await simulation.setViewportSize({ width: 320, height: 760 });
    const snapshot = async () => (await bob!.request.get('/api/portfolio')).json();
    const before: Portfolio = await snapshot();
    // Other positions in the shared browser fixture stay at their default VOID outcome.
    const otherPayouts = before.positions.filter(p => p.marketId !== market && !p.finalized
      && p.winningPayout !== null && p.voidPayout !== null)
      .reduce((sum, p) => sum + (BigInt(p.available) + BigInt(p.reserved)) * BigInt(p.voidPayout!), 0n);
    const gross = (payout: bigint) => 'Gross payout · ' + (otherPayouts + payout).toLocaleString('en') + ' virtual credits';
    const writes: string[] = [];
    simulation.on('request', r => { if (r.method() !== 'GET') writes.push(r.method()); });
    await simulation.goto('/#portfolio');
    const panel = simulation.getByRole('region', { name: 'Exposure and scenarios' });
    await expect(panel).toContainText('open buy order');
    const outcome = panel.getByRole('combobox', { name: question });
    await expect(outcome).toHaveValue('VOID');
    const total = panel.locator('.scenario-total');
    await expect(total).toContainText(gross(50n));
    await outcome.selectOption('YES');
    await expect(total).toContainText(gross(100n));
    await outcome.selectOption('NO');
    await expect(total).toContainText(gross(0n));
    await panel.getByRole('button', { name: 'Reset to VOID' }).press('Enter');
    await expect(outcome).toHaveValue('VOID');
    await assertAccessible(simulation, 'personal settlement simulation');
    await assertReflow(simulation);
    expect(await snapshot()).toEqual(before);
    expect(writes).toEqual([]);
    const risk = '/api/portfolio/risk';
    const library = risk + '/scenarios';
    const off = { marketPercent: 0, categoryPercent: 0, totalShares: 0 };
    const headers = await csrf(simulation.request);
    expect((await reviewer!.request.get(risk)).status()).toBe(403);
    expect((await simulation.request.post(risk, { data: off })).status()).toBe(403);
    for (const invalid of [{ marketPercent: 101 }, { categoryPercent: 0.5 }, { totalShares: -1 }]) {
      expect((await simulation.request.post(risk, { headers, data: { ...off, ...invalid } })).status()).toBe(400);
    }
    const rulePath = risk + '/rules';
    const custom = { scope: 'MARKET', subject: market, percentLimit: 0, notifyBreach: false, notifyRecovery: true };
    expect((await simulation.request.post(rulePath, { data: custom })).status()).toBe(403);
    expect((await reviewer!.request.post(rulePath, { headers: await csrf(reviewer!.request), data: custom })).status()).toBe(403);
    for (const invalid of [{ percentLimit: -1 }, { percentLimit: 1.5 }, { percentLimit: 101 },
      { scope: 'CATEGORY', subject: 'UNKNOWN' }, { scope: 'TOTAL' }, { subject: '' }, { notifyRecovery: null }]) {
      expect((await simulation.request.post(rulePath, { headers, data: { ...custom, ...invalid } })).status()).toBe(400);
    }
    expect((await simulation.request.post(rulePath, { headers, data: { ...custom, subject: 'not-published' } })).status()).toBe(404);
    const individual = panel.locator('.individual-limits');
    await individual.locator('summary').press('Enter');
    await individual.getByLabel('Apply rule to').selectOption('MARKET/' + market);
    await individual.getByLabel('Custom threshold').fill('0');
    await individual.getByLabel('Notify on breach').uncheck();
    await individual.getByRole('button', { name: 'Save rule' }).press('Enter');
    await expect(individual.locator('article')).toContainText('Limit off · Breach muted · Recovery on');
    await assertAccessible(simulation, 'individual market exposure rule');
    await assertReflow(simulation);
    const profiles = panel.locator('.risk-profiles');
    const profilePath = risk + '/profiles';
    expect((await reviewer!.request.get(profilePath)).status()).toBe(403);
    expect((await simulation.request.post(risk + '/batch', { data: {} })).status()).toBe(403);
    await profiles.locator('summary').press('Enter');
    await profiles.getByLabel('Profile name').fill('Before changes');
    await profiles.getByRole('button', { name: 'Save current profile' }).press('Enter');
    await expect(profiles.getByText('Profile saved.')).toBeVisible();
    await expect(profiles.getByText('Before changes')).toBeVisible();
    expect(await (await alice!.request.get(profilePath)).json()).toEqual([]);
    const originalLimits = await (await simulation.request.get(risk)).json();
    await profiles.getByRole('button', { name: /Earlier alerts/ }).press('Enter');
    await expect(profiles.locator('.limit-preview')).toContainText('Market 20%');
    await profiles.getByRole('button', { name: 'Cancel preview' }).press('Enter');
    await profiles.getByRole('button', { name: 'Preview suggestions' }).press('Enter');
    await expect(profiles.getByRole('heading', { name: /Review · Suggested/ })).toBeFocused();
    await profiles.getByRole('button', { name: 'Cancel preview' }).press('Enter');
    expect(await (await simulation.request.get(risk)).json()).toEqual(originalLimits);
    await profiles.getByRole('checkbox', { name: 'Category · Economics' }).check();
    await profiles.getByRole('checkbox', { name: 'Market · ' + question }).check();
    await profiles.getByLabel('Bulk threshold').fill('0');
    await assertReflow(simulation);
    await profiles.getByRole('button', { name: 'Preview bulk changes (2)' }).press('Enter');
    await expect(profiles.locator('.limit-preview')).toContainText('Economics');
    await assertAccessible(simulation, 'bulk threshold review');
    await profiles.getByRole('button', { name: 'Apply reviewed limits' }).click();
    await expect(individual.locator('article')).toHaveCount(2);
    const versions = panel.locator('.version-history');
    const versionPath = risk + '/versions';
    const batchPage = await (await simulation.request.get(versionPath)).json();
    const batchChange = batchPage.changes[0];
    expect(batchChange.action).toBe('BATCH');
    const restorePath = versionPath + '/' + batchChange.id + '/restore';
    const restoreInput = { side: 'before', head: batchPage.head, expected: batchChange.after };
    expect((await simulation.request.post(restorePath, { data: restoreInput })).status()).toBe(403);
    expect((await alice!.request.post(restorePath, {
      headers: await csrf(alice!.request), data: restoreInput,
    })).status()).toBe(404);
    await versions.locator(':scope > summary').press('Enter');
    const latest = versions.locator('article').first();
    await expect(latest).toContainText('Limits applied');
    await latest.locator('summary').press('Enter');
    await expect(latest).toContainText('ECONOMICS');
    await latest.getByRole('button', { name: 'Review previous settings' }).press('Enter');
    await expect(versions.getByRole('heading', { name: /Review rollback/ })).toBeFocused();
    await versions.getByRole('button', { name: 'Cancel rollback' }).press('Enter');
    expect(await (await simulation.request.get(versionPath)).json()).toEqual(batchPage);
    for (const count of [1, 2]) {
      await latest.getByRole('button', { name: 'Review previous settings' }).press('Enter');
      await versions.getByRole('button', { name: 'Confirm rollback' }).click();
      await expect(individual.locator('article')).toHaveCount(count);
      await expect(latest).toContainText('Restored settings from before version ' + (batchPage.head + count - 1));
    }
    expect((await simulation.request.post(restorePath, { headers, data: restoreInput })).status()).toBe(409);
    await versions.locator(':scope > summary').click();
    await profiles.getByRole('button', { name: 'Preview restore' }).click();
    await profiles.getByRole('button', { name: 'Apply reviewed limits' }).click();
    await expect(individual.locator('article')).toHaveCount(1);
    expect(await (await simulation.request.get(risk)).json()).toEqual(originalLimits);
    await profiles.locator('summary').click();
    await panel.getByText('Custom exposure limits').press('Enter');
    await panel.getByRole('spinbutton', { name: 'Total directional shares' }).fill('1');
    await panel.getByRole('button', { name: 'Save limits' }).click();
    await expect(panel.getByText('Exposure limits saved.')).toBeVisible();
    await expect(panel.locator('.risk-warning')).toContainText('limit 1');
    const replay = panel.locator('.profile-comparison');
    const comparePath = profilePath + '/comparison';
    const beforeCompare = await (await simulation.request.get(risk)).json();
    const requests = writes.length;
    await replay.locator(':scope > summary').press('Enter');
    await expect(replay.getByLabel('Profile B')).toHaveValue((await (await simulation.request.get(profilePath)).json())[0].id);
    await expect(replay.locator('.comparison-grid').last().locator('article').first()).toContainText('limit 1');
    await expect(replay.locator('.comparison-grid').last().locator('article').last()).toContainText('0 limits met');
    await replay.getByRole('button', { name: '30 days' }).press('Enter');
    await replay.getByLabel('Profile B').selectOption('current');
    await expect(replay.getByRole('button', { name: 'Download comparison CSV' })).toHaveCount(0);
    await replay.getByLabel('Profile B').selectOption({ label: 'Saved · Before changes' });
    const pendingReplay = simulation.waitForEvent('download');
    await replay.getByRole('button', { name: 'Download comparison CSV' }).click();
    const replayCsv = await readFile(await (await pendingReplay).path(), 'utf8');
    for (const value of ['Saved · Before changes', 'Partial', 'limit 1']) expect(replayCsv).toContain(value);
    await assertAccessible(simulation, 'historical profile comparison');
    await assertReflow(simulation);
    await simulation.route('**' + comparePath, route => route.fulfill({ status: 503, json: {} }));
    await replay.getByRole('button', { name: 'Refresh comparison' }).click();
    await expect(replay.getByRole('alert')).toBeVisible();
    await expect(replay.getByRole('button', { name: 'Download comparison CSV' })).toHaveCount(0);
    await simulation.unroute('**' + comparePath);
    await replay.getByRole('button', { name: 'Refresh comparison' }).click();
    await expect(replay.getByLabel('Profile A')).toBeVisible();
    await replay.locator(':scope > summary').click();
    expect(writes).toHaveLength(requests);
    expect(await (await simulation.request.get(risk)).json()).toEqual(beforeCompare);
    await profiles.locator('summary').click();
    await profiles.getByRole('button', { name: 'Update from current limits' }).press('Enter');
    await profiles.getByRole('button', { name: 'Confirm profile update' }).click();
    await expect(profiles.getByText('Profile updated.')).toBeVisible();
    await versions.locator(':scope > summary').press('Enter');
    await expect(latest).toContainText('Profile updated');
    await expect(latest).toContainText('Total · 0 shares → 1 share');
    await latest.getByRole('button', { name: 'Review previous settings' }).press('Enter');
    await assertAccessible(simulation, 'private profile rollback');
    await assertReflow(simulation);
    await versions.getByRole('button', { name: 'Confirm rollback' }).click();
    await expect(versions.getByText('Saved profile restored. Live limits unchanged.')).toBeVisible();
    expect(await (await simulation.request.get(risk)).json()).toEqual(beforeCompare);
    expect((await (await simulation.request.get(profilePath)).json())[0].limits).toEqual(originalLimits);
    await versions.locator(':scope > summary').click();
    await profiles.getByRole('button', { name: 'Delete profile' }).click();
    await profiles.getByRole('button', { name: 'Confirm profile deletion' }).click();
    await expect(profiles.getByText('Profile deleted.')).toBeVisible();
    const searchPath = versionPath + '/search';
    expect((await simulation.request.post(searchPath, { data: {} })).status()).toBe(403);
    expect((await reviewer!.request.post(searchPath, { headers: await csrf(reviewer!.request), data: {} })).status()).toBe(403);
    const unchanged = await (await simulation.request.get(versionPath)).json();
    await versions.locator(':scope > summary').press('Enter');
    const searchVersions = versions.getByRole('button', { name: 'Search versions' });
    const query = versions.getByRole('searchbox', { name: 'Search version history' });
    await query.fill('no such profile');
    await searchVersions.click();
    await expect(versions.getByText('No versions match these filters.')).toBeVisible();
    await query.fill('before CHANGES');
    await versions.getByLabel('History target').selectOption('profile');
    await versions.getByLabel('Change type').selectOption('DELETE');
    await searchVersions.press('Enter');
    await expect(versions.locator('article')).toHaveCount(1);
    await expect(latest).toContainText('Profile deleted');
    const annotationPath = versionPath + '/' + unchanged.changes[0].id + '/annotation';
    const initialAnnotation = unchanged.changes[0].annotation;
    expect((await simulation.request.post(annotationPath, { data: initialAnnotation })).status()).toBe(403);
    expect((await reviewer!.request.post(annotationPath, {
      headers: await csrf(reviewer!.request), data: initialAnnotation,
    })).status()).toBe(403);
    expect((await alice!.request.post(annotationPath, {
      headers: await csrf(alice!.request), data: initialAnnotation,
    })).status()).toBe(404);
    await latest.getByRole('button', { name: /^Bookmark version/ }).press('Enter');
    await expect(latest.getByRole('button', { name: /^Remove bookmark/ })).toBeVisible();
    expect((await simulation.request.post(annotationPath, { headers, data: initialAnnotation })).status()).toBe(409);
    await latest.getByRole('button', { name: 'Edit note and tags' }).press('Enter');
    await latest.getByLabel('Private note').fill('Private derby review');
    await latest.getByLabel('Custom tags').fill('Watch, league, WATCH');
    await assertAccessible(simulation, 'private version editor');
    await assertReflow(simulation);
    await latest.getByRole('button', { name: 'Save note and tags' }).click();
    await expect(latest).toContainText('Tags · watch · league');
    await versions.getByRole('button', { name: 'Clear filters' }).click();
    await versions.getByLabel('Bookmark status').selectOption('yes');
    await versions.getByLabel('Private notes').selectOption('yes');
    await versions.getByLabel('Filter by tags').fill('watch,missing');
    await versions.getByLabel('Tag matching').selectOption('all');
    await query.fill('DERBY REVIEW');
    await searchVersions.click();
    await expect(versions).toContainText('No versions match these filters.');
    await versions.getByLabel('Tag matching').selectOption('any');
    await searchVersions.click();
    await expect(latest).toContainText('Private derby review');
    const organiser = versions.locator('.version-library');
    const title = organiser.getByLabel('New filter or collection name');
    const libraryPath = versionPath + '/library';
    expect((await simulation.request.post(libraryPath, { data: { name: 'No token' } })).status()).toBe(403);
    expect((await reviewer!.request.get(libraryPath)).status()).toBe(403);
    await organiser.locator('summary').press('Enter');
    await title.fill('Derby archive');
    await organiser.getByRole('button', { name: 'Create collection' }).click();
    await expect(organiser).toContainText('Collection created.');
    await expect(organiser.getByLabel('Manage collection')).toContainText('Derby archive (0)');
    await latest.getByRole('checkbox', { name: /Select version/ }).check();
    await organiser.getByRole('button', { name: 'Add to collection' }).click();
    await expect(organiser.getByLabel('Manage collection')).toContainText('Derby archive (1)');
    await versions.getByLabel('Filter by collection').selectOption({ label: 'Derby archive' });
    await searchVersions.click();
    await expect(versions).toContainText('Collection · Derby archive');
    await title.fill('Review shortlist');
    await organiser.getByRole('button', { name: 'Save applied filter' }).click();
    await expect(organiser.getByRole('combobox', { name: 'Saved filter', exact: true })).toContainText('Review shortlist');
    await versions.getByRole('button', { name: 'Clear filters' }).click();
    await organiser.getByRole('button', { name: 'Apply saved filter' }).press('Enter');
    await expect(query).toHaveValue('DERBY REVIEW');
    await expect(versions).toContainText('Collection · Derby archive');
    await expect(versions.locator('article')).toHaveCount(1);
    await organiser.getByLabel('Bulk tags').fill('playoffs');
    for (const operation of ['Add tags', 'Remove tags']) {
      await latest.getByRole('checkbox', { name: /Select version/ }).check();
      await organiser.getByRole('button', { name: operation }).click();
      await expect(latest).toContainText('Private derby review');
      if (operation === 'Add tags') await expect(latest).toContainText('playoffs');
      else await expect(latest).not.toContainText('playoffs');
    }
    await assertAccessible(simulation, 'private risk history library');
    await assertReflow(simulation);
    const pendingReport = simulation.waitForEvent('download');
    await organiser.getByRole('button', { name: 'Download risk history CSV' }).click();
    const historyReport = await readFile(await (await pendingReport).path(), 'utf8');
    expect(historyReport).toContain('"Before changes","DELETE"');
    for (const excluded of ['DEFAULTS', 'Private derby review', 'league', 'Derby archive', 'Review shortlist']) {
      expect(historyReport).not.toContain(excluded);
    }
    await expect(organiser).toContainText('Exported 1 version.');
    for (const label of ['Delete saved filter', 'Delete collection']) {
      simulation.once('dialog', dialog => dialog.accept());
      await organiser.getByRole('button', { name: label }).click();
      await expect(organiser).toContainText(label === 'Delete collection' ? 'Deleted Derby archive.' : 'Deleted Review shortlist.');
    }
    await organiser.locator('summary').click();
    await latest.getByRole('button', { name: /as A$/ }).press('Enter');
    await versions.getByRole('button', { name: 'Clear filters' }).click();
    await expect(latest.getByRole('button', { name: /as B$/ })).toBeDisabled();
    await query.fill('');
    await versions.getByLabel('History target').selectOption('live');
    await versions.getByLabel('Change type').selectOption('DEFAULTS');
    await searchVersions.click();
    await expect(latest).toContainText('Defaults changed');
    await latest.getByRole('button', { name: /as B$/ }).click();
    const diff = versions.getByRole('region', { name: 'Version comparison' });
    await expect(diff).toContainText('Before deletion');
    await expect(diff).toContainText('Total directional shares');
    await diff.getByRole('button', { name: 'Swap A and B' }).click();
    const pendingDiff = simulation.waitForEvent('download');
    await diff.getByRole('button', { name: 'Download differences CSV' }).click();
    const differenceCsv = await readFile(await (await pendingDiff).path(), 'utf8');
    expect(differenceCsv).toContain('"Default","Total directional shares","1","0"');
    expect(differenceCsv).toContain('Before deletion');
    expect(differenceCsv).not.toContain('Private derby review');
    const beforeReplay = writes.length;
    const impact = diff.locator('details.profile-comparison');
    await impact.locator(':scope > summary').press('Enter');
    await impact.getByRole('button', { name: '30 days' }).press('Enter');
    await expect(impact).toContainText('A only · 1');
    await expect(impact).toContainText('B only · 0');
    await diff.getByRole('button', { name: 'Swap A and B' }).click();
    await expect(impact).toContainText('B only · 1');
    const downloadImpact = impact.getByRole('button', { name: 'Download version impact CSV' });
    const pendingImpact = simulation.waitForEvent('download');
    await downloadImpact.click();
    const impactCsv = await readFile(await (await pendingImpact).path(), 'utf8');
    expect(impactCsv).toMatch(/"A","Version [0-9]+ · Before changes · Before deletion/);
    expect(impactCsv).toMatch(/"B","Version [0-9]+ · Live limits · After change/);
    expect(impactCsv).toContain('"A only","Both","B only"');
    expect(impactCsv).toContain('limit 1');
    expect(impactCsv).not.toContain('Private derby review');
    await assertAccessible(simulation, 'risk version impact');
    await assertReflow(simulation);
    await simulation.route('**' + comparePath, route => route.fulfill({ status: 503, json: {} }));
    await impact.getByRole('button', { name: 'Refresh comparison' }).click();
    await expect(impact.getByRole('alert')).toBeVisible();
    await expect(downloadImpact).toHaveCount(0);
    await simulation.unroute('**' + comparePath);
    expect(writes).toHaveLength(beforeReplay);
    await impact.locator(':scope > summary').click();
    await assertAccessible(simulation, 'risk version differences');
    await assertReflow(simulation);
    await diff.getByRole('button', { name: 'Clear comparison' }).click();
    await expect(diff).toHaveCount(0);
    await versions.getByRole('button', { name: 'Clear filters' }).click();
    await expect(latest).toContainText('Profile deleted');
    await latest.getByRole('button', { name: /^Remove bookmark/ }).click();
    await expect(latest.getByRole('button', { name: /^Bookmark version/ })).toBeVisible();
    await expect(latest).toContainText('Private derby review');
    await latest.getByRole('button', { name: 'Edit note and tags' }).click();
    await latest.getByLabel('Private note').fill('');
    await latest.getByLabel('Custom tags').fill('');
    await latest.getByRole('button', { name: 'Save note and tags' }).click();
    await expect(latest.getByRole('button', { name: 'Edit note and tags' })).toBeVisible();
    await versions.locator(':scope > summary').click();
    unchanged.changes[0].annotation = { ...initialAnnotation, revision: 6 };
    expect(await (await simulation.request.get(versionPath)).json()).toEqual(unchanged);
    expect(await (await simulation.request.get(risk)).json()).toEqual(beforeCompare);
    await profiles.locator('summary').click();
    await expect(panel.locator('.diversity')).toContainText('effective markets');
    expect(await (await alice!.request.get(risk)).json()).toEqual({ ...off, rules: [] });
    await outcome.selectOption('YES');
    await panel.getByText('Saved scenarios', { exact: true }).press('Enter');
    await panel.getByLabel('Scenario name').fill('Port upside');
    await panel.getByRole('button', { name: 'Save scenario' }).click();
    await expect(panel.getByText('Scenario saved.')).toBeVisible();
    const [saved] = await (await simulation.request.get(library)).json();
    expect(saved.choices[market]).toBe('YES');
    expect(await (await alice!.request.get(library)).json()).toEqual([]);
    const duplicateScenario = { name: 'port UPSIDE', choices: saved.choices };
    expect((await simulation.request.post(library, { headers, data: duplicateScenario })).status()).toBe(409);
    expect((await simulation.request.post(library, { headers, data: { name: 'Unknown', choices: { other: 'YES' } } })).status()).toBe(409);
    expect((await simulation.request.post(library, { headers, data: { name: 'Bad', choices: { other: 'MAYBE' } } })).status()).toBe(400);
    expect((await alice!.request.post(library + '/' + saved.id + '/delete', { headers: await csrf(alice!.request) })).status()).toBe(404);
    await assertAccessible(simulation, 'exposure limits and named scenarios');
    await assertReflow(simulation);
    for (const endpoint of ['/history', '/report', '/breaches', '/breaches/analytics/7', '/profiles/comparison', '/versions']) {
      expect((await reviewer!.request.get(risk + endpoint)).status()).toBe(403);
    }
    await panel.getByText('Stress test and compare scenarios').press('Enter');
    await panel.getByRole('combobox', { name: 'Scenario A', exact: true }).selectOption(saved.id);
    await panel.getByRole('combobox', { name: 'Stress scope' }).selectOption('ECONOMICS');
    const comparison = panel.locator('.stress-test article').filter({ hasText: question });
    await expect(comparison).toContainText('Difference · -100 credits');
    await panel.getByRole('combobox', { name: 'Scenario B', exact: true }).selectOption('high');
    await expect(comparison).toContainText('Difference · 0 credits');
    await expect(outcome).toHaveValue('YES');
    await panel.getByText('Historical risk trends').press('Enter');
    await expect(panel.getByText(/Today is partial/)).toBeVisible();
    await panel.getByText('Portfolio risk report', { exact: true }).press('Enter');
    const pendingRisk = simulation.waitForEvent('download');
    await panel.getByRole('button', { name: 'Download risk CSV' }).click();
    const csv = await readFile(await (await pendingRisk).path(), 'utf8');
    for (const value of ['Port upside', question, 'Lowest payouts', 'Directional shares']) expect(csv).toContain(value);
    expect(csv).toContain('"MARKET","' + question + '","0","Off","On"');
    await assertAccessible(simulation, 'portfolio stress and risk history');
    await assertReflow(simulation);
    await simulation.reload();
    await expect(outcome).toHaveValue('VOID');
    await individual.locator('summary').click();
    await individual.getByRole('button', { name: 'Edit rule' }).click();
    await expect(individual.getByLabel('Notify on breach')).not.toBeChecked();
    await expect(individual.getByLabel('Custom threshold')).toHaveValue('0');
    await individual.getByRole('button', { name: 'Remove rule' }).click();
    await expect(individual.locator('article')).toHaveCount(0);
    await individual.locator('summary').click();
    await expect(panel.locator('.risk-warning')).toContainText('limit 1');
    await panel.getByText('Saved scenarios', { exact: true }).click();
    await panel.getByRole('button', { name: 'Load scenario' }).click();
    await expect(outcome).toHaveValue('YES');
    await expect(total).toContainText(gross(100n));
    await simulation.getByRole('button', { name: 'Updates', exact: true }).click();
    await expect(simulation.getByRole('link', { name: /Portfolio risk alerts/ })).toBeVisible();
    const breaches = risk + '/breaches';
    const [episode] = await (await simulation.request.get(breaches)).json();
    const ack = breaches + '/' + episode.id + '/breach/acknowledge';
    expect((await simulation.request.post(ack)).status()).toBe(403);
    expect((await alice!.request.post(ack, { headers: await csrf(alice!.request) })).status()).toBe(404);
    expect(await (await alice!.request.get(breaches)).json()).toEqual([]);
    await simulation.locator('.breach-history summary').press('Enter');
    await expect(simulation.locator('.breach-history')).toContainText('Active breach · Directional shares');
    await simulation.getByRole('link', { name: /Portfolio risk alerts/ }).click();
    const log = panel.locator('.breach-history');
    await log.locator('summary').press('Enter');
    await log.getByRole('button', { name: 'Acknowledge breach' }).press('Enter');
    await expect(log.locator('article')).toContainText('Breach acknowledged');
    await expect(panel.locator('.risk-warning')).toContainText('limit 1');
    await simulation.reload();
    await log.locator('summary').click();
    await expect(log.locator('article')).toContainText('Breach acknowledged');
    await expect(log.getByRole('button', { name: 'Acknowledge breach' })).toHaveCount(0);
    await panel.getByText('Custom exposure limits').click();
    await panel.getByRole('button', { name: 'Set defaults to zero' }).click();
    await panel.getByRole('button', { name: 'Save limits' }).click();
    await expect(panel.getByText('Exposure limits saved.')).toBeVisible();
    await expect(panel.locator('.risk-warning')).toBeEmpty();
    await expect(log.locator('article')).toContainText('Limit disabled');
    const atCurrent = { ...off, totalShares: Number(exposure(before.positions)!.total) };
    expect((await simulation.request.post(risk, { headers, data: atCurrent })).ok()).toBeTruthy();
    expect(await snapshot()).toEqual(before);
    await simulation.close();
    await advance(120);

    await resolver!.getByLabel('Evidence snapshot').fill('Port Gauge bulletin reports 123 at cutoff.');
    const search = resolver!.getByRole('searchbox', { name: 'Find a market' });
    await search.fill('unmatched synthetic question');
    await expect(resolver!.getByText('No markets match these filters.')).toBeVisible();
    await resolver!.getByRole('button', { name: 'Clear filters' }).click();
    await expect(resolver!.getByLabel('Evidence snapshot')).toHaveValue('Port Gauge bulletin reports 123 at cutoff.');
    await resolver!.getByLabel('Proposal rationale').fill('The recorded reading meets the threshold.');
    await assertAccessible(resolver!, 'resolver evidence proposal');
    await resolver!.getByRole('button', { name: 'Record proposal' }).click();
    await expect(resolver!.getByText('Proposal recorded.')).toBeVisible();
    await expect(bob!.getByText('Awaiting a published proposal.')).toBeVisible();
    expect((await resolver!.request.post(`/api/staff/resolutions/${market}/1/publish`, {
      headers: await csrf(resolver!.request),
    })).status()).toBe(403);
    async function notices() {
      const response = await bob!.request.get('/api/portfolio/updates');
      expect(response.ok()).toBe(true);
      return (await response.json() as { marketId: string; message: string }[])
        .filter(item => item.marketId === market).map(item => item.message);
    }
    expect(await notices()).not.toContain('Proposed · YES · v1');
    await reviewer!.getByRole('button', { name: 'Publish proposal' }).click();
    await expect.poll(notices).toContain('Proposed · YES · v1');
    await expect(bob!.getByText(/Challenge deadline/)).toBeVisible();
    await assertAccessible(bob!, 'trader challenge form');
    // Only intercept Alice's reads. Bob still challenges the real published version below.
    const resolutionPath = `**/api/markets/${market}/resolution`;
    const draft = alice!.getByLabel('Challenge reason');
    await draft.fill('Check version one.');
    const original = await (await alice!.request.get(`/api/markets/${market}/resolution`)).json();
    const replacement = { ...original.proposals[0], version: 2, outcome: 'NO', evidence: 'Corrected bulletin' };
    let eligible = true;
    await alice!.route(resolutionPath, route => route.fulfill({ json: {
      ...original, canChallenge: eligible, proposals: [replacement, ...original.proposals],
    } }));
    await expect(alice!.getByText(/Proposal changed to version 2/)).toBeVisible({ timeout: 12_000 });
    await expect(draft).toHaveCount(0);
    await alice!.getByRole('button', { name: 'Start challenge for version 2' }).press('Enter');
    await expect(draft).toBeFocused();
    await expect(draft).toHaveValue('');
    await draft.fill('New evidence.');
    eligible = false;
    await expect(draft).toHaveCount(0, { timeout: 12_000 });
    await alice!.unroute(resolutionPath);

    const participant = bob!;
    const connection = await participant.context().newCDPSession(participant);
    await connection.send('Network.enable');
    await connection.send('Network.emulateNetworkConditions', {
      offline: false, latency: 150, downloadThroughput: 48_000, uploadThroughput: 16_000, connectionType: 'cellular3g',
    });
    async function tabTo(target: Locator) {
      await expect(target).toBeVisible();
      for (let i = 0; i < 65 && !(await target.evaluate(el => el === document.activeElement)); i++)
        await participant.keyboard.press('Tab');
      await expect(target).toBeFocused();
      await expect(target).toBeInViewport();
      expect(await target.evaluate(el => el.matches(':focus-visible'))).toBe(true);
    }
    const widths = [360, 320];
    const reason = participant.getByLabel('Challenge reason');
    for (const width of widths) {
      await participant.setViewportSize({ width, height: 780 });
      await tabTo(participant.getByRole('group', { name: 'Outcome evidence' }));
      await expect(participant.getByText(/Challenge deadline/)).toBeVisible();
      await tabTo(reason);
      await assertReflow(participant);
      await participant.keyboard.type('Please verify the bulletin date.');
      await participant.route(resolutionPath, route => route.fulfill({ status: 503, json: {} }));
      const submit = participant.getByRole('button', { name: 'Submit challenge' });
      await expect(participant.getByText(/Submission is paused/)).toBeVisible({ timeout: 12_000 });
      await expect(submit).toBeDisabled();
      await expect(reason).toBeFocused();
      await expect(reason).toHaveValue('Please verify the bulletin date.');
      await participant.unroute(resolutionPath);
      await expect(submit).toBeEnabled({ timeout: 12_000 });
      await expect(reason).toBeFocused();
      await expect(reason).toHaveValue('Please verify the bulletin date.');
      if (width !== widths.at(-1)) await reason.clear();
    }
    await tabTo(participant.getByRole('button', { name: 'Submit challenge' }));
    await participant.keyboard.press('Enter');
    await expect(bob!.getByText('Your challenge: Awaiting decision')).toBeVisible();
    await advance(49 * 3600);
    expect((await reviewer!.request.post(`/api/staff/resolutions/${market}/1/finalize`, {
      headers: await csrf(reviewer!.request),
    })).status()).toBe(409);
    await reviewer!.getByRole('combobox', { name: 'Decision', exact: true }).selectOption('reject');
    await assertAccessible(reviewer!, 'resolution reviewer challenge decision');
    await reviewer!.getByLabel('Decision rationale').fill('The archived bulletin time matches the published rules.');
    await reviewer!.getByRole('button', { name: 'Record decision' }).click();
    await expect(participant.getByText(/Your challenge: Rejected.*archived bulletin time/)).toBeVisible({ timeout: 12_000 });
    await reviewer!.getByRole('button', { name: 'Approve final outcome' }).click();
    await expect(bob!.getByRole('heading', { name: 'Settled' })).toBeVisible();
    await expect(bob!.getByTestId('reserved')).toHaveText('0');
    const amount = new Intl.NumberFormat('en');
    await expect(bob!.getByTestId('available')).toHaveText(amount.format(initial[1]! + 40));
    await expect(alice!.getByTestId('available')).toHaveText(amount.format(initial[0]! - 40));
    await tabTo(participant.getByRole('button', { name: 'Portfolio' }));
    await participant.keyboard.press('Enter');
    await expect(bob!.getByRole('row').filter({ hasText: 'Settlement credit' })).toContainText('+100');
    await alice!.getByRole('button', { name: 'Portfolio' }).click();
    const winning = bob!.getByRole('region', { name: 'Settlement history' }).getByRole('row').filter({ hasText: question });
    const losing = alice!.getByRole('region', { name: 'Settlement history' }).getByRole('row').filter({ hasText: question });
    await expect(winning.getByRole('cell')).toHaveText([question, 'YES', 'YES · v1', '1', '100', '100', 'Redeemed', /UTC/]);
    await expect(losing.getByRole('cell')).toHaveText([question, 'NO', 'YES · v1', '1', '0', '0', 'Redeemed', /UTC/]);
    const receipt = participant.getByRole('region', { name: 'Settlement history' }).getByRole('region');
    await tabTo(participant.getByRole('button', { name: 'Receipts', exact: true }));
    await participant.keyboard.press('Enter');
    await expect(participant.getByRole('heading', { name: 'Settlement history' })).toBeFocused();
    await tabTo(receipt);
    for (const width of widths) {
      await participant.setViewportSize({ width, height: 780 });
      await assertReflow(participant);
      await expect(receipt).toBeFocused();
      await expect(winning.getByRole('cell').last()).toBeVisible();
      await expect(winning.getByRole('cell').nth(5)).toBeInViewport();
      await expect(winning.getByRole('cell').nth(5)).toHaveText('100');
    }
    await measureJourney(participant, 'receipt', winning.getByRole('cell').last());
    await assertAccessible(participant, 'mobile settlement receipts');
    for (const [page, net] of [[participant, '+40'], [alice!, '-40']] as const) {
      const { performance } = await (await page.request.get('/api/portfolio')).json();
      const total = performance.reduce((sum: bigint, item: { complete: boolean; net: number }) =>
        item.complete ? sum + BigInt(item.net) : sum, 0n);
      const formatted = total.toLocaleString('en', { signDisplay: 'exceptZero' });
      await expect(page.getByText('Realised net · ' + formatted + ' virtual credits')).toBeVisible();
      const result = page.getByRole('region', { name: 'Performance by market' }).getByRole('row').filter({ hasText: question });
      await expect(result.getByRole('cell')).toHaveText([question, net, 'Realised result']);
    }
    await connection.detach();
    await participant.setViewportSize({ width: 1280, height: 900 });
    await assertAccessible(bob!, 'settlement receipt history');
    expect(await notices()).toEqual(expect.arrayContaining([
      'Challenge rejected · v1', 'Final · YES · v1', 'Settlement · YES · 100 credits received',
    ]));
    await expect(bob!.getByRole('region', { name: 'Settlement history' }).getByRole('row')).toHaveCount(2);
    await expect(alice!.getByRole('region', { name: 'Settlement history' }).getByRole('row')).toHaveCount(2);
    const { rows } = await db.query(`
      select b.status, c.balance::int, count(r.item_id)::int as redeemed,
        coalesce(sum(j.amount), 0)::int as posted
      from settlement_batch b join credit_account c on c.id = 'collateral/' || b.market_id
      join settlement_item i on i.market_id = b.market_id join settlement_redemption r on r.item_id = i.id
      left join credit_journal j on j.settlement_item_id = i.id
      where b.market_id = $1 group by b.status, c.balance
    `, [market]);
    expect(rows).toEqual([{ status: 'SETTLED', balance: 0, redeemed: 2, posted: 100 }]);
    const history = await (await participant.request.get(risk + '/history')).json();
    expect(history.at(-1).directional).toBe(String(exposure((await snapshot()).positions)!.total));
    await participant.setViewportSize({ width: 320, height: 760 });
    await participant.getByText('Historical risk trends', { exact: true }).press('Enter');
    const changes = participant.locator('.risk-changes');
    await expect(changes).toBeVisible();
    const from = changes.getByLabel('From date');
    await from.selectOption({ index: history.length - 2 });
    await expect(changes.locator('article').filter({ hasText: question })).toContainText('YES 1 → None 0 · Change -1');
    await changes.getByRole('button', { name: 'By category' }).press('Enter');
    await expect(changes).toContainText('ECONOMICS');
    const pendingChanges = participant.waitForEvent('download');
    await changes.getByRole('button', { name: 'Download changes CSV' }).click();
    const changesFile = await readFile(await (await pendingChanges).path(), 'utf8');
    expect(changesFile).toContain('"' + history.at(-2).day + '","' + history.at(-1).day + '","Partial"');
    expect(changesFile).toContain('"' + question + '","YES","None","1","0","-1"');
    await assertReflow(participant);
    await assertAccessible(participant, 'exposure attribution');
    await participant.setViewportSize({ width: 1280, height: 900 });
    const recovery = participant.locator('.breach-history');
    await expect(recovery.locator('summary')).toContainText('1 recovery', { timeout: 15000 });
    await recovery.locator('summary').press('Enter');
    await recovery.getByRole('button', { name: 'Recoveries' }).click();
    await expect(recovery.locator('article')).toContainText('Recovered · Directional shares');
    await recovery.getByRole('button', { name: 'Acknowledge recovery' }).click();
    await expect(recovery.locator('article')).toContainText('Recovery acknowledged');
    await expect(recovery.locator('summary')).not.toContainText('1 recovery');
    const analytics = participant.locator('.breach-analytics');
    await analytics.locator('summary').press('Enter');
    await expect(analytics.locator('.stress-totals b')).toHaveText(['2', '0', '1']);
    await expect(analytics.locator('article')).toContainText('2 breaches');
    await analytics.getByRole('button', { name: '30 days' }).click();
    await expect(analytics.getByRole('slider')).toHaveAttribute('max', '29');
    await analytics.getByRole('slider').press('Home');
    await expect(analytics.getByRole('slider')).toHaveValue('0');
    const pendingAnalytics = participant.waitForEvent('download');
    await analytics.getByRole('button', { name: 'Download breach CSV' }).click();
    const reportCsv = await readFile(await (await pendingAnalytics).path(), 'utf8');
    expect(reportCsv).toContain('"Summary","All scopes","2","0","1","0","1"');
    expect(reportCsv.split('\r\n').filter(line => line.startsWith('"Day",'))).toHaveLength(30);
    await assertReflow(participant);
    await assertAccessible(participant, 'acknowledged exposure recovery');
    const analyticsPath = '**/api/portfolio/risk/breaches/analytics/30';
    await participant.route(analyticsPath, route => route.fulfill({ status: 503, json: {} }));
    await analytics.getByRole('button', { name: 'Refresh analytics' }).click();
    await expect(analytics.getByRole('alert')).toBeVisible();
    await expect(analytics.getByRole('button', { name: 'Download breach CSV' })).toHaveCount(0);
    await participant.unroute(analyticsPath);
    await analytics.getByRole('button', { name: 'Refresh analytics' }).click();
    await expect(analytics.locator('article')).toContainText('2 breaches');
    expect((await participant.request.post(risk, { headers: await csrf(participant.request), data: off })).ok()).toBeTruthy();
    const savedPanel = participant.locator('.scenario-library');
    await savedPanel.locator('summary').click();
    await expect(savedPanel.getByText(/Holdings changed/)).toBeVisible();
    await expect(savedPanel.getByRole('button', { name: 'Load scenario' })).toBeDisabled();
    await savedPanel.getByRole('button', { name: 'Delete scenario' }).click();
    await savedPanel.getByRole('button', { name: 'Confirm deletion' }).click();
    await expect(savedPanel.getByText('No saved scenarios yet.')).toBeVisible();
    expect(await (await participant.request.get(library)).json()).toEqual([]);
  } finally {
    await unlink(clock).catch(e => { if (e.code !== 'ENOENT') throw e; });
    await Promise.all(contexts.map(context => context.close()));
    await db.end();
  }
});
