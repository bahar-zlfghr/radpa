import {filterTickets, filters, queueTitle, searchText} from "./desk.mjs";

const jiraFields = ["ticket", "product", "priority", "type", "project", "customers", "status", "labels"];
const filterLabels = {ticket: "ticketQuery", type: "typeFilter"};
const dropdownFields = new Set(["product", "type", "project", "customers", "status"]);

function fieldOptions(issue, name) {
    const value = issue[name] ?? "";
    return (name === "product" || name === "customers" ? value.split("،") : [value])
        .map(option => option.trim()).filter(Boolean);
}

export function jiraOptionsMarkup(values, selected, esc, jiraMessage) {
    const options = [...new Set(values)].sort((left, right) => left.localeCompare(right, "fa"));
    if (selected && !options.includes(selected)) options.unshift(selected);
    return '<option value="">' + esc(jiraMessage("all")) + '</option>' + options.map(option =>
        `<option value="${esc(option)}"${option === selected ? " selected" : ""}>${esc(option)}</option>`).join("");
}

export async function readNextJiraPage(source, read) {
    const page = await read(source.cursor);
    for (const issue of page.issues) {
        if (!source.keys.has(issue.key)) {
            source.keys.add(issue.key);
            source.issues.push(issue);
        }
    }
    source.finished = !page.nextCursor || source.cursors.has(page.nextCursor);
    if (!source.finished) source.cursors.add(page.nextCursor);
    source.cursor = page.nextCursor;
}

export async function jiraDeskPage(source, desk, local, read) {
    const start = desk.page * 10;
    const criteria = jiraFields.map(name => [name, searchText(desk.fields?.[name])])
        .filter(([, value]) => value);
    const matching = () => filterTickets(source.issues.filter(issue => criteria.every(([name, selected]) => {
        if (dropdownFields.has(name)) return fieldOptions(issue, name).some(option => searchText(option) === selected);
        if (name === "labels") return (issue.labels ?? []).some(label => searchText(label) === selected);
        const value = searchText(name === "ticket" ? issue.key + " " + issue.title : issue[name]);
        return selected.split(" ").every(term => value.includes(term));
    })).map(issue => {
        const ticket = local.get(issue.key);
        return {...issue, jira: true, id: ticket?.id, humanStarted: ticket?.humanStarted,
            phase: issue.closed ? "resolved" : (ticket?.phase ?? "new")};
    }), {filter: desk.filter, query: ""});
    let rows = matching();
    const unfiltered = desk.filter === "all" && !criteria.length;
    while (!source.finished && rows.length < start + (unfiltered ? 10 : 11)) {
        await readNextJiraPage(source, read);
        rows = matching();
    }
    return {rows: rows.slice(start, start + 10), next: rows.length > start + 10 || !source.finished};
}

export function renderJiraRows(result, page, pending, error, {esc, fa, jiraMessage}, selectedKey) {
    const label = key => esc(jiraMessage(key));
    if (pending) return `<p class="notice" role="status">${label("listLoading")}</p>`;
    if (error) return `<button type="button" class="secondary" data-jira-list-retry>${label("retry")}</button>`;
    if (!result.rows.length && page === 0) return `<p class="empty">${label("noMatches")}</p>`;
    const fields = ["product", "priority", "type", "project", "customers"];
    return `
      <ul class="jira-case-list">
        ${result.rows.map(row => `<li class="jira-case-row">
          <button type="button" class="ticket-row${row.key === selectedKey ? " selected" : ""}"
            data-jira-open="${esc(row.key)}" aria-pressed="${row.key === selectedKey}">
            <span class="queue-dot" data-tone="${row.phase === "resolved" ? "resolved" : row.phase === "waiting" ? "waiting" : row.humanStarted || row.phase === "handling" ? "handling" : "attention"}" aria-hidden="true"></span>
            <span class="queue-row-body"><span class="row-title">${esc(row.title)}</span>
              <span class="row-meta"><bdi class="ticket-key">${esc(row.key)}</bdi>
                <span>${esc(row.status || "—")}</span></span></span>
          </button>
          <details class="jira-row-details">
            <summary>${label("details")}</summary>
            <dl>
              <dt>${label("radpaStatus")}</dt><dd>${esc(result.label(row))}</dd>
              ${fields.map(field => `<dt>${label(field)}</dt><dd>${esc(row[field] || "—")}</dd>`).join("")}
              <dt>${label("labels")}</dt><dd>${row.labels?.length
                  ? row.labels.map(value => `<bdi class="jira-label">${esc(value)}</bdi>`).join(" ")
                  : "—"}</dd>
            </dl>
          </details>
        </li>`).join("")}
      </ul>
      ${!result.rows.length ? `<p class="empty">${label("emptyPage")}</p>` : ""}
      <nav class="jira-pagination" aria-label="${label("pagination")}">
        <button type="button" data-jira-page="-1" aria-label="${label("previous")}" title="${label("previous")}" ${page === 0 ? "disabled" : ""}>
          <svg viewBox="0 0 16 16" aria-hidden="true"><path d="m6 4 4 4-4 4"/></svg></button>
        <span aria-live="polite" tabindex="-1" data-jira-page-current>${label("page")} <strong>${fa(page + 1)}</strong></span>
        <button type="button" data-jira-page="1" aria-label="${label("next")}" title="${label("next")}" ${!result.next ? "disabled" : ""}>
          <svg viewBox="0 0 16 16" aria-hidden="true"><path d="m10 4-4 4 4 4"/></svg></button>
      </nav>`;
}

export function renderJiraDesk(desk, body, {esc, jiraMessage}) {
    const label = key => esc(jiraMessage(key));
    const activeFields = jiraFields.filter(name => name !== "ticket" && desk.draft[name]).length;
    return `
      <section class="ticket-list desk-queue jira-desk" aria-labelledby="queue-title">
        <div class="list-head">
          <div class="queue-heading"><h2 id="queue-title" tabindex="-1">${queueTitle(desk.filter)}</h2>
            <div class="actions">
              <button type="button" class="secondary" data-jira-refresh>${label("refresh")}</button>
            </div></div>
          <form id="jira-search-form" class="jira-search-form" aria-label="${label("searchLabel")}">
            <label class="jira-search-field jira-key-search" for="jira-filter-ticket">
              <span class="visually-hidden">${label("ticketQuery")}</span>
              <input id="jira-filter-ticket" class="search" type="search" name="ticket" value="${esc(desk.draft.ticket ?? "")}" placeholder="عنوان یا شمارهٔ درخواست">
            </label>
            <button type="submit" class="primary">${label("search")}</button>
            <details class="jira-extra-filters">
              <summary>فیلترهای بیشتر${activeFields ? ` <span class="badge">${activeFields}</span>` : ""}</summary>
              <div class="jira-criteria">
            ${jiraFields.filter(name => name !== "ticket").map(name => `<label class="jira-search-field" for="jira-filter-${name}">
              <span>${label(filterLabels[name] ?? name)}</span>
              ${dropdownFields.has(name)
                  ? `<select id="jira-filter-${name}" class="search" name="${name}" data-jira-options>
                      ${jiraOptionsMarkup(desk.options?.[name] ?? [], desk.draft[name], esc, jiraMessage)}
                    </select>`
                  : `<input id="jira-filter-${name}" class="search" type="search" name="${name}" value="${esc(desk.draft[name] ?? "")}"
                      ${name === "labels" ? `placeholder="${label("labelSearch")}" dir="auto"` : ""}>`}
            </label>`).join("")}
            <label class="jira-search-field" for="jira-filter-queue"><span>${label("queue")}</span>
              <select id="jira-filter-queue" class="search" name="filter">
                ${filters.map(([id, name]) => `<option value="${id}" ${(desk.draft.filter ?? desk.filter) === id ? "selected" : ""}>${name}</option>`).join("")}
              </select>
            </label>
              </div>
            </details>
            <span id="jira-option-status" role="status">${esc(desk.optionStatus ?? "")}</span>
          </form>
        </div>
        <div id="jira-desk-rows">${body}</div>
      </section>`;
}
