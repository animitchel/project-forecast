import { useState } from 'react';

export function ThemeSwitch() {
  const [dark, setDark] = useState(() => document.documentElement.dataset.theme === 'dark');
  return <button type="button" className="theme-switch" aria-label="Dark theme" aria-pressed={dark}
    onClick={() => {
      document.documentElement.dataset.theme = dark ? 'light' : 'dark';
      setDark(!dark);
    }}>
    <svg aria-hidden="true" viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" strokeWidth="1.7">
      {dark ? <><circle cx="12" cy="12" r="4" /><path d="M12 1v4m0 14v4M1 12h4m14 0h4M4 4l3 3m10 10 3 3M4 20l3-3M17 7l3-3" /></>
        : <path d="M21 14A9 9 0 0 1 10 3a9 9 0 1 0 11 11Z" />}
    </svg>
  </button>;
}
