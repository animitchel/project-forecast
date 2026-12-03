import { defineConfig, devices } from '@playwright/test';
import { mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';

const temporary = process.env.FORECAST_E2E_DIR ??= mkdtempSync(join(tmpdir(), 'forecast-browser-'));
const schema = process.env.FORECAST_E2E_SCHEMA ??= 'browser_' + randomUUID().replaceAll('-', '');
const apiPort = '8087';
const webPort = '5187';

export default defineConfig({
  testDir: './tests',
  workers: 1,
  globalTeardown: './tests/cleanup.ts',
  use: { baseURL: `http://127.0.0.1:${webPort}`, ...devices['Desktop Chrome'] },
  webServer: [
    {
      command: 'java -Dloader.main=com.projectforecast.BrowserTestServer -Dloader.path=target/test-classes -cp target/project-forecast-0.1.0-SNAPSHOT.jar org.springframework.boot.loader.launch.PropertiesLauncher --spring.profiles.active=local-web',
      cwd: '..',
      url: `http://127.0.0.1:${apiPort}/api/session/csrf`,
      env: {
        FORECAST_API_PORT: apiPort,
        FORECAST_ACCOUNTS_FILE: join(temporary, 'accounts.properties'),
        FORECAST_E2E_CLOCK: join(temporary, 'clock'),
        SPRING_FLYWAY_SCHEMAS: schema,
        SPRING_DATASOURCE_HIKARI_SCHEMA: schema,
        FORECAST_CUTOFF_DELAY: 'PT1S',
        FORECAST_SETTLEMENT_DELAY: 'PT1S',
        FORECAST_PILOT_REHEARSAL: 'true',
      },
      timeout: 30_000,
    },
    {
      command: `npm run preview -- --port ${webPort}`,
      url: `http://127.0.0.1:${webPort}`,
      env: { FORECAST_API_PORT: apiPort },
      timeout: 30_000,
    },
  ],
});
