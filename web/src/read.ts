import { useEffect, useState } from 'react';
import { api, errorMessage } from './api';

const utc = new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'UTC' });

export const categories = ['Economics', 'Entertainment', 'Politics', 'Sports'];

export function date(value: string) {
  return `${utc.format(new Date(value))} UTC`;
}

export function useRead<T>(path: string | undefined, revision: number, poll = true) {
  const [result, setResult] = useState<{ path?: string; value?: T; error?: string }>({});
  useEffect(() => {
    if (!path) return;
    let cancelled = false;
    let loading = false;
    const controller = new AbortController();
    async function refresh() {
      if (!path || loading) return;
      loading = true;
      try {
        const value = await api<T>(path, { signal: controller.signal });
        if (!cancelled) setResult({ path, value });
      } catch (e) {
        if (!cancelled) setResult(previous => ({ path, value: previous.path === path ? previous.value : undefined,
          error: errorMessage(e) }));
      } finally { loading = false; }
    }
    void refresh();
    const timer = poll ? window.setInterval(refresh, 4000) : undefined;
    return () => { cancelled = true; controller.abort(); clearInterval(timer); };
  }, [path, revision, poll]);
  return result.path === path ? result : {};
}
