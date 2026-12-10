// RADPA Symbols: the two-tone line icon system (teal main stroke, gold accent, grey detail).
// Colours come from --sym-m / --sym-a / --sym-g / --sym-t in bplus.css, so light and dark follow the theme.
const GEAR = "M9.671 4.136a2.34 2.34 0 0 1 4.659 0 2.34 2.34 0 0 0 3.319 1.915 2.34 2.34 0 0 1 2.33 4.033 2.34 2.34 0 0 0 0 3.831 2.34 2.34 0 0 1-2.33 4.033 2.34 2.34 0 0 0-3.319 1.915 2.34 2.34 0 0 1-4.659 0 2.34 2.34 0 0 0-3.32-1.915 2.34 2.34 0 0 1-2.33-4.033 2.34 2.34 0 0 0 0-3.831A2.34 2.34 0 0 1 6.35 6.051a2.34 2.34 0 0 0 3.319-1.915";
const SPARK = (x, y, r) => `<path class="af" d="M${x} ${y - r}l${r * .3} ${r * .7} ${r * .7} ${r * .3}-${r * .7} ${r * .3}-${r * .3} ${r * .7}-${r * .3}-${r * .7}-${r * .7}-${r * .3} ${r * .7}-${r * .3}z"/>`;
const CAL = `<rect class="m" x="5.5" y="7.5" width="21" height="19" rx="3.5"/><path class="a" d="M11 5.5v4M21 5.5v4"/>`;
const TRAY = `<path class="m" d="M5 16.5v6A3.5 3.5 0 0 0 8.5 26h15a3.5 3.5 0 0 0 3.5-3.5v-6"/><path class="m" d="M5 16.5h5l1.5 3h9l1.5-3h5"/>`;
export const SYM = {
  home: `<path class="m" d="M5 15 16 6l11 9"/><path class="m" d="M8 13v12.5c0 .8.7 1.5 1.5 1.5H13M19 27h3.5c.8 0 1.5-.7 1.5-1.5V13"/><path class="a" d="M13 27v-6a3 3 0 0 1 6 0v6"/>`,
  search: `<circle class="m" cx="14" cy="14" r="8"/><path class="a" d="m20.2 20.2 6.3 6.3"/>`,
  attention: `<rect class="a" x="9" y="5.5" width="14" height="10" rx="2.5"/><path class="g" d="M12.5 9.4h7M12.5 12.2h4.5"/>${TRAY}`,
  everything: TRAY + `<path class="g" d="M10 11h12M12 7.5h8"/>`,
  mine: `<circle class="m" cx="13" cy="11" r="4.5"/><path class="m" d="M5.5 26c.7-4.6 3.8-7.2 7.5-7.2 1.6 0 3 .4 4.2 1.2"/><path class="a" d="m19.5 22.5 2.5 2.5 5-5.5"/>`,
  waiting: `<path class="m" d="M9 5.5h14M9 26.5h14M10.5 5.5v3.3c0 2.4 2.5 4.6 5.5 7.2 3-2.6 5.5-4.8 5.5-7.2V5.5M10.5 26.5v-3.3c0-2.4 2.5-4.6 5.5-7.2 3 2.6 5.5 4.8 5.5 7.2v3.3"/><path class="af" d="M12.8 24.6h6.4L16 21.8z"/>`,
  all: `<path class="a" d="M10 7h14a3 3 0 0 1 3 3v10"/><rect class="m" x="5" y="11" width="18" height="15" rx="3"/><circle class="af" cx="9.5" cy="16.2" r="1.2"/><circle class="af" cx="9.5" cy="20.8" r="1.2"/><path class="g" d="M13 16.2h6M13 20.8h6"/>`,
  ticket: `<path class="m" d="M7 9h11M8.5 23H7a2 2 0 0 1-2-2v-2.3a2.7 2.7 0 0 0 0-5.4V11a2 2 0 0 1 2-2M13 23h12a2 2 0 0 0 2-2v-2.3a2.7 2.7 0 0 1 0-5.4V11"/><path class="g" d="M9.5 13.2h7M9.5 16.4h4.5"/><path class="a" d="M12.2 21.9c3.9-.8 2.6-4.6 6.5-5.2 3.4-.5 4.4-2.4 4.4-5.6"/><circle class="m" cx="10.6" cy="23" r="1.6"/><circle class="a" cx="24" cy="7.4" r="3.7"/>${SPARK(24, 7.4, 2)}`,
  copilot: `<g class="orb"><path class="t" d="M9.2 23.2A9.5 9.5 0 0 1 21.5 8.3"/><path class="a" d="M24.2 11.5a9.5 9.5 0 0 1-12.6 13.2"/><circle class="af" cx="24.3" cy="8.3" r="1.7"/><circle class="tf" cx="8.4" cy="22.8" r="1.7"/></g>${SPARK(16, 15.6, 4.4)}`,
  notes: `<rect class="m" x="5.5" y="7.5" width="17" height="19" rx="3"/><path class="a" d="M10 5.5v4M18 5.5v4"/><path class="g" d="M9.5 14h9M9.5 17.5h9M9.5 21h5"/><path class="a" d="M27.3 16.7l-7.6 7.6-2.7.7.7-2.7 7.6-7.6a1.4 1.4 0 0 1 2 2z"/>`,
  reminders: `<path class="m" d="M18 24.5H8.5a3 3 0 0 1-3-3v-11a3 3 0 0 1 3-3h12a3 3 0 0 1 3 3v5"/><path class="a" d="M10 5.5v4M19 5.5v4"/><circle class="gf" cx="10.2" cy="14.2" r="1.1"/><circle class="gf" cx="14.5" cy="14.2" r="1.1"/><circle class="gf" cx="18.8" cy="14.2" r="1.1"/><circle class="gf" cx="10.2" cy="18.5" r="1.1"/><circle class="gf" cx="14.5" cy="18.5" r="1.1"/><path class="a" d="M23.5 17.8a3.6 3.6 0 0 0-3.6 3.6v2.2l-1.4 1.7h10l-1.4-1.7v-2.2a3.6 3.6 0 0 0-3.6-3.6zM22.3 27.4a1.3 1.3 0 0 0 2.4 0"/>`,
  saved: `<path class="m" d="M9 5.5h14a1.5 1.5 0 0 1 1.5 1.5v19.5L16 21l-8.5 5.5V7A1.5 1.5 0 0 1 9 5.5z"/>${SPARK(16, 13.2, 3.8)}`,
  knowledge: `<path class="t" d="M16 6 27 11.5 16 17 5 11.5z"/><path class="g" d="M5 15.8 16 21.3l11-5.5"/><path class="a" d="M5 20.3 16 25.8l11-5.5"/>`,
  activity: `<path class="m" d="M4.5 16.5h5l2.5-6.5 5 13 2.8-6.5h5.2"/><circle class="af" cx="27" cy="16.5" r="1.8"/>`,
  reports: `<path class="m" d="M5 26.5h22"/><rect class="m" x="7.5" y="15" width="4" height="9" rx="1"/><rect class="m" x="14" y="10" width="4" height="14" rx="1"/><rect class="a" x="20.5" y="6" width="4" height="18" rx="1"/>`,
  settings: `<g transform="translate(16 16) scale(1.25) translate(-12 -12)"><path class="m" style="stroke-width:1.5" d="${GEAR}"/><circle class="a" style="stroke-width:1.5" cx="12" cy="12" r="3.2"/></g>`,
  quicknote: `<path class="m" d="M19.5 6.5H9A3 3 0 0 0 6 9.5v14a3 3 0 0 0 3 3h14a3 3 0 0 0 3-3V15"/><path class="g" d="M10 15h5M10 19h8"/><path class="a" d="M26.6 6.6a2 2 0 0 1 0 2.8l-8.5 8.5-3.6.9.9-3.6 8.5-8.5a2 2 0 0 1 2.7-.1z"/>`,
  quickrem: `<path class="m" d="M16 5.5a7 7 0 0 0-7 7v5l-2.5 3.5h19L23 17.5v-5a7 7 0 0 0-7-7zM13.5 25.5a2.6 2.6 0 0 0 5 0"/><circle class="af" cx="24" cy="7.5" r="2.6"/>`,
  today: `${CAL}<path class="g" d="M5.5 13h21"/><circle class="af" cx="16" cy="19.6" r="2.7"/>`,
  scheduled: `${CAL}<circle class="gf" cx="11" cy="14.5" r="1.2"/><circle class="gf" cx="16" cy="14.5" r="1.2"/><circle class="gf" cx="21" cy="14.5" r="1.2"/><circle class="gf" cx="11" cy="20" r="1.2"/><circle class="af" cx="16" cy="20" r="1.4"/>`,
  overdue: `<circle class="m" cx="16" cy="17.5" r="8.5"/><path class="a" d="M16 13v5l3 2"/><path class="m" d="M6 9l3.5-3M26 9l-3.5-3"/>`,
  event: `<path class="m" d="M17.5 4.5 8 18h7l-1.5 9.5L23 14h-7z"/><circle class="af" cx="25.5" cy="7" r="2"/>`,
  sla: `<rect class="m" x="7" y="14" width="18" height="12.5" rx="3"/><path class="m" d="M11 14v-3.5a5 5 0 0 1 10 0V14"/><circle class="af" cx="16" cy="20.3" r="1.7"/>`,
  users: `<circle class="m" cx="12.5" cy="11" r="4.5"/><path class="m" d="M4.5 26c.8-4.8 4-7.4 8-7.4s7.2 2.6 8 7.4"/><circle class="a" cx="22.5" cy="12.5" r="3.2"/><path class="a" d="M22 18.6c3.2.2 5.2 2.3 5.8 5.9"/>`,
  system: `<rect class="m" x="5" y="6.5" width="22" height="16" rx="3"/><path class="a" d="M8.5 15.5h3.5l2-4 3 7.5 2-3.5h4.5"/><path class="m" d="M12 26.5h8M16 22.5v4"/>`,
};

const ALIAS = {dashboard: "home", inbox: "attention", list: "all", book: "knowledge", note: "notes", bell: "reminders",
    bookmark: "saved", pulse: "system", spark: "copilot", users: "users", settings: "settings", search: "search", activity: "activity"};

export function symbol(name) {
    const key = SYM[name] ? name : ALIAS[name];
    return key && SYM[key] ? '<svg class="rsym" viewBox="0 0 32 32" aria-hidden="true">' + SYM[key] + '</svg>' : null;
}
