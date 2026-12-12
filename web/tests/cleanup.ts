import { unlink, rmdir } from 'node:fs/promises';
import { join, basename } from 'node:path';
import { testDatabase, testSchema } from './fixtures';

export default async function cleanup() {
  const db = testDatabase(true);
  try {
    await db.connect();
    await db.query(`drop schema if exists ${testSchema()} cascade`);
  } finally {
    await db.end();
    const dir = process.env.FORECAST_E2E_DIR;
    if (dir && /^forecast-browser-[a-zA-Z0-9]+$/.test(basename(dir))) {
      await unlink(join(dir, 'accounts.properties')).catch(e => { if (e.code !== 'ENOENT') throw e; });
      await unlink(join(dir, 'clock')).catch(e => { if (e.code !== 'ENOENT') throw e; });
      await rmdir(dir);
    }
  }
}
