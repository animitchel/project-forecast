const grammy = {
  category: 'Entertainment', topic: 'Grammys 2027', source: 'Recording Academy · 22 Dec 2026',
  url: 'https://www.grammy.com/news/2027-grammys-nominations-best-african-music-performance-nominees/',
};
const inec = {
  category: 'Politics', topic: 'Election calendar', source: 'INEC · checked 27 Dec 2026',
  url: 'https://www.inecnigeria.org/elections/calendar/',
};

export type Story = {
  category: string; topic: string; source: string; url: string;
  title: string; image: string; context: string;
};

// Editorial cutoffs are enforced by discovery_event, separately from event dates.
export const stories = new Map<string, Story>([
  ['afcon-27', {
    category: 'Sports', topic: 'AFCON 2027', title: 'Will the Super Eagles lift the 2027 Africa Cup of Nations?',
    context: 'CAF drew Nigeria with Madagascar, Tanzania and Guinea-Bissau in Group L. The final is scheduled for 17 July in East Africa.',
    source: 'CAF · 19 May 2026', image: 'nigeria',
    url: 'https://www.cafonline.com/afcon/news/the-road-to-east-africa-mapped-out-the-qualifier-draw-for-the-totalenergies-caf-africa-cup-of-nations-pamoja-2027-concluded/',
  }],
  ['ngx-26', {
    category: 'Economics', topic: 'Year-end markets', title: 'Will the NGX All-Share Index finish 2026 above 235,000?',
    context: 'The index closed the week ending 24 December at 233,915.52 points. Look for the last published trading close of 2026.',
    source: 'Nigerian Exchange · 24 Dec 2026', image: 'lagos',
    url: 'https://doclib.ngxgroup.com/market_data-site/other-market-information-site/Week%20Market%20Report/Weekly%20Market%20Report%20for%20the%20Week%20Ended%2024-12-2026.pdf#page=2',
  }],
  ['president-27', {
    ...inec, image: 'politics', title: 'Will Nigeria’s presidential vote begin on 16 January?',
    context: 'INEC lists 16 January 2027 for the presidential and National Assembly elections. The question is about the start of voting, regardless of when results arrive.',
  }],
  ['asake-27', {
    ...grammy, image: 'entertainment', title: 'Will Asake win Best African Music Performance for “Gratitude”?',
    context: 'The Recording Academy named five nominees for this category. The ceremony is scheduled for 7 February 2027.',
  }],
  ['mpc-309', {
    category: 'Economics', topic: 'Interest rates', title: 'Will the CBN cut its policy rate at its February meeting?',
    context: 'The Central Bank schedules meeting 309 for 22–23 February 2027. Compare its announced rate with the rate in effect just before that meeting.',
    image: 'rates', source: 'CBN · checked 27 Dec 2026',
    url: 'https://www.cbn.gov.ng/MonetaryPolicy/calendar.html',
  }],
  ['ayra-27', {
    ...grammy, image: 'stage', title: 'Will Ayra Starr and Angélique Kidjo win for “Aye Kan”?',
    context: 'Their collaboration is nominated for Best African Music Performance at the 2027 Grammys. Only a win in this category counts.',
  }],
  ['governors-27', {
    ...inec, image: 'election', title: 'Will voting in the 2027 governorship elections start on 6 February?',
    context: 'INEC schedules the governorship and state assembly polls for 6 February. Consider the first day of governorship voting in participating states.',
  }],
  ['falcons-27', {
    category: 'Sports', topic: 'Brazil 2027', title: 'Will the Super Falcons reach the Women’s World Cup quarter-finals?',
    context: 'Withdrawn from practice. CAF’s draw report omits Nigeria from both the confirmed teams and the African playoff contenders. Earlier picks remain unscored.',
    source: 'CAF · 11 Dec 2026', image: 'sports',
    url: 'https://www.cafonline.com/womens-football/news/african-teams-learn-their-fate-in-draw-for-fifa-women-s-world-cup-brazil-2027/',
  }],
]);
