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
