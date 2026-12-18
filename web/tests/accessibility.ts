import AxeBuilder from '@axe-core/playwright';
import { expect } from '@playwright/test';
import type { Page } from '@playwright/test';

export async function assertAccessible(page: Page, state: string) {
  const scan = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  // Report only rule IDs and node selectors; do not print DOM or synthetic credentials.
  expect.soft(scan.violations.map(({ id, nodes }) => ({ id, targets: nodes.map(node => node.target) })),
    `Automated accessibility checks: ${state}`).toEqual([]);
}

export async function assertReflow(page: Page) {
  expect.soft(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
    'Only necessary tables may scroll horizontally').toBe(true);
}

// Geometry only. Keep account details and application content out of CI.
export async function measureJourney(page: Page, step: 'discovery' | 'ticket' | 'cancel' | 'receipt',
  target: import('@playwright/test').Locator) {
  const original = page.viewportSize()!;
  await expect(target).toBeVisible();
  for (const width of [320, 360, 1280]) {
    await page.setViewportSize({ width, height: width === 1280 ? 900 : 780 });
    if (step === 'ticket' && width <= 360) {
      const launch = page.getByRole('button', { name: 'Go to order ticket' });
      await expect(launch).toHaveAttribute('aria-haspopup', 'dialog');
      await launch.click();
      await expect(page.getByRole('dialog')).toBeVisible();
    }
    await assertReflow(page);
    await expect(target).toBeVisible();
    const bounds = await target.evaluate(element => {
      const box = element.getBoundingClientRect();
      const region = element.closest('.table-scroll');
      return {
        width: innerWidth, top: Math.round(box.top + scrollY), bottom: Math.round(box.bottom + scrollY),
        height: Math.round(box.height), pageHeight: document.documentElement.scrollHeight,
        tableOverflow: region ? region.scrollWidth - region.clientWidth : 0,
        hiddenRight: region ? Math.max(0, Math.round(box.right - region.getBoundingClientRect().right)) : 0,
      };
    });
    if (step === 'receipt' || step === 'cancel') {
      expect.soft(bounds.hiddenRight, step + ' should fit at ' + width).toBe(0);
      expect.soft(bounds.tableOverflow, step + ' should not require panning at ' + width).toBe(0);
    }
    if (step === 'cancel' && width <= 360) {
      const dockTop = await page.getByRole('navigation', { name: 'Main navigation' })
        .evaluate(nav => nav.getBoundingClientRect().top);
      expect.soft(bounds.bottom, 'Cancel button clears the navigation at ' + width).toBeLessThanOrEqual(dockTop);
    }
    if (step === 'receipt' && width <= 360)
      expect.soft(bounds.top, 'Receipt timestamp improves on run 101 at ' + width).toBeLessThan(width === 320 ? 1113 : 1006);
    if (step === 'ticket') expect.soft(bounds.bottom, 'Entire price field fits on the first screen at ' + width)
      .toBeLessThanOrEqual(width === 1280 ? 900 : 780);
    if (step === 'discovery') expect.soft(bounds.top).toBeLessThan(780);
    if (step === 'ticket' && width <= 360) await page.keyboard.press('Escape');
    console.log('Journey layout', step, JSON.stringify(bounds));
  }
  await page.setViewportSize(original);
}
