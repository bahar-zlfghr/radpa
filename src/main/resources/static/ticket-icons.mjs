const outlines = {
    details: '<path d="M2 12s3.5-6 10-6 10 6 10 6-3.5 6-10 6S2 12 2 12Z"/><circle cx="12" cy="12" r="2.5"/>',
    external: '<path d="M13 5h6v6m0-6-9 9m7-1v6H5V7h6"/>',
    refresh: '<path d="M20 5v5h-5m5 0a8 8 0 1 0 .1 4"/>',
    start: '<path d="M8 5v14l11-7z"/>',
};

export function ticketIcon(name) {
    if (name === "analyze") return '<img class="ticket-action-logo" src="/assets/radpa-mark.png" alt="">';
    return `<svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor"
        stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${outlines[name]}</svg>`;
}

export function jiraOpenLink(url, esc) {
    const label = "باز کردن در جیرا";
    return `<a class="secondary ticket-icon" href="${esc(url)}" target="_blank" rel="noopener noreferrer"
        aria-label="${label}" title="${label}">${ticketIcon("external")}</a>`;
}
