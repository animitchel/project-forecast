import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import { checkManifest, target, verifiedBytes } from './browser.mjs';

function fixture() {
  const version = '1.66.0';
  const packages = {};
  const files = {
    'package.json': { devDependencies: { '@playwright/test': version } },
    'package-lock.json': { packages },
    'node_modules/playwright-core/browsers.json': {
      browsers: [{ name: 'chromium-headless-shell', revision: '1259', browserVersion: '160.0.8195.19' }],
    },
  };
  for (const [name, next] of [['@playwright/test', 'playwright'], ['playwright', 'playwright-core'], ['playwright-core']]) {
    const path = 'node_modules/' + name;
    packages[path] = { version, integrity: 'sha512-example', dependencies: next ? { [next]: version } : {} };
    files[path + '/package.json'] = structuredClone(packages[path]);
  }
  return files;
}

test('accept the reviewed dependency chain and unique shell', () => {
  const files = fixture();
  checkManifest(path => files[path]);
});

for (const [label, mutate] of [
  ['changed dependency', f => { f['package.json'].devDependencies['@playwright/test'] = 'latest'; }],
  ['different installed core', f => { f['node_modules/playwright-core/package.json'].version = '1.65.0'; }],
  ['missing lock integrity', f => { delete f['package-lock.json'].packages['node_modules/playwright'].integrity; }],
  ['unexpected transitive version', f => { f['node_modules/playwright/package.json'].dependencies['playwright-core'] = '*'; }],
  ['revision drift', f => { f['node_modules/playwright-core/browsers.json'].browsers[0].revision = '1255'; }],
  ['version drift', f => { f['node_modules/playwright-core/browsers.json'].browsers[0].browserVersion = 'other'; }],
  ['duplicate manifest entries', f => {
    const entries = f['node_modules/playwright-core/browsers.json'].browsers;
    entries.push(entries[0]);
  }],
]) {
  test('reject ' + label, () => {
    const files = fixture();
    mutate(files);
    assert.throws(() => checkManifest(path => files[path]), /Playwright|Shell/);
  });
}

test('reviewed platform pins are distinct and unknown platforms fail closed', () => {
  const linux = target('linux', 'x64');
  const mac = target('darwin', 'arm64');
  assert.equal(linux[0], 'linux64');
  assert.equal(mac[0], 'mac-arm64');
  for (const [, digest] of [linux, mac]) assert.match(digest, /^[0-9a-f]{64}$/);
  assert.notEqual(linux[1], mac[1]);
  assert.throws(() => target('linux', 'arm64'), /Unreviewed/);
});

test('reject missing and modified cached bytes before extraction', t => {
  const work = mkdtempSync(join(tmpdir(), 'forecast-digest-'));
  t.after(() => rmSync(work, { recursive: true, force: true }));
  const path = join(work, 'fixture');
  const digest = 'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad';
  assert.throws(() => verifiedBytes(path, digest), { code: 'ENOENT' });
  writeFileSync(path, 'abc');
  assert.equal(verifiedBytes(path, digest).toString(), 'abc');
  writeFileSync(path, 'abd');
  assert.throws(() => verifiedBytes(path, digest), /digest mismatch/);
});
