import { expect } from '@playwright/test';
import type { APIRequestContext, Page } from '@playwright/test';
import { readFile } from 'node:fs/promises';
import { join } from 'node:path';
import { Client } from 'pg';
import { createHmac } from 'node:crypto';

export function testSchema() {
  const schema = process.env.FORECAST_E2E_SCHEMA;
  if (!schema?.match(/^browser_[a-f0-9]{32}$/)) throw new Error('Invalid isolated browser test schema');
  return schema;
}

export function testDatabase(owner = false) {
  return new Client({
    connectionString: process.env.FORECAST_DB_URL?.replace(/^jdbc:/, ''),
    host: '127.0.0.1',
    port: Number(process.env.FORECAST_DB_PORT ?? 55432),
    user: owner ? 'forecast' : (process.env.FORECAST_DB_USER ?? 'forecast_app'),
    password: owner ? process.env.FORECAST_MIGRATION_PASSWORD : process.env.FORECAST_DB_PASSWORD,
    database: 'forecast',
    options: '-c search_path=' + testSchema(),
  });
}

export async function credentials(name: string) {
  const dir = process.env.FORECAST_E2E_DIR;
  if (!dir) throw new Error('Missing browser test credential directory');
  const file = await readFile(join(dir, 'accounts.properties'), 'utf8');
  const value = file.split('\n').find(line => line.startsWith(name + '='))?.slice(name.length + 1);
  if (!value) throw new Error('Missing generated test credential');
  return value;
}

export async function login(page: Page, username: string, code?: string) {
  await page.goto('/');
  await page.getByLabel('Username').fill(username);
  await page.getByLabel('Password').fill(await credentials(username));
  if (code) await page.getByLabel('Authenticator code (staff only)').fill(code);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible();
}

export async function csrf(request: APIRequestContext) {
  const response = await request.get('/api/session/csrf');
  const { header, token } = await response.json();
  return { [header]: token } as Record<string, string>;
}

export async function authCode(user: string) {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
  const bits = Array.from(await credentials(user + '.otp'), c => alphabet.indexOf(c).toString(2).padStart(5, '0')).join('');
  const secret = Buffer.from(bits.match(/.{8}/g)!.map(byte => Number.parseInt(byte, 2)));
  const counter = Buffer.alloc(8);
  counter.writeBigUInt64BE(BigInt(Math.floor(Date.now() / 30_000)));
  const digest = createHmac('sha1', secret).update(counter).digest();
  const offset = digest.readUInt8(digest.length - 1) & 15;
  return String((digest.readUInt32BE(offset) & 0x7fffffff) % 1_000_000).padStart(6, '0');
}
