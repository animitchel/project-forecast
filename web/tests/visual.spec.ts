import { readFile } from 'node:fs/promises';
import { expect, test } from '@playwright/test';
import type { Cookie, Page } from '@playwright/test';
import { assertAccessible, assertReflow } from './accessibility';
import { csrf, login, testDatabase } from './fixtures';

const widths = [320, 375, 390, 768, 1024, 1440, 1920];

// Keep both traders within the login budget even if the whole suite runs in one minute.
let cookies: Cookie[];
test.beforeAll(async ({ browser }) => {
  const page = await browser.newPage();
  try {
    await login(page, 'alice');
    cookies = await page.context().cookies();
  } finally {
    await page.close();
  }
});

async function openCatalogue(page: Page) {
  await page.context().addCookies(cookies);
  await page.goto('/');
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible();
}

async function resize(page: Page, width: number) {
  await page.setViewportSize({ width, height: width < 768 ? 780 : 1000 });
  await page.evaluate(() => document.fonts.ready.then(() => undefined));
  await assertReflow(page);
}

test('catalogue keeps its layout on hover, keyboard focus and theme changes', async ({ page }) => {
  test.setTimeout(120_000);
  await page.emulateMedia({ reducedMotion: 'reduce' });
  await openCatalogue(page);
  const lead = page.locator('.lead');
  const filters = page.locator('.filters');
  const theme = page.getByRole('button', { name: 'Dark theme' });
  const layout = () => lead.evaluate(element => {
    const box = element.getBoundingClientRect();
    return Array.from(element.querySelectorAll('.story-image, .story, .quotes, .quotes b'), part => {
      const rect = part.getBoundingClientRect();
      return [rect.x - box.x, rect.y - box.y, rect.width, rect.height];
    });
  });
  await expect(lead).toBeVisible();
  await lead.locator('img').evaluate((img: HTMLImageElement) => img.decode());
  for (const width of widths) {
    await resize(page, width);
    for (const family of ['Newsreader', 'DM Sans', 'Manrope']) {
      expect(await page.evaluate(name => Array.from(document.fonts)
        .some(font => font.family.replaceAll('"', '') === name && font.status === 'loaded'), family)).toBe(true);
    }
    // Compare pixels from this browser only. Never attach the page or log its contents.
    await page.mouse.move(0, 0);
    const initialDark = await filters.screenshot();
    for (const dark of [true, false]) {
      await expect(theme).toHaveAttribute('aria-pressed', String(dark));
      await page.mouse.move(0, 0);
      const resting = await layout();
      await lead.hover();
      expect(await layout(), 'Hover moved the lead at ' + width).toEqual(resting);
      await lead.focus();
      await expect(lead).toBeFocused();
      await expect(lead.locator('strong')).toBeInViewport({ ratio: 1 });
      await assertReflow(page);
      await theme.click();
      await page.mouse.move(0, 0);
      await expect(theme).toHaveAttribute('aria-pressed', String(!dark));
      expect(initialDark.equals(await filters.screenshot()), 'Filter pixels after theme change at ' + width).toBe(!dark);
    }
  }
});

test('participant views reflow in both themes without placing an order', async ({ page }) => {
  test.setTimeout(120_000);
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
  const theme = page.getByRole('button', { name: 'Dark theme' });
  for (const dark of [true, false]) {
    await expect(theme).toHaveAttribute('aria-pressed', String(dark));
    for (const width of widths) await resize(page, width);
    await theme.click();
  }
  await openCatalogue(page);
  const writes: string[] = [];
  page.on('request', request => {
    if (request.method() !== 'GET') writes.push(request.method());
  });
  const nav = page.getByRole('navigation', { name: 'Main navigation' });
  for (const dark of [true, false]) {
    if (!dark) await theme.click();
    await expect(theme).toHaveAttribute('aria-pressed', String(dark));
    for (const [view, ready] of [['Portfolio', '.orders'], ['Updates', 'main .card'], ['Account', '.choices'],
      ['Markets', '.lead']] as const) {
      await nav.getByRole('button', { name: view, exact: true }).click();
      await expect(page).toHaveTitle((view === 'Markets' ? 'Explore' : view) + ' · Project Forecast');
      await expect(page.locator(ready).first()).toBeVisible();
      for (const width of widths) {
        await resize(page, width);
        if (view === 'Account' && width === 375) {
          const dock = await nav.evaluate(element => element.getBoundingClientRect().top);
          for (const name of ['Save preferences', 'Discard changes']) {
            const button = page.getByRole('button', { name });
            await expect(button).toBeInViewport({ ratio: 1 });
            const bounds = await button.evaluate(element => element.getBoundingClientRect());
            expect(bounds.height).toBeGreaterThanOrEqual(44);
            expect(bounds.bottom).toBeLessThanOrEqual(dock);
          }
        }
      }
    }
    await page.getByRole('button', { name: /Will the Harbour Gauge reach 120/ }).click();
    const launch = page.getByRole('button', { name: 'Go to order ticket' });
    for (const width of widths) {
      await resize(page, width);
      if (width <= 768) {
        await expect(launch).toHaveAttribute('aria-haspopup', 'dialog');
        await launch.press('Enter');
        const sheet = page.getByRole('dialog', { name: 'Limit order' });
        await expect(sheet).toBeVisible();
        expect(await sheet.evaluate(el => el.scrollWidth <= el.clientWidth)).toBe(true);
        await page.keyboard.press('Escape');
        await expect(launch).toBeFocused();
      } else {
        await expect(page.getByRole('form', { name: 'Limit order' })).toBeVisible();
      }
    }
  }
  expect(writes).toEqual([]);
});

test('market loading, failure, empty and recovery states stay distinct', async ({ page }) => {
  test.setTimeout(60_000);
  let state: 'loading' | 'error' | 'empty' | 'live' = 'loading';
  let release!: () => void;
  const pending = new Promise<void>(resolve => { release = resolve; });
  await page.route('**/api/markets', async route => {
    if (state === 'loading') await pending;
    if (state === 'live') return route.continue();
    if (state === 'empty') return route.fulfill({ json: [] });
    return route.fulfill({ status: 503, json: {} });
  });
  await openCatalogue(page);
  const catalogue = page.getByRole('region', { name: 'Market catalogue' });
  const search = catalogue.getByRole('searchbox');
  try {
    await expect(catalogue.getByText('Loading markets…')).toBeVisible();
    await search.fill('harbour');
  } finally {
    state = 'error';
    release();
  }
  await expect(catalogue.getByRole('alert')).toContainText('Markets unavailable');
  await expect(catalogue.getByText('Loading markets…')).toHaveCount(0);
  await assertAccessible(page, 'initial market failure');
  state = 'empty';
  await expect(catalogue.getByText('No markets available')).toBeVisible({ timeout: 12_000 });
  await expect(catalogue.getByText('No matches')).toHaveCount(0);
  state = 'live';
  await expect(catalogue.locator('.lead')).toBeVisible({ timeout: 12_000 });
  await expect(search).toHaveValue('harbour');
  await expect(search).toBeFocused();
  await catalogue.locator('.lead').click();
  const ticket = page.getByRole('button', { name: 'Go to order ticket' });
  await expect(ticket).toBeEnabled();
  state = 'error';
  await expect(ticket).toBeDisabled({ timeout: 12_000 });
  await expect(page.getByRole('alert')).toContainText('Market information may be stale');
  state = 'live';
  await expect(ticket).toBeEnabled({ timeout: 12_000 });
});

test('a portfolio interruption clears review and never submits the draft on recovery', async ({ page }) => {
  test.setTimeout(60_000);
  const writes: string[] = [];
  page.on('request', request => {
    if (request.method() !== 'GET') writes.push(request.method());
  });
  await openCatalogue(page);
  await expect(page.getByTestId('available')).toBeVisible();
  await page.getByRole('button', { name: /Will the Harbour Gauge reach 120/ }).click();
  const price = page.getByLabel('Price (credits)');
  const review = page.getByRole('button', { name: 'Review order' });
  const place = page.getByRole('button', { name: 'Place limit order' });
  await price.fill('20');
  await price.press('Enter');
  await expect(page.getByRole('group', { name: 'Review your order' })).toBeFocused();
  await price.press('Enter');
  await expect(place).toBeEnabled();

  const preview = page.getByRole('region', { name: 'Pre-trade risk preview' });
  await expect(preview).toBeVisible();
  await price.fill('21');
  await expect(preview).toHaveCount(0);
  await price.fill('20');
  await price.press('Enter');
  await page.route('**/api/portfolio/risk', route => route.fulfill({ status: 503, json: {} }));
  await expect(preview).toContainText('Personal limits unavailable', { timeout: 12000 });
  await expect(place).toBeEnabled();
  await page.unroute('**/api/portfolio/risk');
  const portfolio = '**/api/portfolio';
  await page.route(portfolio, route => route.fulfill({ status: 503, json: {} }));
  await expect(page.getByRole('alert')).toContainText('Current portfolio unavailable', { timeout: 12_000 });
  await expect(page.getByTestId('available')).toHaveCount(0);
  await expect(place).toHaveCount(0);
  await expect(preview).toHaveCount(0);
  await expect(review).toBeDisabled();
  await expect(page.getByRole('button', { name: 'Submit pair action' })).toBeDisabled();
  await page.unroute(portfolio);
  await expect(review).toBeEnabled({ timeout: 12_000 });
  await expect(price).toHaveValue('20');
  await expect(page.getByTestId('available')).toBeVisible();

  await page.getByRole('button', { name: 'Portfolio', exact: true }).click();
  const shortcuts = page.getByRole('navigation', { name: 'Portfolio shortcuts' });
  await expect(shortcuts).toBeVisible();
  let status = 503;
  await page.route(portfolio, route => route.fulfill({ status, json: {} }));
  await expect(page.getByRole('alert')).toContainText('last loaded portfolio', { timeout: 12_000 });
  await expect(shortcuts).toBeVisible();
  await expect(page.locator('.exposure')).toHaveCount(0);
  status = 403;
  await expect(shortcuts).toHaveCount(0, { timeout: 12_000 });
  await expect(page.getByRole('alert')).toContainText('Current portfolio unavailable');
  await page.unroute(portfolio);
  await expect(shortcuts).toBeVisible({ timeout: 12_000 });
  expect(writes).toEqual([]);
});

test('an uncertain order keeps the same explicit retry across navigation', async ({ page }) => {
  await openCatalogue(page);
  let attempts = 0;
  let key: string | undefined;
  let sameKey = false;
  // Intercept every write in this context. Never place an order in a visual scenario.
  await page.route('**/api/**', route => {
    const request = route.request();
    if (request.method() === 'GET') return route.continue();
    if (!request.url().endsWith('/orders')) return route.abort();
    const current = request.headers()['idempotency-key'];
    if (++attempts === 1) key = current;
    else sameKey = Boolean(key) && current === key;
    return route.fulfill({ status: attempts === 1 ? 503 : 400, json: {} });
  });
  await page.getByRole('button', { name: /Will the Harbour Gauge reach 120/ }).click();
  await page.getByLabel('Price (credits)').fill('20');
  await page.getByRole('button', { name: 'Review order' }).click();
  await page.getByRole('button', { name: 'Place limit order' }).click();
  const retry = page.getByRole('button', { name: 'Retry same request' });
  await expect(retry).toBeVisible();
  await page.getByRole('button', { name: 'Portfolio', exact: true }).click();
  await expect(page.getByRole('navigation', { name: 'Portfolio shortcuts' })).toBeVisible();
  expect(attempts).toBe(1);
  await retry.click();
  await expect(page.getByRole('alert')).toContainText('Check the submitted fields');
  expect(attempts).toBe(2);
  expect(sameKey).toBe(true);
});

test('mobile watchlist shows observed changes only and resets after a failed read', async ({ page }) => {
  test.setTimeout(55_000);
  await page.setViewportSize({ width: 320, height: 780 });
  const market = {
    id: 'sample', question: 'Will the fictional cup finish tonight?', category: 'SPORTS',
    status: 'OPEN', automatic: true, volume: 0, yesAsk: 45, noAsk: null,
    closesAt: new Date(Date.now() + 3_600_000).toISOString(),
  };
  let failed = false;
  await page.route('**/api/markets', route => failed ? route.fulfill({ status: 503, json: {} })
    : route.fulfill({ json: [market, { ...market, id: 'other', question: 'Another market?' }] }));
  await page.route('**/api/portfolio/preferences', route => route.fulfill({ json: {
    watched: ['sample'], settings: { showBalances: true, showGuide: true, tradeUpdates: true, resolutionUpdates: true },
  } }));
  await openCatalogue(page);
  await page.getByRole('button', { name: 'Watchlist', exact: true }).click();
  await expect(page.locator('.event')).toHaveCount(1);
  await expect(page.locator('.movement')).toHaveCount(0);
  const overview = page.getByRole('region', { name: 'Your watchlist at a glance' });
  await expect(overview.locator('dd')).toHaveText(['1', '1', '0']);
  await expect(overview.locator('time')).toContainText('WAT');
  await expect(overview.locator('.panel-cutoffs a')).toHaveAttribute('href', '#market/sample');
  await expect(overview.getByRole('link', { name: 'Another market?' })).toHaveAttribute('href', '#market/other');
  await expect(page.locator('.countdown')).toContainText('Closes in');
  await expect(page.locator('.live-notice')).toContainText('Closes soon');
  await page.getByRole('button', { name: 'Dismiss notification' }).click();
  market.yesAsk = 48;
  market.volume = 2;
  await expect(page.locator('.movement')).toContainText('YES ask 45 → 48 · 2 shares traded', { timeout: 10_000 });
  await expect(overview.locator('dd')).toHaveText(['1', '1', '2']);
  await expect(overview.locator('.ask-trend').first()).toContainText('+3');
  await expect(overview.locator('.ask-trend').last()).toContainText('No ask');
  await assertAccessible(page, 'mobile watchlist dashboard');
  await assertReflow(page);
  await page.getByRole('button', { name: 'Updates' }).click();
  await expect(page.locator('.alert-centre li')).toHaveCount(2);
  await page.getByText('Alert settings · this tab').click();
  await page.getByLabel('Ask change per update').selectOption('5');
  await expect(page.locator('.catch-up a')).toHaveAttribute('href', '#market/sample');
  const entries = page.locator('.activity-stream li');
  await expect(entries).toHaveCount(2);
  await page.getByRole('checkbox', { name: 'Watchlist only' }).check();
  await expect(entries).toHaveCount(1);
  market.volume = 3;
  await expect(entries).toHaveCount(2, { timeout: 10_000 });
  await expect(entries.first()).toContainText('1 share traded');
  await expect(entries.last()).toContainText('YES ask 45 → 48');
  await assertReflow(page);
  await page.getByRole('button', { name: 'Watchlist', exact: true }).click();
  failed = true;
  await expect(page.getByRole('alert')).toContainText('Market information may be stale', { timeout: 10_000 });
  await expect(page.locator('.movement, .countdown')).toHaveCount(0);
  await expect(overview).toHaveCount(0);
  market.yesAsk = 51;
  failed = false;
  await expect(page.locator('.quotes')).toContainText('51', { timeout: 10_000 });
  await expect(overview.locator('dd')).toHaveText(['1', '1', '0']);
  await expect(overview.locator('.ask-trend')).toHaveCount(0);
  await expect(page.locator('.movement')).toHaveCount(0);
});

test('spotlight respects filters and saves only after confirmation', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 780 });
  const base = {
    category: 'SPORTS', automatic: true, volume: 0, yesAsk: null, noAsk: null,
    closesAt: '2100-01-01T00:00:00Z', status: 'OPEN',
  };
  await page.route('**/api/markets', route => route.fulfill({ json: [
    { ...base, id: 'east', question: 'East cup?' },
    { ...base, id: 'west', question: 'West cup?' },
    { ...base, id: 'past', question: 'Past cup?', status: 'CLOSED' },
  ] }));
  await page.route('**/api/portfolio/preferences', route => route.fulfill({ json: {
    watched: [], settings: { showBalances: true, showGuide: true, tradeUpdates: true, resolutionUpdates: true },
  } }));
  const writes: boolean[] = [];
  await page.route('**/api/markets/west/watch', route => {
    writes.push(route.request().postDataJSON().saved);
    return route.fulfill({ status: writes.length === 1 ? 503 : 204 });
  });
  await openCatalogue(page);
  const next = page.getByRole('button', { name: 'Next featured market' });
  const lead = page.locator('.lead');
  await expect(lead).toContainText('No offers yet');
  await expect(page.locator('.countdown')).toHaveCount(0);
  await next.press('Enter');
  await expect(next).toBeFocused();
  await expect(lead).toContainText('West cup?');
  await next.press('Enter');
  await expect(lead).toContainText('East cup?');
  await page.getByRole('button', { name: 'Previous featured market' }).click();
  await expect(lead).toContainText('West cup?');
  await expect(page.locator('.event')).toHaveCount(3);
  const save = page.locator('.spotlight .bookmark');
  await save.click();
  await expect(page.getByRole('alert')).toContainText('Reload preferences');
  await expect(save).toHaveAttribute('aria-pressed', 'false');
  await page.getByRole('button', { name: 'Reload preferences' }).click();
  await save.click();
  await expect(save).toHaveAttribute('aria-pressed', 'true');
  await page.getByRole('button', { name: 'Watchlist', exact: true }).click();
  await expect(next).toHaveCount(0);
  await expect(lead).toContainText('West cup?');
  await save.press('Enter');
  await expect(page.getByRole('searchbox')).toBeFocused();
  await expect(page.getByText('Your watchlist is empty')).toBeVisible();
  expect(writes).toEqual([true, true, false]);
});

test('personal topics reorder open markets and scores stay separate from trading', async ({ page }) => {
  test.setTimeout(60_000);
  const base = { automatic: true, status: 'OPEN', volume: 0, yesAsk: null, noAsk: null };
  await page.route('**/api/markets', route => route.fulfill({ json: [
    { ...base, id: 'fictional-award', question: 'Film award?', category: 'ENTERTAINMENT', closesAt: '2098-01-01T00:00:00Z' },
    { ...base, id: 'fictional-final', question: 'Cup final?', category: 'SPORTS', closesAt: '2099-01-01T00:00:00Z' },
  ] }));
  await page.route('**/api/portfolio/preferences', route => route.fulfill({ json: {
    watched: ['fictional-final'], settings: { showBalances: true, showGuide: false },
  } }));
  await openCatalogue(page);
  await resize(page, 320);
  const lead = page.locator('.lead');
  const personal = page.getByRole('button', { name: 'For you', exact: true });
  await expect(lead).toContainText('Film award?');
  await personal.press('Enter');
  await expect(lead).toContainText('On your watchlist');
  await expect(lead.locator('img')).toHaveAttribute('src', '/images/foxes.webp');
  await page.getByRole('button', { name: '+ Entertainment' }).click();
  await expect(lead).toContainText('Film award?');
  await assertReflow(page);
  await assertAccessible(page, 'selected topic');
  await page.getByRole('link', { name: 'Scores' }).click();
  await expect(page.locator('.scoreboard a')).toHaveCount(2);
  await expect(page.locator('.scoreboard button')).toHaveCount(0);
  await assertReflow(page);
  await page.getByRole('button', { name: 'Dark theme' }).click();
  await assertAccessible(page, 'light scorecards');
  await page.getByRole('button', { name: 'Markets', exact: true }).click();
  await personal.click();
  await expect(lead).toContainText('Film award?');
  await page.reload();
  await personal.click();
  await expect(lead).toContainText('On your watchlist');
});

test('Nigeria picks are private, final, time-bound and independent of trading', async ({ page, browser }) => {
  test.setTimeout(80_000);
  const db = testDatabase(true);
  await db.connect();
  const bob = await browser.newPage();
  const signals: string[] = [];
  page.on('websocket', socket => {
    if (socket.url().endsWith('/api/live')) socket.on('framereceived', frame => signals.push(String(frame.payload)));
  });
  try {
    // Keep this journey valid after the editorial dates have passed.
    await db.query("update discovery_event set cutoff=now()+interval '3 days', published_at=now()-interval '1 day' where id<>'falcons-27'");
    await db.query("update discovery_event set cutoff=now()-interval '1 hour' where id='ngx-26'");
    await resize(page, 320);
    await openCatalogue(page);
    const portfolio = await (await page.request.get('/api/portfolio')).json();
    await page.getByRole('link', { name: 'Nigeria' }).click();
    await expect(page.locator('.ng-story')).toHaveCount(6);
    await assertReflow(page);
    await assertAccessible(page, 'Nigeria on mobile');
    const news = page.getByRole('button', { name: 'News', exact: true });
    await page.route('**/practice-news.json', route => route.fulfill({ json: [
      { publisher: 'CAF', url: 'https://example.org/unreviewed' },
    ] }), { times: 1 });
    await news.click();
    await page.getByRole('button', { name: 'Retry news' }).click();
    await expect(page.locator('.ng-report')).toHaveCount(7);
    await assertReflow(page);
    await assertAccessible(page, 'Nigeria news');
    await page.getByLabel('Filter by topic').selectOption('Economics');
    await expect(page.locator('.ng-report')).toHaveCount(2);
    await page.getByRole('searchbox', { name: 'Search Nigeria' }).fill('reserve requirements');
    await expect(page.locator('.ng-report')).toHaveCount(1);
    await expect(page.getByRole('link', { name: /Read CBN source/ })).toHaveAttribute('href', /^https:\/\/www\.cbn\.gov\.ng\//);
    await page.getByRole('button', { name: /Will the CBN cut/ }).click();
    await expect(page.locator('.ng-story')).toHaveCount(1);
    await expect(page.locator('.ng-story')).toContainText('Will the CBN cut');
    await expect(page.locator('.ng-saved')).toHaveCount(0);
    await page.getByRole('button', { name: 'Daily brief', exact: true }).click();
    const brief = page.getByRole('region', { name: 'Daily brief' });
    await brief.getByRole('button', { name: 'Entertainment', exact: true }).click();
    const top = brief.getByRole('article').first();
    await expect(top).toContainText('Your topic');
    await expect(top).toContainText('Grammys 2027');
    await expect(top.getByRole('link')).toHaveCount(1);
    await expect(top.getByRole('link')).toHaveAttribute('href', /^https:\/\/www\.grammy\.com\//);
    await top.getByText('Report and context').click();
    await expect(top.getByText('Why it matters')).toBeVisible();
    await assertReflow(page);
    await assertAccessible(page, 'Personalised briefing');
    await top.getByRole('button', { name: /Will Asake/ }).click();
    await expect(page.locator('.ng-story')).toHaveCount(1);
    await expect(page.locator('.ng-story')).toContainText('Will Asake');
    await expect(page.locator('.ng-saved')).toHaveCount(0);
    const performanceTab = page.getByRole('button', { name: 'Performance', exact: true });
    const awards = page.getByRole('region', { name: 'Achievements' });
    await performanceTab.click();
    await expect(awards).toContainText('0 of 6 badges');
    await expect(awards.getByText(/Locked/)).toHaveCount(6);
    await assertAccessible(page, 'Empty achievements');
    await page.getByRole('button', { name: 'New markets' }).click();
    await expect(page.locator('.ng-story')).toHaveCount(6);
    await page.getByLabel('Filter by topic').selectOption('Entertainment');
    await expect(page.locator('.ng-story')).toHaveCount(2);
    await page.getByRole('searchbox', { name: 'Search Nigeria' }).fill('Ayra');
    await expect(page.locator('.ng-story')).toHaveCount(1);
    await expect(page.locator('.ng-source')).toHaveAttribute('href', /^https:\/\/www\.grammy\.com\//);
    await page.getByRole('button', { name: 'Closing soon' }).click();
    await expect(page.locator('.ng-story')).toHaveCount(6);
    await page.getByRole('button', { name: /Daily challenge/ }).click();
    await expect(page.locator('.ng-progress strong')).toHaveText(/^0 of 3 · (?:[01]\d|2[0-3]):[0-5]\d:[0-5]\d left$/);
    const first = page.locator('.ng-story').first();
    await expect(first.getByRole('button', { name: 'Share card' })).toHaveCount(0);
    await first.getByRole('button', { name: 'Yes', exact: true }).click();
    await first.getByRole('button', { name: 'Cancel' }).click();
    await expect(page.locator('.ng-saved')).toHaveCount(0);
    await first.getByRole('button', { name: 'No', exact: true }).click();
    await first.getByRole('button', { name: 'Confirm No' }).click();
    await expect(first).toContainText('You picked No');
    await expect(page.getByRole('status').filter({ hasText: 'Badge earned' })).toContainText('First call. New title · Rookie');
    await expect.poll(() => signals).toContain('practice');
    await expect(page.locator('.ng-goal')).toContainText('1 / 3');
    await first.getByRole('button', { name: 'Share card' }).click();
    const dialog = page.getByRole('dialog');
    await expect(dialog.getByRole('img')).toHaveAccessibleName(/Super Eagles.*pick is NO/);
    await assertAccessible(page, 'Practice card');
    const download = page.waitForEvent('download');
    await dialog.getByRole('button', { name: 'Download PNG' }).click();
    const png = await download;
    expect(png.suggestedFilename()).toBe('practice-pick.png');
    const bytes = await (await import('node:fs/promises')).readFile(await png.path());
    expect(bytes.subarray(1, 4).toString()).toBe('PNG');
    expect([bytes.readUInt32BE(16), bytes.readUInt32BE(20)]).toEqual([1200, 720]);
    await page.keyboard.press('Escape');
    await first.getByRole('button', { name: 'Discuss' }).click();
    await dialog.getByLabel('Comment', { exact: true }).fill('How strong is the group?');
    await dialog.getByRole('button', { name: 'Submit for review' }).click();
    await expect(dialog.getByText('You · pending')).toBeVisible();
    await assertAccessible(page, 'Practice discussion');
    await dialog.getByRole('button', { name: 'Close' }).click();
    const headers = await csrf(page.request);
    const send = (path: string, value: boolean) => page.request.post('/api/discovery/' + path, { headers, data: { value } });
    expect((await send('pick/afcon-27', false)).status()).toBe(204);
    expect((await send('pick/afcon-27', true)).status()).toBe(409);
    expect((await send('pick/ngx-26', false)).status()).toBe(409);
    expect((await send('pick/falcons-27', false)).status()).toBe(409);
    expect((await send('pick/fictional-index', true)).status()).toBe(409);
    expect((await page.request.post('/api/discovery/visibility', { data: { value: true } })).status()).toBe(403);
    await page.getByRole('button', { name: 'Trending in Nigeria' }).click();
    await expect(page.locator('.ng-story')).toHaveCount(1);
    await page.getByRole('button', { name: 'Biggest movers' }).click();
    await expect(first).toContainText('+1 vs prior 24h');
    await page.getByRole('button', { name: 'Dark theme' }).click();
    await resize(page, 1280);
    await assertAccessible(page, 'Nigeria light');
    await page.getByRole('button', { name: 'Following', exact: true }).click();
    await login(bob, 'bob');
    const follow = async () => bob.request.post('/api/discovery/follow/alice',
      { headers: await csrf(bob.request), data: { value: true } });
    expect((await follow()).status()).toBe(404);
    await page.getByRole('button', { name: 'Join the circle' }).click();
    await expect(page.getByRole('button', { name: 'Leave the circle' })).toBeVisible();
    expect((await follow()).status()).toBe(204);
    const other = async () => (await (await bob.request.get('/api/discovery')).json()).events
      .find((entry: { id: string }) => entry.id === 'afcon-27');
    expect(await other()).toMatchObject({ following: 1, answer: null, pickedAt: null, total: 1 });
    expect((await send('visibility', false)).status()).toBe(204);
    expect(await other()).toMatchObject({ following: 0, answer: null });
    expect((await page.request.get('/api/markets/afcon-27')).status()).toBe(404);
    expect(await (await bob.request.get('/api/discovery/discussion/afcon-27')).json()).toEqual([]);
    const directory = async () => (await (await bob.request.get('/api/discovery/profiles')).json())
      .filter((entry: { mine: boolean }) => !entry.mine);
    await page.getByRole('button', { name: 'Profiles', exact: true }).click();
    await page.getByLabel('Profile symbol').selectOption('Target');
    await page.getByLabel('Favourite topic').selectOption('Politics');
    await page.getByRole('button', { name: 'Save profile' }).click();
    await expect(page.getByText('Profile saved.')).toBeVisible();
    expect(await directory()).toEqual([]);
    await page.getByRole('button', { name: 'List my profile' }).click();
    await expect(page.getByRole('button', { name: 'Hide profile' })).toBeVisible();
    expect(await directory()).toEqual([{ name: 'alice', symbol: 'Target', topic: 'Politics', listed: true, mine: false }]);
    await page.getByRole('button', { name: 'Hide profile' }).click();
    await expect(page.getByRole('button', { name: 'List my profile' })).toBeVisible();
    expect((await page.request.post('/api/discovery/profiles', {
      headers, data: { symbol: 'Cup', topic: 'Sports', listed: null },
    })).status()).toBe(204);
    expect(await directory()).toEqual([]);
    await assertAccessible(page, 'Participant directory');
    const rankings = async () => (await (await bob.request.get('/api/discovery')).json()).performance;
    await resize(page, 320);
    await performanceTab.click();
    await expect(awards).toContainText('1 of 6 badges');
    await expect(awards.getByText(/Earned/)).toHaveCount(1);
    await expect(page.locator('.ng-stats dd')).toHaveText(['1 day', '1 day', '—', '0 / 0', '1']);
    expect(await rankings()).toMatchObject({ streaks: [], accuracy: [] });
    await page.getByRole('button', { name: 'Join leaderboards' }).click();
    await expect(page.getByRole('button', { name: 'Leave leaderboards' })).toBeVisible();
    expect((await rankings()).streaks).toEqual([{ name: 'alice', rank: 1, points: 1, outOf: 1 }]);

    // Two picks a minute apart across Lagos midnight, in the two preceding days.
    await db.query(`update discovery_event set published_at=now()-interval '4 days',
      cutoff=now()-interval '1 minute' where id in ('asake-27','ayra-27','ngx-26')`);
    await db.query(`insert into discovery_pick
      select 'alice',id,true, ((now() at time zone 'Africa/Lagos')::date - 1
        + case when id='asake-27' then interval '-1 minute' else interval '0' end) at time zone 'Africa/Lagos'
      from discovery_event where id in ('asake-27','ayra-27','ngx-26')`);
    await db.query(`insert into discovery_result select id,id <> 'ngx-26','https://example.org/result',now()
      from discovery_event where id in ('asake-27','ayra-27','ngx-26','afcon-27')`);
    await expect(page.locator('.ng-stats dd')).toHaveText(['3 days', '3 days', '66.7%', '2 / 3', '1'], { timeout: 10000 });
    expect((await rankings()).accuracy).toEqual([{ name: 'alice', rank: 1, points: 2, outOf: 3 }]);
    await assertReflow(page);
    await assertAccessible(page, 'Practice performance');
    await expect(awards).toContainText('4 of 6 badges');
    await expect(awards.locator('.ng-title strong')).toHaveText('Scout');
    await expect(awards.getByRole('listitem').filter({ hasText: 'Sharp eye' })).toContainText('Locked · 2/3');
    await page.getByRole('button', { name: 'Leave leaderboards' }).click();
    await expect(page.getByRole('button', { name: 'Join leaderboards' })).toBeVisible();
    expect(await rankings()).toMatchObject({ streaks: [], accuracy: [] });
    await page.getByRole('button', { name: /Review my picks/ }).click();
    await expect(page.locator('.ng-saved')).toHaveCount(4);
    await expect(page.locator('.ng-saved').filter({ hasText: 'Incorrect' })).toHaveCount(1);
    await db.query(`update discovery_event set published_at=now()-interval '3 days',
      cutoff=now()-interval '1 hour' where id='mpc-309'`);
    await db.query(`insert into discovery_pick values ('alice','mpc-309',false,now()-interval '2 hours')`);
    await performanceTab.click();
    await expect(awards.locator('.ng-title strong')).toHaveText('Analyst', { timeout: 10000 });
    await db.query(`insert into discovery_result values ('mpc-309',false,'https://example.org/result',now())`);
    await expect(awards).toContainText('Collection complete', { timeout: 10000 });
    await expect(awards.getByText(/Earned/)).toHaveCount(6);
    await page.reload();
    await performanceTab.click();
    await expect(awards.locator('.ng-title strong')).toHaveText('All-star');
    await expect(page.getByText(/Badge earned/)).toHaveCount(0);
    const after = await (await page.request.get('/api/portfolio')).json();
    expect([after.available, after.reserved]).toEqual([portfolio.available, portfolio.reserved]);
  } finally {
    await bob.close();
    await db.end();
  }
});

test('reconnect resyncs watched prices and keeps reminders unique', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 812 });
  const market = { id: 'pulse', question: 'Will the fictional final start?', category: 'SPORTS',
    status: 'OPEN', automatic: true, volume: 0, yesAsk: 42, noAsk: null,
    closesAt: new Date(Date.now() + 30 * 60000).toISOString() };
  await page.route('**/api/markets', route => route.fulfill({ json: [market] }));
  await page.route('**/api/portfolio/preferences', route => route.fulfill({ json: {
    watched: ['pulse'], settings: { showBalances: true, showGuide: false, tradeUpdates: true, resolutionUpdates: true },
  } }));
  let drop: () => void;
  let refresh: () => void;
  await page.routeWebSocket('**/api/live', socket => {
    drop = () => void socket.close();
    refresh = () => socket.send('market');
    socket.send('ready');
  });
  await openCatalogue(page);
  await expect(page.locator('.live-state')).toHaveText('Live');
  await expect(page.locator('.live-notice')).toContainText('Closes soon');
  await page.getByRole('button', { name: 'Updates' }).click();
  await page.getByText('Alert settings · this tab').click();
  await page.getByLabel('Ask change per update').selectOption('5');
  market.yesAsk = 44;
  refresh!();
  await expect(page.locator('.activity-stream')).toContainText('42 → 44');
  await expect(page.locator('.alert-centre li')).toHaveCount(1);
  drop!();
  await expect(page.locator('.live-state')).toHaveText('Polling');
  market.yesAsk = 52;
  await expect(page.locator('.live-state')).toHaveText('Live');
  await expect(page.locator('.alert-centre li')).toHaveCount(2);
  await expect(page.locator('.alert-centre li').first()).toContainText('44 → 52');
  await page.getByLabel('Show notifications').selectOption('Prices');
  await expect(page.locator('.alert-centre li')).toHaveCount(1);
  await page.getByRole('button', { name: 'Mark read', exact: true }).click();
  await page.getByLabel('Show notifications').selectOption('Unread');
  await expect(page.locator('.alert-centre li')).toHaveCount(1);
  await expect(page.locator('.alert-centre li')).toContainText('Closes soon');
  await assertAccessible(page, 'notification centre');
  await page.getByRole('button', { name: 'Mark all as read' }).click();
  await expect(page.locator('.alert-centre li')).toHaveCount(0);
  await page.getByLabel('Show notifications').selectOption('All');
  await page.locator('.alert-centre li').first().getByText('Dismiss').click();
  await expect(page.locator('.alert-centre li')).toHaveCount(1);
  await page.getByRole('button', { name: 'Clear alerts' }).click();
  await expect(page.locator('.alert-centre li')).toHaveCount(0);
});

test('phone chart zoom keeps full history and lets the keyboard inspect actual fills', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 820 });
  await page.emulateMedia({ reducedMotion: 'reduce' });
  const path = '**/api/markets/fictional-final';
  await page.route(path + '/trends', route => route.fulfill({ json: {
    asOf: '2026-12-27T13:00:00Z', days: [
      { day: '2026-12-01', outcome: 'YES', shares: '2', buyShares: '2', turnover: '80', low: 40, high: 40, fills: 2 },
      { day: '2026-12-21', outcome: 'YES', shares: '3', buyShares: '2', turnover: '160', low: 50, high: 60, fills: 2 },
      { day: '2026-12-27', outcome: 'YES', shares: '1', buyShares: '1', turnover: '60', low: 60, high: 60, fills: 1 },
    ],
  } }));
  const now = Date.now();
  await page.route(path, async route => {
    const response = await route.fetch();
    const detail = await response.json();
    const prints = Array.from({ length: 12 }, (_, i) => ({
      outcome: 'YES', price: 60 - i, quantity: 1, acceptedAt: new Date(now - i * 60000).toISOString(),
    }));
    await route.fulfill({ json: { ...detail, market: { ...detail.market, volume: 12 }, prints, lastTrade: prints[0]!.acceptedAt } });
  });
  await openCatalogue(page);
  await page.goto('/#market/fictional-final');
  const cursor = page.getByRole('slider', { name: /Inspect YES fill/ });
  await expect(cursor).toHaveAttribute('max', '12');
  await page.getByRole('button', { name: 'Last 10 YES' }).click();
  await expect(cursor).toHaveAttribute('max', '10');
  await cursor.press('Home');
  await expect(cursor).toHaveAttribute('aria-valuetext', /at 51 credits/);
  await expect(page.getByText('Trade history (12)')).toBeVisible();
  await expect(page.locator('.price-strip polyline')).toHaveCSS('animation-name', 'none');
  const analytics = page.getByRole('region', { name: 'Market analytics' });
  await analytics.getByRole('button').click();
  await expect(analytics.locator('dd')).toHaveText(['4', '3', '50–60', '55.00 cr']);
  await expect(analytics).toContainText('+6.67 cr');
  await expect(analytics.locator('.trend-bars i')).toHaveCount(2);
  await analytics.getByLabel('Time range').selectOption('30');
  await expect(analytics.locator('dd')).toHaveText(['6', '5', '40–60', '50.00 cr']);
  await expect(analytics).toContainText('Buying pressure');
  await expect(analytics).toContainText('Buyer-initiated 5 · Seller-initiated 1');
  await analytics.getByText('Daily breakdown').click();
  await expect(analytics.getByRole('listitem')).toHaveCount(3);
  await assertAccessible(page, 'Historical trends');
  await analytics.getByLabel('Trend outcome').selectOption('NO');
  await expect(analytics).toContainText('No fills for NO in this period.');
  await expect(analytics.getByRole('region', { name: 'Market sentiment' })).toHaveCount(0);
  await assertReflow(page);
});


test('related market links stay inside the local exchange', async ({ page }) => {
  await openCatalogue(page);
  await page.goto('/#market/fictional-index');
  const related = page.getByRole('region', { name: 'Related markets' });
  const harbour = related.getByRole('link', { name: /Harbour Gauge/ });
  await expect(harbour).toHaveAttribute('href', '#market/resolution-harbour');
  await harbour.click();
  await expect(page).toHaveURL(/#market\/resolution-harbour$/);
  await expect(related.getByRole('link', { name: /basket index/ })).toBeVisible();
  await expect(related.getByRole('link', { name: /Harbour Gauge/ })).toHaveCount(0);
});

test('delivery controls require explicit opt-in and handle denied push permission', async ({ page }) => {
  const inbox = { settings: { movement: 1, reminder: 60, email: false }, emailAvailable: true,
    publicKey: 'synthetic-test-key', subscribed: false, entries: ['1', '2'].map(id => ({
      id, marketId: 'fictional-final', question: 'Cup?', message: 'Fixture', kinds: 'Prices,Trades',
      seen: true, pending: false, occurredAt: '2026-12-28T12:30:00Z', emailBatch: 'daily', pushBatch: id,
    })) };
  const endpoints: string[] = [];
  await page.route('**/api/notifications', route => route.fulfill({ json: inbox }));
  await page.route('**/api/notifications/settings', route => {
    inbox.settings = route.request().postDataJSON();
    return route.fulfill({ status: 204 });
  });
  await page.route('**/api/notifications/device', route => {
    const { endpoint } = route.request().postDataJSON();
    endpoints.push(endpoint);
    inbox.subscribed = !!endpoint;
    return route.fulfill({ status: 204 });
  });
  await page.addInitScript(() => {
    let first = true;
    Object.defineProperty(window, 'Notification', { value: { requestPermission: async () => {
      if (first) { first = false; return 'denied'; }
      return 'granted';
    } } });
    Object.defineProperty(window, 'PushManager', { value: class {} });
    Object.defineProperty(navigator, 'serviceWorker', { value: {
      register: async (path: string) => {
        if (path !== '/notification-worker.js') throw new Error('Unexpected worker path');
      },
      ready: Promise.resolve({ pushManager: { subscribe: async (options: PushSubscriptionOptionsInit) => {
        if (!options.userVisibleOnly || options.applicationServerKey !== 'synthetic-test-key') throw new Error('Invalid subscription');
        return { endpoint: 'https://fcm.googleapis.com/fcm/send/synthetic' };
      } } }),
    } });
  });
  await openCatalogue(page);
  await page.getByRole('button', { name: 'Updates' }).click();
  await page.getByText('Notification analytics', { exact: true }).click();
  const stats = page.locator('.notification-stats');
  await expect(stats.locator('div').filter({ hasText: 'Emails accepted' }).locator('dd')).toHaveText('1');
  await expect(stats.locator('div').filter({ hasText: 'Push requests accepted' }).locator('dd')).toHaveText('2');
  await page.getByText('Notification preferences', { exact: true }).click();
  expect(endpoints).toEqual([]);
  await page.getByLabel('Email watchlist alerts').check();
  expect(inbox.settings.email).toBe(false);
  await page.getByRole('button', { name: 'Save notification preferences' }).click();
  await expect.poll(() => inbox.settings.email).toBe(true);
  const enable = page.getByRole('button', { name: 'Enable push on this browser' });
  await enable.click();
  await expect(page.getByText(/Permission was not granted/)).toBeVisible();
  expect(endpoints).toEqual([]);
  await enable.click();
  await page.getByRole('button', { name: 'Disable push' }).click();
  await expect(enable).toBeVisible();
  expect(endpoints).toEqual(['https://fcm.googleapis.com/fcm/send/synthetic', '']);
  await page.getByLabel('Email watchlist alerts').uncheck();
  await page.getByRole('button', { name: 'Save notification preferences' }).click();
  await expect.poll(() => inbox.settings.email).toBe(false);
});

test('dashboard follows the custom watchlist and links to the selected market', async ({ page }) => {
  const market = { category: 'SPORTS', status: 'OPEN', automatic: true, volume: 10, yesAsk: 45, noAsk: null,
    closesAt: new Date(Date.now() + 3600000).toISOString() };
  await page.route('**/api/markets', route => route.fulfill({ json: [
    { ...market, id: 'fictional-final', question: 'Cup final?' },
    { ...market, id: 'fictional-award', question: 'Award ceremony?' },
  ] }));
  await page.route('**/api/portfolio/preferences', route => route.fulfill({ json: {
    watched: ['fictional-final', 'fictional-award'], settings: { showBalances: true, showGuide: false },
    rules: { 'fictional-final': { listNames: 'Weekend' }, 'fictional-award': { listNames: 'Awards' } },
  } }));
  const now = Date.now();
  await page.route('**/api/notifications/history?*', route => {
    const cup = route.request().url().includes('fictional-final');
    return route.fulfill({ json: [0, 1, 2].map(i => ({
      at: new Date(now - (2 - i) * 3600000).toISOString(), yes: (cup ? 40 : 55) + i, no: 35 - i,
      volume: String(100 + i), seriesStart: i === 0,
    })) });
  });
  await openCatalogue(page);
  const dashboard = page.locator('.watch-dashboard');
  await expect(dashboard).toHaveCount(0);
  await page.getByRole('button', { name: 'Watchlist', exact: true }).click();
  await expect(dashboard.locator('time')).toHaveCount(2);
  await dashboard.getByRole('combobox', { name: 'Market A', exact: true }).selectOption('fictional-final');
  await dashboard.getByRole('combobox', { name: 'Compare with' }).selectOption('fictional-award');
  const reading = dashboard.locator('.watch-reading');
  await expect(reading).toContainText('YES 42');
  await expect(reading).toContainText('YES 57');
  await expect(dashboard.getByRole('region', { name: 'Market correlation' })).toContainText('2 paired changes');
  const slider = dashboard.getByRole('slider', { name: 'Inspect observation' });
  await slider.press('Home');
  await expect(reading).toContainText('YES 40');
  await slider.press('ArrowRight');
  await expect(reading).toContainText('YES 56');
  await dashboard.getByRole('combobox', { name: 'Chart outcome' }).selectOption('no');
  await expect(dashboard.locator('.watch-comparison').first()).toContainText('Latest NO ask · 33');
  await dashboard.locator('.watch-plot svg').click({ position: { x: 8, y: 40 } });
  await expect(reading).toContainText('NO 35');
  await resize(page, 320);
  await dashboard.getByText('Market analytics · NO ask').press('Enter');
  const performance = dashboard.getByRole('table', { name: 'Performance for Cup final?' });
  await expect(performance.getByRole('row', { name: /Net change/ })).toContainText('-2');
  await assertReflow(page);
  await assertAccessible(page, 'watchlist market comparison');
  await dashboard.getByRole('combobox', { name: 'Chart period' }).selectOption('1');
  await expect(slider).toHaveCount(0);
  await expect(performance.getByRole('columnheader', { name: 'Previous' })).toBeVisible();
  await page.getByRole('button', { name: 'Weekend', exact: true }).press('Enter');
  await expect(dashboard.locator('.watch-comparison article')).toHaveCount(1);
  await expect(dashboard.getByRole('region', { name: 'Market correlation' })).toHaveCount(0);
  await expect(dashboard.locator('time')).toHaveCount(1);
  await expect(dashboard).not.toContainText('Award ceremony?');
  let fail = true;
  await page.route('**/api/notifications/report', route => fail ? route.fulfill({ status: 503, json: {} }) :
    route.fulfill({ json: { 'fictional-final': [{ at: new Date(now).toISOString(), yes: 42, no: 33, volume: '12', seriesStart: true }],
      'fictional-award': [] } }));
  await dashboard.getByText('Download watchlist report').click();
  const download = dashboard.getByRole('button', { name: 'Download CSV' });
  await download.click();
  await expect(dashboard.getByText(/Report unavailable/)).toBeVisible();
  fail = false;
  await dashboard.getByRole('combobox', { name: 'Report period' }).selectOption('24');
  const pending = page.waitForEvent('download');
  await download.click();
  const file = await pending;
  const csv = await readFile(await file.path(), 'utf8');
  expect(csv).toContain('Cup final?');
  expect(csv).not.toContain('fictional-award');
  expect(csv).toContain('"42","42","42"');
  expect(csv.trim().split('\r\n')).toHaveLength(5);
  await assertReflow(page);
  await dashboard.getByRole('link', { name: 'Cup final?' }).press('Enter');
  await expect(page).toHaveURL(/#market\/fictional-final$/);
});
