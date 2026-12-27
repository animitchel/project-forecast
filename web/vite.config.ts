import { defineConfig } from 'vite';

const host = '127.0.0.1';
const proxy = { '/api': { target: `http://${host}:${process.env.FORECAST_API_PORT ?? '8080'}`, ws: true } };

export default defineConfig({
  server: { host, port: 5173, strictPort: true, proxy, fs: { allow: ['.'] } },
  preview: { host, strictPort: true, proxy },
});
