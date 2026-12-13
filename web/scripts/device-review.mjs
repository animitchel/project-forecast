import { preview } from 'vite';

const host = '127.0.0.1';
const port = 4173;

// No host or URL arguments. The destination is always the local application.
export async function reviewOptions(apiPort, request = fetch) {
  if (!/^[1-9][0-9]{0,4}$/.test(apiPort) || Number(apiPort) > 65535 || Number(apiPort) === port)
    throw new Error('Invalid API port');
  const api = `http://${host}:${apiPort}`;
  const response = await request(api + '/api/pilot', {
    redirect: 'error', signal: AbortSignal.timeout(5000), credentials: 'omit',
  });
  if (response.status !== 200) throw new Error('Local exchange unavailable');
  const state = await response.json();
  if (state?.configured !== false || state?.enrollmentOpen !== false)
    throw new Error('Ordinary synthetic exchange required');
  return {
    configFile: false,
    preview: { host, port, strictPort: true, open: false, cors: false, proxy: { '/api': api } },
  };
}

if (import.meta.main) {
  try {
    const options = await reviewOptions(process.env.FORECAST_API_PORT ?? '8080');
    await preview(options);
    console.log(`Internal device review at http://${host}:${port}/ — stop with Ctrl+C`);
  } catch {
    console.error('Review unavailable. Check the local exchange, disabled pilot, API port and free preview port 4173.');
    process.exitCode = 1;
  }
}
