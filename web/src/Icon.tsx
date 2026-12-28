const paths = {
  Markets: 'M3 19V9l5-4v14zm7 0V8l5-4v15zm7 0V7l4-3v15z',
  Watchlist: 'M6 4Q6 3 7 3H17Q18 3 18 4V21L12 17L6 21Z',
  Portfolio: 'M20 8V6H5A2 2 0 0 1 5 2H17V6M3 4V18Q3 20 5 20H20V16M21 10H16A3 3 0 0 0 16 16H21Z',
  Updates: 'M4 17H20L18 13V9A6 6 0 0 0 6 9V13ZM10 20Q12 23 14 20',
  Account: 'M16 8A4 4 0 1 1 8 8A4 4 0 0 1 16 8M4 21A8 7 0 0 1 20 21',
  Support: 'M3 13V11A9 9 0 0 1 21 11V17Q21 21 13 21M3 12H7V18H3ZM21 12H17V18H21Z',
  Search: 'M17 10A7 7 0 1 1 3 10A7 7 0 1 1 17 10M15 15L21 21',
  Back: 'M15 5L8 12L15 19',
  Next: 'M9 5L16 12L9 19',
  Arrow: 'M4 12H20M13 5L20 12L13 19',
  Star: 'M12 2L15 9L22 10L17 15L18 22L12 18L6 22L7 15L2 10L9 9Z',
  Cup: 'M6 3H18V9A6 6 0 0 1 6 9ZM6 5H2Q2 12 7 12M18 5H22Q22 12 17 12M12 15V21M8 21H16',
  Target: 'M21 12A9 9 0 1 1 12 3M17 12A5 5 0 1 1 12 7M12 12L21 3M17 3V7H21',
  Flame: 'M12 22C3 22 2 12 8 8Q8 12 10 12Q14 8 11 2C21 8 24 21 12 22ZM12 22Q7 19 13 14Q17 20 12 22Z',
  Pulse: 'M1 12H6L10 3L14 21L18 12H23',
};
export function Icon({ name }: { name: keyof typeof paths }) {
  return <svg aria-hidden="true" width="20" height="20" viewBox="0 0 24 24" fill="none"
    stroke="currentColor" strokeWidth="1.8" strokeLinejoin="round" strokeLinecap="round"><path d={paths[name]} /></svg>;
}
