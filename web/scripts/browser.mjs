// Compare candidate archives separately in browser-digests.yml before changing pins.
import { createHash } from 'node:crypto';
import { execFileSync, spawnSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, readFileSync, renameSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const version = '160.0.8195.19';
const release = '1.66.0';
const targets = {
  'linux-x64': ['linux64', '0809928b7d89fff5fbb0f135afd93b950be8d4260631eda83f9ab7bda23e5e2b'],
  'darwin-arm64': ['mac-arm64', 'b3d3f679305164de15141ae6d47ee77684aeaf27df18385e0e511601e38ca3da'],
};

export function target(platform, arch) {
  const key = platform + '-' + arch;
  if (!Object.hasOwn(targets, key)) throw new Error('Unreviewed browser platform: ' + key);
  return targets[key];
}

export function checkManifest(load) {
  const lock = load('package-lock.json').packages;
  const packages = ['@playwright/test', 'playwright', 'playwright-core'];
  if (load('package.json').devDependencies['@playwright/test'] !== release)
    throw new Error('Unreviewed Playwright dependency');
  for (const [i, name] of packages.entries()) {
    const path = 'node_modules/' + name;
    const entry = lock[path];
    const installed = load(path + '/package.json');
    const next = packages[i + 1];
    if (entry?.version !== release || installed.version !== release ||
        !entry.integrity?.startsWith('sha512-') ||
        (next && (entry.dependencies?.[next] !== release || installed.dependencies?.[next] !== release)))
      throw new Error('Playwright package mismatch: ' + name);
  }
  const shells = load('node_modules/playwright-core/browsers.json').browsers
    .filter(b => b.name === 'chromium-headless-shell');
  if (shells.length !== 1 || shells[0].revision !== '1259' || shells[0].browserVersion !== version)
    throw new Error('Unexpected Headless Shell manifest');
}

export function verifiedBytes(path, expected) {
  const bytes = readFileSync(path);
  if (createHash('sha256').update(bytes).digest('hex') !== expected)
    throw new Error('Headless Shell digest mismatch. Stop and review the archive.');
  return bytes;
}

function install(cache, archive, platform, digest) {
  mkdirSync(cache, { recursive: true, mode: 0o700 });
  const work = mkdtempSync(join(cache, 'download-'));
  try {
    const file = join(work, 'shell.zip');
    const url = 'https://cdn.playwright.dev/builds/cft/' + version + '/' + platform +
      '/chrome-headless-shell-' + platform + '.zip';
    execFileSync('curl', ['-q', '--proto', '=https', '-fsSL', '--retry', '3', '--max-time', '180', url, '-o', file]);
    verifiedBytes(file, digest);
    renameSync(file, archive);
    console.log('Verified browser archive', platform, version, digest);
  } finally {
    rmSync(work, { recursive: true, force: true });
  }
}

async function run(archive, platform, digest) {
  // Extract exactly the verified bytes into a new private directory on every run.
  const bytes = verifiedBytes(archive, digest);
  const work = mkdtempSync(join(tmpdir(), 'forecast-shell-'));
  try {
    const file = join(work, 'shell.zip');
    writeFileSync(file, bytes, { mode: 0o600 });
    const env = { ...process.env };
    delete env.FORECAST_DB_PASSWORD;
    delete env.FORECAST_MIGRATION_PASSWORD;
    delete env.FORECAST_DB_ADMIN_PASSWORD;
    execFileSync('unzip', ['-q', file, '-d', work], { env });
    const executablePath = join(work, 'chrome-headless-shell-' + platform, 'chrome-headless-shell');
    if (!statSync(executablePath).isFile()) throw new Error('Missing browser executable');
    const { chromium } = await import('playwright');
    const browser = await chromium.launch({ executablePath, headless: true, env });
    try {
      if (browser.version() !== version) throw new Error('Browser version mismatch');
      console.log('Verified running Headless Shell', version, platform);
    } finally {
      await browser.close();
    }
    const result = spawnSync(process.execPath, ['node_modules/@playwright/test/cli.js', 'test', ...process.argv.slice(3)], {
      stdio: 'inherit', env: { ...process.env, FORECAST_VERIFIED_SHELL: executablePath },
    });
    if (result.error) throw result.error;
    process.exitCode = result.status ?? 1;
  } finally {
    rmSync(work, { recursive: true, force: true });
  }
}

if (import.meta.main) {
  if ('FORECAST_DB_ADMIN_PASSWORD' in process.env) throw new Error('Unexpected administrator credential');
  const [platform, digest] = target(process.platform, process.arch);
  checkManifest(path => JSON.parse(readFileSync(path, 'utf8')));
  const cache = 'node_modules/.cache/forecast-browser';
  const archive = join(cache, digest + '.zip');
  if (process.argv[2] === 'install') install(cache, archive, platform, digest);
  else if (process.argv[2] === 'test') await run(archive, platform, digest);
  else throw new Error('Expected install or test');
}
