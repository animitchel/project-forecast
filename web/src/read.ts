import { useEffect, useState } from 'react';
import { api, ApiError, errorMessage } from './api';

const utc = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'UTC' });

export const categories = ['Economics', 'Entertainment', 'Politics', 'Sports'];

export function date(value: string) {
  return `${utc.format(new Date(value))} UTC`;
}

export function useRead<T>(path: string | undefined, revision: number, poll = true) {
  const [result, setResult] = useState<{ path?: string; value?: T; error?: string; transient?: boolean }>({});
  useEffect(() => {
    if (!path) return;
    let cancelled = false;
    let loading = false;
    let queued = false;
    const controller = new AbortController();
    async function refresh() {
      if (!path || loading) return;
      loading = true;
      try {
        const value = await api<T>(path, { signal: controller.signal });
        if (!cancelled) setResult({ path, value });
      } catch (e) {
        const transient = !(e instanceof ApiError) || e.status >= 500 || e.status === 429 || e.status === 408;
        if (!cancelled) setResult(previous => ({
          path, value: previous.path === path ? previous.value : undefined,
          error: errorMessage(e) || 'Refresh failed.',
          // A later outage must not restore a form hidden by an access denial.
          transient: transient && (previous.path !== path || previous.transient !== false),
        }));
      } finally {
        loading = false;
        if (queued && !cancelled) {
          queued = false;
          void refresh();
        }
      }
    }
    function invalidate() {
      if (loading) queued = true;
      else void refresh();
    }
    void refresh();
    if (poll && (path.startsWith('/markets') || path === '/portfolio' || path === '/portfolio/updates' || path === '/live/prints')) {
      window.addEventListener('forecast-refresh', invalidate);
    }
    if (poll && path === '/discovery') window.addEventListener('forecast-practice', invalidate);
    const timer = poll ? window.setInterval(refresh, 4000) : undefined;
    return () => {
      window.removeEventListener('forecast-refresh', invalidate);
      window.removeEventListener('forecast-practice', invalidate);
      cancelled = true;
      controller.abort();
      clearInterval(timer);
    };
  }, [path, revision, poll]);
  return result.path === path ? result : {};
}

export function usePageTitle(title: string) {
  useEffect(() => {
    document.title = title + ' · Project Forecast';
  }, [title]);
}
